package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.GetLatestMeasurementRequest;
import com.example.floodmonitor.grpc.v1.GetStationRequest;
import com.example.floodmonitor.grpc.v1.ListAlertsRequest;
import com.example.floodmonitor.grpc.v1.ListMeasurementsRequest;
import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.grpc.v1.SubscribeMeasurementsRequest;
import com.example.floodmonitor.grpc.v1.WarningLevel;
import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.repository.StationRepository;
import com.example.floodmonitor.service.SimulationService;
import com.google.protobuf.Timestamp;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.ClientResponseObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FloodMonitorMeasurementsTest {

    private StationRepository repository;
    private SimulationService simulation;
    private Server server;
    private ManagedChannel channel;

    @BeforeEach
    void startServer() throws IOException {
        repository = new StationRepository();
        simulation = new SimulationService(repository);
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(new FloodMonitorGrpcService(simulation)).build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    }

    @AfterEach
    void stopServer() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void retrievesExistingStationAndRejectsUnknownId() {
        assertThat(stub().getStation(GetStationRequest.newBuilder().setStationId("1").build()).getId())
                .isEqualTo("1");
        assertThat(assertThrows(StatusRuntimeException.class, () ->
                stub().getStation(GetStationRequest.newBuilder().setStationId("missing").build())).getStatus().getCode())
                .isEqualTo(Status.Code.NOT_FOUND);
    }

    @ParameterizedTest
    @CsvSource({"ONLINE, NORMAL", "MAINTENANCE, WARNING", "ONLINE, CRITICAL", "OFFLINE, UNKNOWN"})
    void mapsLatestMeasurementWithTimestampAndEnums(StationStatus status,
            com.example.floodmonitor.model.WarningLevel warning) {
        LocalDateTime time = LocalDateTime.of(2026, 12, 1, 8, 0, 0, 123456789);
        var latest = domainMeasurement(time, warning);
        latest.setStatus(status);
        storeHistory("1", latest,
                domainMeasurement(time.minusSeconds(1), com.example.floodmonitor.model.WarningLevel.NORMAL));

        var result = stub().getLatestMeasurement(GetLatestMeasurementRequest.newBuilder().setStationId("1").build());

        assertThat(result.getStationId()).isEqualTo("1");
        assertThat(result.getTimestamp()).isEqualTo(timestamp(time));
        assertThat(result.getStatus()).isEqualTo(com.example.floodmonitor.grpc.v1.StationStatus.valueOf("STATION_STATUS_" + status.name()));
        assertThat(result.getWarningLevel()).isEqualTo(WarningLevel.valueOf("WARNING_LEVEL_" + warning.name()));
    }

    @Test
    void filtersInclusivePeriodWithMeasurementsOnBothSides() {
        LocalDateTime from = LocalDateTime.of(2026, 12, 1, 8, 0);
        LocalDateTime to = from.plusMinutes(2);
        var normal = com.example.floodmonitor.model.WarningLevel.NORMAL;
        storeHistory("1", domainMeasurement(from.minusNanos(1), normal), domainMeasurement(from, normal),
                domainMeasurement(from.plusMinutes(1), normal), domainMeasurement(to, normal),
                domainMeasurement(to.plusNanos(1), normal));
        var request = ListMeasurementsRequest.newBuilder().setStationId("1")
                .setFrom(timestamp(from)).setTo(timestamp(to)).build();

        assertThat(stub().listMeasurements(request).getMeasurementsList()).extracting(Measurement::getTimestamp)
                .containsExactly(timestamp(to), timestamp(from.plusMinutes(1)), timestamp(from));
    }

    @Test
    void rejectsReversedPeriod() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 1, 8, 0);
        var request = ListMeasurementsRequest.newBuilder().setStationId("1")
                .setFrom(timestamp(time.plusNanos(1))).setTo(timestamp(time)).build();

        var error = assertThrows(StatusRuntimeException.class, () -> stub().listMeasurements(request));
        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(error.getStatus().getDescription()).contains("From");
    }

    @Test
    void returnsAnEmptyListWhenNoMeasurementMatchesBothFilters() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 1, 8, 0);
        storeHistory("1", domainMeasurement(time, com.example.floodmonitor.model.WarningLevel.NORMAL),
                domainMeasurement(time.plusSeconds(1), com.example.floodmonitor.model.WarningLevel.WARNING));
        var request = ListMeasurementsRequest.newBuilder().setStationId("1")
                .setFrom(timestamp(time)).setTo(timestamp(time))
                .setWarningLevel(WarningLevel.WARNING_LEVEL_WARNING).build();

        assertThat(stub().listMeasurements(request).getMeasurementsList()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1001})
    void rejectsLimitsOutsideTheAllowedRange(int limit) {
        var request = ListMeasurementsRequest.newBuilder().setStationId("1").setLimit(limit).build();

        var error = assertThrows(StatusRuntimeException.class, () -> stub().listMeasurements(request));
        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
        assertThat(error.getStatus().getDescription()).contains("1 and 1000");
    }

    @ParameterizedTest
    @CsvSource({"199.99, WARNING_LEVEL_NORMAL", "200, WARNING_LEVEL_WARNING",
            "299.99, WARNING_LEVEL_WARNING", "300, WARNING_LEVEL_CRITICAL"})
    void returnsTheServerCalculatedLevelAtThresholds(double waterLevel, WarningLevel expected) {
        var station = new Station("threshold", "Threshold test", "Test River", new Location(0, 0), 120, 200, 300, true);
        station.setMeasurements(List.of(new com.example.floodmonitor.model.Measurement(
                LocalDateTime.of(2026, 12, 1, 8, 0), waterLevel, 0, 0, 15, 90,
                StationStatus.ONLINE, com.example.floodmonitor.model.WarningLevel.UNKNOWN)));
        simulation.addStation(station);

        var request = GetLatestMeasurementRequest.newBuilder().setStationId(station.getId()).build();
        assertThat(stub().getLatestMeasurement(request).getWarningLevel()).isEqualTo(expected);
    }

    @Test
    void defaultsToOneHundredMeasurements() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 1, 8, 0);
        var measurements = new ArrayList<com.example.floodmonitor.model.Measurement>();
        for (int index = 0; index < 105; index++) {
            measurements.add(domainMeasurement(start.plusSeconds(index), com.example.floodmonitor.model.WarningLevel.NORMAL));
        }
        repository.findById("1").orElseThrow().setMeasurements(measurements);

        var request = ListMeasurementsRequest.newBuilder().setStationId("1").build();
        var result = stub().listMeasurements(request);
        assertThat(result.getMeasurementsCount()).isEqualTo(100);
        assertThat(result.getMeasurements(0).getTimestamp()).isEqualTo(timestamp(start.plusSeconds(104)));
    }

    @Test
    void alertsContainOnlyFreshWarningOrCriticalMeasurements() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        store("1", now, com.example.floodmonitor.model.WarningLevel.WARNING);
        store("2", now.minusMinutes(2), com.example.floodmonitor.model.WarningLevel.CRITICAL);
        store("3", now, com.example.floodmonitor.model.WarningLevel.NORMAL);

        assertThat(stub().listAlerts(ListAlertsRequest.getDefaultInstance()).getAlertsList())
                .extracting(Measurement::getStationId).containsExactly("1");
    }

    @Test
    void streamsOnlyNewMatchingMeasurementsAndAllowsCancellation() {
        var request = SubscribeMeasurementsRequest.newBuilder().setStationId("1")
                .setWarningLevel(WarningLevel.WARNING_LEVEL_NORMAL).build();
        var subscription = new RecordingSubscription();
        FloodMonitorServiceGrpc.newStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS)
                .subscribeMeasurements(request, subscription);

        assertThat(subscription.received).isEmpty();
        simulation.runSimulationCycle();
        simulation.runSimulationCycle();
        assertThat(subscription.received).hasSize(2).allSatisfy(measurement -> {
            assertThat(measurement.getStationId()).isEqualTo("1");
            assertThat(measurement.getWarningLevel()).isEqualTo(WarningLevel.WARNING_LEVEL_NORMAL);
        });
        subscription.call.cancel("test finished", null);
        simulation.runSimulationCycle();
        assertThat(subscription.received).hasSize(2);
        assertThat(Status.fromThrowable(subscription.error).getCode()).isEqualTo(Status.Code.CANCELLED);
        assertThat(stub().getStation(GetStationRequest.newBuilder().setStationId("1").build()).getId()).isEqualTo("1");
    }

    @Test
    void streamExcludesOtherStationsAndWrongWarningsWithControlledSamples() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 1, 8, 0);
        var normal = com.example.floodmonitor.model.WarningLevel.NORMAL;
        store("1", time, normal);
        store("2", time, normal);
        var target = repository.findById("1").orElseThrow();
        var other = repository.findById("2").orElseThrow();
        target.setCriticalWaterLevel(150);

        var request = SubscribeMeasurementsRequest.newBuilder().setStationId("1")
                .setWarningLevel(WarningLevel.WARNING_LEVEL_NORMAL).build();
        var subscription = new RecordingSubscription();
        FloodMonitorServiceGrpc.newStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS)
                .subscribeMeasurements(request, subscription);

        try {
            assertThat(subscription.received).isEmpty();
            simulation.runSimulationCycle();

            assertThat(repository.findLatestMeasurement(target).orElseThrow().getWarningLevel())
                    .isEqualTo(com.example.floodmonitor.model.WarningLevel.CRITICAL);
            assertThat(repository.findLatestMeasurement(other).orElseThrow().getWarningLevel()).isEqualTo(normal);
            assertThat(subscription.received).isEmpty();

            target.setCriticalWaterLevel(450);
            simulation.runSimulationCycle();
            simulation.runSimulationCycle();

            assertThat(subscription.received).hasSize(2).allSatisfy(measurement -> {
                assertThat(measurement.getStationId()).isEqualTo("1");
                assertThat(measurement.getWarningLevel()).isEqualTo(WarningLevel.WARNING_LEVEL_NORMAL);
            });
        } finally {
            subscription.call.cancel("test finished", null);
        }
    }

    @Test
    void twoSubscriptionsReceiveTheSameStoredSamplesFromOneSimulation() {
        var request = SubscribeMeasurementsRequest.newBuilder().setStationId("1").build();
        var first = new RecordingSubscription();
        var second = new RecordingSubscription();
        var asyncStub = FloodMonitorServiceGrpc.newStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
        var station = repository.findById("1").orElseThrow();
        int before = station.getMeasurements().size();

        asyncStub.subscribeMeasurements(request, first);
        asyncStub.subscribeMeasurements(request, second);

        assertThat(first.received).isEmpty();
        assertThat(second.received).isEmpty();
        assertThat(station.getMeasurements()).hasSize(before);
        simulation.runSimulationCycle();

        assertThat(station.getMeasurements()).hasSize(before + 1);
        assertThat(first.received).hasSize(1).containsExactlyElementsOf(second.received);
        assertThat(stub().getLatestMeasurement(GetLatestMeasurementRequest.newBuilder().setStationId("1").build()))
                .isEqualTo(first.received.get(0));

        first.call.cancel("first client finished", null);
        simulation.runSimulationCycle();
        assertThat(first.received).hasSize(1);
        assertThat(second.received).hasSize(2);
        second.call.cancel("second client finished", null);
    }

    private FloodMonitorServiceGrpc.FloodMonitorServiceBlockingStub stub() {
        return FloodMonitorServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
    }

    private void store(String stationId, LocalDateTime time, com.example.floodmonitor.model.WarningLevel warning) {
        storeHistory(stationId, domainMeasurement(time, warning));
    }

    private void storeHistory(String stationId, com.example.floodmonitor.model.Measurement... measurements) {
        repository.findById(stationId).orElseThrow().setMeasurements(List.of(measurements));
    }

    private static com.example.floodmonitor.model.Measurement domainMeasurement(
            LocalDateTime time, com.example.floodmonitor.model.WarningLevel warning) {
        return new com.example.floodmonitor.model.Measurement(time, 200, 15, 2, 14, 90, StationStatus.ONLINE, warning);
    }

    private static Timestamp timestamp(LocalDateTime time) {
        return Timestamp.newBuilder().setSeconds(time.toEpochSecond(ZoneOffset.UTC)).setNanos(time.getNano()).build();
    }

    private static final class RecordingSubscription implements ClientResponseObserver<SubscribeMeasurementsRequest, Measurement> {
        private final List<Measurement> received = new ArrayList<>();
        private ClientCallStreamObserver<SubscribeMeasurementsRequest> call;
        private Throwable error;

        @Override
        public void beforeStart(ClientCallStreamObserver<SubscribeMeasurementsRequest> requestStream) {
            call = requestStream;
        }

        @Override
        public void onNext(Measurement measurement) {
            received.add(measurement);
        }

        @Override
        public void onError(Throwable error) {
            this.error = error;
        }

        @Override
        public void onCompleted() {
        }
    }
}
