package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.ListStationsRequest;
import com.example.floodmonitor.grpc.v1.Station;
import com.example.floodmonitor.repository.StationRepository;
import com.example.floodmonitor.service.SimulationService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FloodMonitorGrpcServiceTest {

    private Server server;
    private ManagedChannel channel;
    private FloodMonitorServiceGrpc.FloodMonitorServiceBlockingStub stub;

    @BeforeEach
    void startServer() throws IOException {
        StationRepository repository = new StationRepository();
        SimulationService simulation = new SimulationService(repository);
        repository.findById("3").orElseThrow().setActive(false);

        String serverName = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(serverName).directExecutor()
                .addService(new FloodMonitorGrpcService(simulation)).build().start();
        channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        stub = FloodMonitorServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void stopServer() {
        if (channel != null) {
            channel.shutdownNow();
        }
        if (server != null) {
            server.shutdownNow();
        }
    }

    @Test
    void listsAllStationsWithLocation() {
        var response = stub.withDeadlineAfter(5, TimeUnit.SECONDS)
                .listStations(ListStationsRequest.getDefaultInstance());

        assertThat(response.getStationsList()).extracting(Station::getId)
                .containsExactlyInAnyOrder("1", "2", "3");
        Station vienna = response.getStationsList().stream()
                .filter(station -> station.getId().equals("1")).findFirst().orElseThrow();
        assertThat(vienna.getLocation().getLatitude()).isEqualTo(48.2082);
        assertThat(vienna.getWarningWaterLevel()).isEqualTo(300.0);
    }

    @Test
    void explicitFalseSelectsOnlyInactiveStations() {
        var request = ListStationsRequest.newBuilder().setIsActive(false).build();
        var response = stub.withDeadlineAfter(5, TimeUnit.SECONDS).listStations(request);

        assertThat(response.getStationsList()).extracting(Station::getId).containsExactly("3");
    }

    @Test
    void rejectsUnknownWarningFilter() {
        var request = ListStationsRequest.newBuilder().setWarningLevelValue(123).build();
        var error = assertThrows(StatusRuntimeException.class, () ->
                stub.withDeadlineAfter(5, TimeUnit.SECONDS).listStations(request));

        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
    }
}
