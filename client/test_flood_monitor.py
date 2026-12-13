import asyncio
import io
import unittest
from contextlib import ExitStack, redirect_stderr, redirect_stdout
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock, Mock, patch

import grpc

from client import flood_monitor


class ClientSessionTest(unittest.TestCase):
    def test_reuses_one_channel_of_each_type_and_closes_them_on_exit(self):
        blocking_channel = MagicMock()
        async_channel = Mock(close=AsyncMock())
        blocking_stub = Mock()
        blocking_stub.ListStations.return_value.stations = []
        blocking_stub.ListAlerts.return_value.alerts = []
        streaming_stub = Mock()
        calls = [MagicMock(), MagicMock()]
        streaming_stub.SubscribeMeasurements.side_effect = calls

        parser = flood_monitor.make_parser()
        with (
            patch.object(grpc, "insecure_channel", return_value=blocking_channel) as open_blocking,
            patch.object(grpc.aio, "insecure_channel", return_value=async_channel) as open_async,
            patch.object(flood_monitor, "FloodMonitorServiceStub", side_effect=[blocking_stub, streaming_stub]),
            redirect_stdout(io.StringIO()),
        ):
            with asyncio.Runner() as runner, ExitStack() as channels:
                session = flood_monitor.ClientSession("localhost:9090", runner, channels)
                session.execute(flood_monitor.parse_command(parser, ["stations"]))
                session.execute(flood_monitor.parse_command(parser, ["alerts"]))
                session.execute(flood_monitor.parse_command(parser, ["subscribe", "1", "--stream-timeout", "8"]))
                session.execute(flood_monitor.parse_command(parser, ["subscribe", "2"]))

            open_blocking.assert_called_once_with("localhost:9090")
            open_async.assert_called_once_with("localhost:9090")
        blocking_channel.__exit__.assert_called_once()
        async_channel.close.assert_awaited_once()
        self.assertEqual(blocking_stub.ListStations.call_args.kwargs["timeout"], 5)
        self.assertEqual(blocking_stub.ListAlerts.call_args.kwargs["timeout"], 5)
        stream_requests = streaming_stub.SubscribeMeasurements.call_args_list
        self.assertEqual([call.args[0].station_id for call in stream_requests], ["1", "2"])
        self.assertEqual([call.kwargs["timeout"] for call in stream_requests], [8, 60])
        for call in calls:
            call.cancel.assert_called_once()

    def test_history_sends_explicit_bounds_limit_and_warning_filter(self):
        args = flood_monitor.parse_command(flood_monitor.make_parser(), [
            "history", "1", "--from", "2026-12-13T10:00:00+01:00",
            "--to", "2026-12-13T10:30:00+01:00", "--limit", "3", "--warning-level", "critical",
        ])
        stub = Mock()
        stub.ListMeasurements.return_value.measurements = []
        with redirect_stdout(io.StringIO()):
            flood_monitor.run_unary(args, stub)

        request = stub.ListMeasurements.call_args.args[0]
        self.assertEqual(request.station_id, "1")
        self.assertEqual(getattr(request, "from").ToJsonString(), "2026-12-13T09:00:00Z")
        self.assertEqual(request.to.ToJsonString(), "2026-12-13T09:30:00Z")
        self.assertEqual(request.limit, 3)
        self.assertEqual(request.warning_level, flood_monitor.messages.WARNING_LEVEL_CRITICAL)

    def test_shell_returns_to_prompt_after_interrupting_a_subscription(self):
        session = Mock()
        session.execute.side_effect = [KeyboardInterrupt(), None]
        errors = io.StringIO()
        with (
            patch("builtins.input", side_effect=["subscribe 1", "station 1", "exit"]),
            redirect_stdout(io.StringIO()),
            redirect_stderr(errors),
        ):
            flood_monitor.run_shell(session)

        self.assertEqual([call.args[0].command for call in session.execute.call_args_list],
                         ["subscribe", "station"])
        self.assertIn("Subscription cancelled.", errors.getvalue())


class SubscriptionTest(unittest.IsolatedAsyncioTestCase):
    async def test_cancelling_the_running_task_cancels_the_rpc(self):
        started = asyncio.Event()
        waiting_for_measurement = asyncio.Event()

        async def receive():
            started.set()
            await waiting_for_measurement.wait()
            yield flood_monitor.messages.Measurement()

        call = MagicMock()
        call.__aiter__.side_effect = receive
        stub = Mock()
        stub.SubscribeMeasurements.return_value = call
        args = SimpleNamespace(station_id="1", warning_level=None, stream_timeout=60)
        task = asyncio.create_task(flood_monitor.subscribe(args, stub))
        await asyncio.wait_for(started.wait(), timeout=5)

        task.cancel()
        with self.assertRaises(asyncio.CancelledError):
            await task
        call.cancel.assert_called_once()
