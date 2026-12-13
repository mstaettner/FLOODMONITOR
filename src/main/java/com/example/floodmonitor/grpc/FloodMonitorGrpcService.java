package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.ListStationsRequest;
import com.example.floodmonitor.grpc.v1.ListStationsResponse;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.service.SimulationService;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Component;

@Component
public class FloodMonitorGrpcService extends FloodMonitorServiceGrpc.FloodMonitorServiceImplBase {

    private final SimulationService simulation;

    public FloodMonitorGrpcService(SimulationService simulation) {
        this.simulation = simulation;
    }

    @Override
    public void listStations(ListStationsRequest request, StreamObserver<ListStationsResponse> observer) {
        ListStationsResponse response;
        try {
            String river = request.hasRiver() ? request.getRiver().strip() : null;
            if (river != null && river.isEmpty()) {
                throw new IllegalArgumentException("River filter must not be blank");
            }
            Boolean active = request.hasIsActive() ? request.getIsActive() : null;
            WarningLevel warning = request.hasWarningLevel() ? StationMapper.toDomain(request.getWarningLevel()) : null;
            response = ListStationsResponse.newBuilder()
                    .addAllStations(simulation.getStations(river, active, warning).stream()
                            .map(StationMapper::toProto)
                            .toList())
                    .build();
        } catch (RuntimeException error) {
            observer.onError(GrpcErrors.toStatus(error));
            return;
        }
        observer.onNext(response);
        observer.onCompleted();
    }
}
