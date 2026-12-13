import argparse
import asyncio
from datetime import datetime

import grpc
from google.protobuf.timestamp_pb2 import Timestamp

import flood_monitor_pb2 as messages
from flood_monitor_pb2_grpc import FloodMonitorServiceStub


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


def show_measurement(measurement):
    timestamp = measurement.timestamp.ToJsonString() if measurement.HasField("timestamp") else "-"
    status = messages.StationStatus.Name(measurement.status).removeprefix("STATION_STATUS_")
    warning = messages.WarningLevel.Name(measurement.warning_level).removeprefix("WARNING_LEVEL_")
    print(
        f"{measurement.station_id} {timestamp} | water={measurement.water_level:g} cm | "
        f"flow={measurement.flow_rate:g} m³/s | rain={measurement.rainfall:g} mm/h | "
        f"temperature={measurement.temperature:g} °C | battery={measurement.battery_level:g}% | "
        f"{status} | {warning}",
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


def run_unary(args):
    with grpc.insecure_channel(args.target) as channel:
        stub = FloodMonitorServiceStub(channel)
        timeout = 5
        match args.command:
            case "stations":
                request = messages.ListStationsRequest()
                if args.river is not None:
                    request.river = args.river
                if args.active is not None:
                    request.is_active = args.active
                set_warning_filter(request, args.warning_level)
                show_all(stub.ListStations(request, timeout=timeout).stations, show_station)
            case "station":
                request = messages.GetStationRequest(station_id=args.station_id)
                show_station(stub.GetStation(request, timeout=timeout))
            case "latest":
                request = messages.GetLatestMeasurementRequest(station_id=args.station_id)
                show_measurement(stub.GetLatestMeasurement(request, timeout=timeout))
            case "history":
                request = messages.ListMeasurementsRequest(station_id=args.station_id)
                if args.from_time is not None:
                    getattr(request, "from").CopyFrom(args.from_time)
                if args.to is not None:
                    request.to.CopyFrom(args.to)
                if args.limit is not None:
                    request.limit = args.limit
                set_warning_filter(request, args.warning_level)
                show_all(stub.ListMeasurements(request, timeout=timeout).measurements, show_measurement)
            case "alerts":
                request = messages.ListAlertsRequest()
                if args.river is not None:
                    request.river = args.river
                set_warning_filter(request, args.warning_level)
                show_all(stub.ListAlerts(request, timeout=timeout).alerts, show_measurement)


async def subscribe(args):
    request = messages.SubscribeMeasurementsRequest(station_id=args.station_id)
    set_warning_filter(request, args.warning_level)
    async with grpc.aio.insecure_channel(args.target) as channel:
        call = FloodMonitorServiceStub(channel).SubscribeMeasurements(request, timeout=args.stream_timeout)
        try:
            async for measurement in call:
                show_measurement(measurement)
        finally:
            call.cancel()


def main():
    parser = argparse.ArgumentParser(description="Access FloodMonitor via gRPC.")
    parser.add_argument("command", nargs="?", default="stations",
                        choices=("stations", "station", "latest", "history", "alerts", "subscribe"))
    parser.add_argument("station_id", nargs="?")
    parser.add_argument("--target", default="127.0.0.1:9090")
    parser.add_argument("--river")
    parser.add_argument("--active", action=argparse.BooleanOptionalAction)
    parser.add_argument("--warning-level", choices=("normal", "warning", "critical", "unknown"))
    parser.add_argument("--from", dest="from_time", type=parse_timestamp)
    parser.add_argument("--to", type=parse_timestamp)
    parser.add_argument("--limit", type=int)
    parser.add_argument("--stream-timeout", type=int, default=60, help="subscription deadline in seconds")
    args = parser.parse_args()
    if args.command in ("station", "latest", "history", "subscribe") and not args.station_id:
        parser.error(f"{args.command} requires a station ID")
    if args.stream_timeout < 1:
        parser.error("--stream-timeout must be positive")

    try:
        if args.command == "subscribe":
            asyncio.run(subscribe(args))
        else:
            run_unary(args)
    except KeyboardInterrupt:
        parser.exit(130, "Subscription cancelled.\n")
    except grpc.RpcError as error:
        parser.exit(1, f"gRPC {error.code().name}: {error.details()}\n")


if __name__ == "__main__":
    main()
