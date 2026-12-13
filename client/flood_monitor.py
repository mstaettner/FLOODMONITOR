import argparse
import asyncio
import shlex
import sys
from contextlib import ExitStack
from datetime import datetime

import grpc
from google.protobuf.timestamp_pb2 import Timestamp

import flood_monitor_pb2 as messages
from flood_monitor_pb2_grpc import FloodMonitorServiceStub


RPC_COMMANDS = ("stations", "station", "latest", "history", "alerts", "subscribe")
REQUIRES_STATION = {"station", "latest", "history", "subscribe"}
UNARY_DEADLINE = 5


def parse_timestamp(value):
    try:
        time = datetime.fromisoformat(value.replace("Z", "+00:00"))
        if time.utcoffset() is None:
            raise ValueError("Missing UTC offset")
        result = Timestamp()
        result.FromDatetime(time)
        return result
    except (ValueError, OverflowError) as error:
        raise argparse.ArgumentTypeError("Use an ISO 8601 timestamp with a UTC offset") from error


def show_station(station):
    print(f"{station.id}\t{station.name}\t{station.river}\tactive={station.is_active}")


def show_station_details(station):
    show_station(station)
    if station.HasField("location"):
        print(f"Location: {station.location.latitude:g}, {station.location.longitude:g}")
    print(
        f"Water-level thresholds: normal={station.normal_water_level:g} cm | "
        f"warning={station.warning_water_level:g} cm | critical={station.critical_water_level:g} cm"
    )


def enum_label(enum, value, prefix):
    try:
        return enum.Name(value).removeprefix(prefix)
    except ValueError:
        return f"unrecognized ({value})"


def show_measurement(measurement):
    timestamp = measurement.timestamp.ToJsonString() if measurement.HasField("timestamp") else "-"
    status = enum_label(messages.StationStatus, measurement.status, "STATION_STATUS_")
    warning = enum_label(messages.WarningLevel, measurement.warning_level, "WARNING_LEVEL_")
    print(
        f"{measurement.station_id} {timestamp} | water={measurement.water_level:g} cm | "
        f"flow={measurement.flow_rate:g} m³/s | rain={measurement.rainfall:g} mm/h | "
        f"temperature={measurement.temperature:g} °C | battery={measurement.battery_level:g}% | "
        f"status={status} | warning={warning}",
        flush=True,
    )


def show_all(items, show):
    if not items:
        print("No matching results.")
    for item in items:
        show(item)


def set_warning_filter(request, warning):
    if warning is not None:
        request.warning_level = messages.WarningLevel.Value(f"WARNING_LEVEL_{warning.upper()}")


def run_unary(args, stub):
    match args.command:
        case "stations":
            request = messages.ListStationsRequest()
            if args.river is not None:
                request.river = args.river
            if args.active is not None:
                request.is_active = args.active
            set_warning_filter(request, args.warning_level)
            show_all(stub.ListStations(request, timeout=UNARY_DEADLINE).stations, show_station)
        case "station":
            request = messages.GetStationRequest(station_id=args.station_id)
            show_station_details(stub.GetStation(request, timeout=UNARY_DEADLINE))
        case "latest":
            request = messages.GetLatestMeasurementRequest(station_id=args.station_id)
            show_measurement(stub.GetLatestMeasurement(request, timeout=UNARY_DEADLINE))
        case "history":
            request = messages.ListMeasurementsRequest(station_id=args.station_id)
            if args.from_time is not None:
                getattr(request, "from").CopyFrom(args.from_time)
            if args.to is not None:
                request.to.CopyFrom(args.to)
            if args.limit is not None:
                request.limit = args.limit
            set_warning_filter(request, args.warning_level)
            show_all(stub.ListMeasurements(request, timeout=UNARY_DEADLINE).measurements, show_measurement)
        case "alerts":
            request = messages.ListAlertsRequest()
            if args.river is not None:
                request.river = args.river
            set_warning_filter(request, args.warning_level)
            show_all(stub.ListAlerts(request, timeout=UNARY_DEADLINE).alerts, show_measurement)


async def subscribe(args, stub):
    request = messages.SubscribeMeasurementsRequest(station_id=args.station_id)
    set_warning_filter(request, args.warning_level)
    call = stub.SubscribeMeasurements(request, timeout=args.stream_timeout)
    try:
        async for measurement in call:
            show_measurement(measurement)
    finally:
        call.cancel()


class ClientSession:
    def __init__(self, target, runner, channels):
        self.target = target
        self.runner = runner
        self.channels = channels
        self.unary_stub = None
        self.stream_stub = None

    def execute(self, args):
        if args.command == "subscribe":
            self.runner.run(self.run_stream(args))
        else:
            if self.unary_stub is None:
                channel = self.channels.enter_context(grpc.insecure_channel(self.target))
                self.unary_stub = FloodMonitorServiceStub(channel)
            run_unary(args, self.unary_stub)

    async def run_stream(self, args):
        if self.stream_stub is None:
            channel = grpc.aio.insecure_channel(self.target)
            self.channels.callback(lambda: self.runner.run(channel.close()))
            self.stream_stub = FloodMonitorServiceStub(channel)
        await subscribe(args, self.stream_stub)


def make_parser(interactive=False):
    if interactive:
        parser = argparse.ArgumentParser(prog="floodmonitor", description="Enter a command, or exit to close the session.")
        commands = RPC_COMMANDS
    else:
        parser = argparse.ArgumentParser(description="Access FloodMonitor via gRPC.")
        parser.add_argument("--target", default="127.0.0.1:9090")
        commands = (*RPC_COMMANDS, "shell")
    parser.add_argument("command", nargs="?", default="stations", choices=commands)
    parser.add_argument("station_id", nargs="?")
    parser.add_argument("--river")
    parser.add_argument("--active", action=argparse.BooleanOptionalAction)
    parser.add_argument("--warning-level", choices=("normal", "warning", "critical", "unknown"))
    parser.add_argument("--from", dest="from_time", type=parse_timestamp)
    parser.add_argument("--to", type=parse_timestamp)
    parser.add_argument("--limit", type=int)
    parser.add_argument("--stream-timeout", type=int, default=60, help="subscription deadline in seconds")
    return parser


def parse_command(parser, words=None):
    args = parser.parse_args(words)
    if args.command in REQUIRES_STATION and not args.station_id:
        parser.error(f"{args.command} requires a station ID")
    if args.stream_timeout < 1:
        parser.error("--stream-timeout must be positive")
    return args


def explain_rpc_error(error):
    code = error.code()
    if code == grpc.StatusCode.UNAVAILABLE:
        description = "Cannot reach the gRPC server. Check that it is running and verify the target address."
    else:
        description = error.details() or "The call did not complete."
    return f"gRPC {code.name}: {description}"


def run_shell(session):
    parser = make_parser(interactive=True)
    print("FloodMonitor shell. Enter help for commands or exit to close the session.", flush=True)
    while True:
        try:
            line = input("floodmonitor> ").strip()
        except (EOFError, KeyboardInterrupt):
            print()
            return
        if not line:
            continue
        if line == "exit":
            return
        if line == "help":
            parser.print_help()
            continue
        try:
            args = parse_command(parser, shlex.split(line))
        except ValueError as error:
            print(f"Command syntax: {error}", file=sys.stderr)
            continue
        except SystemExit:
            continue
        try:
            session.execute(args)
        except grpc.RpcError as error:
            print(explain_rpc_error(error), file=sys.stderr)
        except KeyboardInterrupt:
            print("Subscription cancelled." if args.command == "subscribe" else "Request cancelled.", file=sys.stderr)


def main():
    parser = make_parser()
    args = parse_command(parser)
    try:
        # Close the channels before closing the Runner used by the asynchronous channel.
        with asyncio.Runner() as runner, ExitStack() as channels:
            session = ClientSession(args.target, runner, channels)
            if args.command == "shell":
                run_shell(session)
            else:
                session.execute(args)
    except KeyboardInterrupt:
        message = "Subscription cancelled." if args.command == "subscribe" else "Request cancelled."
        parser.exit(130, f"{message}\n")
    except grpc.RpcError as error:
        parser.exit(1, f"{explain_rpc_error(error)}\n")


if __name__ == "__main__":
    main()
