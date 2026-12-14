package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.GetLatestMeasurementRequest;
import com.example.floodmonitor.grpc.v1.GetStationRequest;
import com.example.floodmonitor.grpc.v1.ListAlertsRequest;
import com.example.floodmonitor.grpc.v1.ListStationsRequest;
import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationAlert;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.repository.StationRepository;
import com.example.floodmonitor.service.SimulationService;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Server;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"grpc.port=0", "simulation.enabled=false"})
class SharedTransportIntegrationTest {

    @Autowired private TestRestTemplate rest;
    @Autowired private Server grpcServer;
    @Autowired private StationRepository repository;
    @Autowired private SimulationService simulation;

    @Test
    void incompleteRestStationCannotBreakTheGrpcStationList() throws InterruptedException {
        var incomplete = new Station("incomplete", null, null, null, 100, 200, 300, true);
        var rejected = rest.postForEntity("/api/v1/stations", incomplete, String.class);

        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(repository.findById("incomplete")).isEmpty();

        var channel = ManagedChannelBuilder.forAddress("127.0.0.1", grpcServer.getPort()).usePlaintext().build();
        try {
            var stub = FloodMonitorServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
            assertThat(stub.listStations(ListStationsRequest.getDefaultInstance()).getStationsList())
                    .extracting(com.example.floodmonitor.grpc.v1.Station::getId).contains("1", "2", "3");
            var request = ListStationsRequest.newBuilder().setRiver("Donau").build();
            assertThat(stub.listStations(request).getStationsList())
                    .extracting(com.example.floodmonitor.grpc.v1.Station::getId).containsExactly("1", "2");
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void restCreatedStationAndStoredWarningAreVisibleThroughBothTransports() throws InterruptedException {
        var request = new Station(null, "Shared station", "Test River", new Location(48, 16), 100, 200, 300, true);
        var created = rest.postForEntity("/api/v1/stations", request, Station.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody()).isNotNull();

        String id = created.getBody().getId();
        var channel = ManagedChannelBuilder.forAddress("127.0.0.1", grpcServer.getPort()).usePlaintext().build();
        try {
            var stub = FloodMonitorServiceGrpc.newBlockingStub(channel);
            var grpcStation = stub.withDeadlineAfter(5, TimeUnit.SECONDS)
                    .getStation(GetStationRequest.newBuilder().setStationId(id).build());
            assertThat(grpcStation.getName()).isEqualTo("Shared station");
            assertThat(grpcStation.getWarningWaterLevel()).isEqualTo(200);

            Station station = repository.findById(id).orElseThrow();
            LocalDateTime timestamp = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1).withNano(123456000);
            WarningLevel warning = simulation.calculateWarningLevel(station, 250.0, null, 0, StationStatus.ONLINE);
            repository.addMeasurement(station, new Measurement(timestamp, 250, 12, 0, 15, 90, StationStatus.ONLINE, warning));

            var restMeasurement = rest.getForObject("/api/v1/stations/{id}/measurements/latest", Measurement.class, id);
            var grpcMeasurement = stub.withDeadlineAfter(5, TimeUnit.SECONDS)
                    .getLatestMeasurement(GetLatestMeasurementRequest.newBuilder().setStationId(id).build());
            assertThat(restMeasurement).isNotNull();
            assertThat(restMeasurement.getWaterLevel()).isEqualTo(grpcMeasurement.getWaterLevel()).isEqualTo(250);
            assertThat(restMeasurement.getTimestamp()).isEqualTo(timestamp);
            assertThat(grpcMeasurement.getTimestamp().getSeconds()).isEqualTo(timestamp.toEpochSecond(ZoneOffset.UTC));
            assertThat(grpcMeasurement.getTimestamp().getNanos()).isEqualTo(timestamp.getNano());

            var restAlerts = rest.getForObject("/api/v1/alerts?river={river}", StationAlert[].class, station.getRiver());
            var grpcAlerts = stub.withDeadlineAfter(5, TimeUnit.SECONDS)
                    .listAlerts(ListAlertsRequest.newBuilder().setRiver(station.getRiver()).build());
            assertThat(restAlerts).singleElement().satisfies(alert -> {
                assertThat(alert.getStationId()).isEqualTo(id);
                assertThat(alert.getWarningLevel()).isEqualTo(WarningLevel.WARNING);
            });
            assertThat(grpcAlerts.getAlertsList()).containsExactly(grpcMeasurement);
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
