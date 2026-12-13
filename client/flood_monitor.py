import argparse

import grpc

import flood_monitor_pb2 as messages
from flood_monitor_pb2_grpc import FloodMonitorServiceStub


def main():
    parser = argparse.ArgumentParser(description="List FloodMonitor stations via gRPC.")
    parser.add_argument("--target", default="127.0.0.1:9090")
    parser.add_argument("--river")
    parser.add_argument("--active", action=argparse.BooleanOptionalAction)
    parser.add_argument("--warning-level", choices=("normal", "warning", "critical", "unknown"))
    args = parser.parse_args()

    request = messages.ListStationsRequest()
    if args.river is not None:
        request.river = args.river
    if args.active is not None:
        request.is_active = args.active
    if args.warning_level is not None:
        request.warning_level = messages.WarningLevel.Value(f"WARNING_LEVEL_{args.warning_level.upper()}")

    try:
        with grpc.insecure_channel(args.target) as channel:
            response = FloodMonitorServiceStub(channel).ListStations(request, timeout=5)
    except grpc.RpcError as error:
        parser.exit(1, f"gRPC {error.code().name}: {error.details()}\n")

    if not response.stations:
        print("No matching stations.")
    for station in response.stations:
        print(f"{station.id}\t{station.name}\t{station.river}\tactive={station.is_active}")


if __name__ == "__main__":
    main()
