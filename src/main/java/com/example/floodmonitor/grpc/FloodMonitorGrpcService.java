package com.example.floodmonitor.grpc;

import com.example.floodmonitor.exception.StationNotFoundException;
import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.GetLatestMeasurementRequest;
import com.example.floodmonitor.grpc.v1.GetStationRequest;
import com.example.floodmonitor.grpc.v1.ListAlertsRequest;
import com.example.floodmonitor.grpc.v1.ListAlertsResponse;
import com.example.floodmonitor.grpc.v1.ListMeasurementsRequest;
import com.example.floodmonitor.grpc.v1.ListMeasurementsResponse;
import com.example.floodmonitor.grpc.v1.ListStationsRequest;
import com.example.floodmonitor.grpc.v1.ListStationsResponse;
import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.grpc.v1.Station;
import com.example.floodmonitor.grpc.v1.SubscribeMeasurementsRequest;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.service.SimulationService;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.function.Supplier;

@Component
public class FloodMonitorGrpcService extends FloodMonitorServiceGrpc.FloodMonitorServiceImplBase {

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;

    private final SimulationService simulation;

    public FloodMonitorGrpcService(SimulationService simulation) {
        this.simulation = simulation;
    }

    @Override
    public void listStations(ListStationsRequest request, StreamObserver<ListStationsResponse> observer) {
        unary(observer, () -> {
            String river = request.hasRiver() ? requiredText(request.getRiver(), "River filter") : null;
            Boolean active = request.hasIsActive() ? request.getIsActive() : null;
            WarningLevel warning = request.hasWarningLevel() ? StationMapper.toDomain(request.getWarningLevel()) : null;
            return ListStationsResponse.newBuilder()
                    .addAllStations(simulation.getStations(river, active, warning).stream()
                            .map(StationMapper::toProto)
                            .toList())
                    .build();
        });
    }

    @Override
    public void getStation(GetStationRequest request, StreamObserver<Station> observer) {
        unary(observer, () -> StationMapper.toProto(requireStation(requiredText(request.getStationId(), "Station ID"))));
    }

    @Override
    public void getLatestMeasurement(GetLatestMeasurementRequest request, StreamObserver<Measurement> observer) {
        unary(observer, () -> {
            String id = requiredText(request.getStationId(), "Station ID");
            var measurement = simulation.getLatestMeasurement(id)
                    .orElseThrow(() -> new StationNotFoundException("No measurement found for station " + id));
            return MeasurementMapper.toProto(id, measurement);
        });
    }

    @Override
    public void listMeasurements(ListMeasurementsRequest request, StreamObserver<ListMeasurementsResponse> observer) {
        unary(observer, () -> {
            String id = requiredText(request.getStationId(), "Station ID");
            LocalDateTime from = request.hasFrom() ? MeasurementMapper.toUtc(request.getFrom()) : null;
            LocalDateTime to = request.hasTo() ? MeasurementMapper.toUtc(request.getTo()) : null;
            if (from != null && to != null && from.isAfter(to)) {
                throw new IllegalArgumentException("From must be at or before to");
            }
            int limit = request.hasLimit() ? request.getLimit() : DEFAULT_LIMIT;
            if (limit < 1 || limit > MAX_LIMIT) {
                throw new IllegalArgumentException("Limit must be between 1 and " + MAX_LIMIT);
            }
            WarningLevel warning = request.hasWarningLevel() ? StationMapper.toDomain(request.getWarningLevel()) : null;
            return ListMeasurementsResponse.newBuilder().addAllMeasurements(
                    simulation.getMeasurements(id, from, to, limit, warning).stream()
                            .map(measurement -> MeasurementMapper.toProto(id, measurement)).toList()).build();
        });
    }

    @Override
    public void listAlerts(ListAlertsRequest request, StreamObserver<ListAlertsResponse> observer) {
        unary(observer, () -> {
            String river = request.hasRiver() ? requiredText(request.getRiver(), "River filter") : null;
            WarningLevel warning = request.hasWarningLevel() ? StationMapper.toDomain(request.getWarningLevel()) : null;
            return ListAlertsResponse.newBuilder()
                    .addAllAlerts(simulation.getCurrentAlerts(river, warning).stream()
                            .map(alert -> MeasurementMapper.toProto(alert.getStationId(), alert.getMeasurement()))
                            .toList())
                    .build();
        });
    }

    @Override
    public void subscribeMeasurements(SubscribeMeasurementsRequest request, StreamObserver<Measurement> observer) {
        try {
            String id = requiredText(request.getStationId(), "Station ID");
            WarningLevel warning = request.hasWarningLevel() ? StationMapper.toDomain(request.getWarningLevel()) : null;
            requireStation(id);
            new MeasurementSubscription((ServerCallStreamObserver<Measurement>) observer, id, warning)
                    .register(simulation.measurementFeed());
        } catch (RuntimeException error) {
            observer.onError(GrpcErrors.toStatus(error));
        }
    }

    private com.example.floodmonitor.model.Station requireStation(String id) {
        return simulation.getStationById(id)
                .orElseThrow(() -> new StationNotFoundException("Station not found: " + id));
    }

    private static String requiredText(String value, String name) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.strip();
    }

    private static <T> void unary(StreamObserver<T> observer, Supplier<T> action) {
        T response;
        try {
            response = action.get();
        } catch (RuntimeException error) {
            observer.onError(GrpcErrors.toStatus(error));
            return;
        }
        observer.onNext(response);
        observer.onCompleted();
    }
}
