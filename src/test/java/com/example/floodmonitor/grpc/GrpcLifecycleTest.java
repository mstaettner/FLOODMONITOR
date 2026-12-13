package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.FloodMonitorServiceGrpc;
import com.example.floodmonitor.grpc.v1.ListStationsRequest;
import com.example.floodmonitor.grpc.v1.ListStationsResponse;
import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.grpc.v1.SubscribeMeasurementsRequest;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.service.MeasurementFeed;
import com.example.floodmonitor.service.SimulationService;
import io.grpc.BindableService;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GrpcLifecycleTest {

    private Server server;
    private ManagedChannel channel;

    @AfterEach
    void stopTransport() {
        if (channel != null) {
            channel.shutdownNow();
        }
        if (server != null) {
            server.shutdownNow();
        }
    }

    @Test
    void deadlineOnDelayedUnaryCallIsReportedByGrpc() throws Exception {
        var callStarted = new CountDownLatch(1);
        start(new FloodMonitorServiceGrpc.FloodMonitorServiceImplBase() {
            @Override
            public void listStations(ListStationsRequest request, StreamObserver<ListStationsResponse> observer) {
                callStarted.countDown();
                // Model a handler still waiting for its work when the client deadline expires.
            }
        });

        var error = assertThrows(StatusRuntimeException.class, () -> FloodMonitorServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(1, TimeUnit.SECONDS).listStations(ListStationsRequest.getDefaultInstance()));

        assertThat(callStarted.getCount()).isZero();
        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.DEADLINE_EXCEEDED);
    }

    @Test
    void deadlineRemovesTheStreamListener() throws Exception {
        assertStreamCleanup(true, Status.Code.DEADLINE_EXCEEDED);
    }

    @Test
    void cancellationRemovesTheStreamListenerWhileServerStaysAvailable() throws Exception {
        assertStreamCleanup(false, Status.Code.CANCELLED);
        assertThat(FloodMonitorServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS).listStations(ListStationsRequest.getDefaultInstance())
                .getStationsCount()).isZero();
    }

    @Test
    void invalidSubscriptionEndsBeforeRegisteringAListener() throws Exception {
        var simulation = mock(SimulationService.class);
        var feed = mock(MeasurementFeed.class);
        when(simulation.measurementFeed()).thenReturn(feed);
        start(new FloodMonitorGrpcService(simulation));

        var response = stream(SubscribeMeasurementsRequest.getDefaultInstance(), 5);
        assertThat(response.status.get(5, TimeUnit.SECONDS)).isEqualTo(Status.Code.INVALID_ARGUMENT);
        verifyNoInteractions(feed);
    }

    @Test
    void internalArgumentErrorDoesNotExposeItsMessage() throws Exception {
        var simulation = mock(SimulationService.class);
        when(simulation.getStations(null, null, null)).thenThrow(new IllegalArgumentException("internal implementation detail"));
        start(new FloodMonitorGrpcService(simulation));

        var error = assertThrows(StatusRuntimeException.class, () -> FloodMonitorServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS).listStations(ListStationsRequest.getDefaultInstance()));

        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INTERNAL);
        assertThat(error.getStatus().getDescription()).isEqualTo("Unexpected server failure");
    }

    @Test
    void serviceWithoutAnAvailableTransportReturnsUnavailable() {
        channel = InProcessChannelBuilder.forName(InProcessServerBuilder.generateName()).directExecutor().build();

        var error = assertThrows(StatusRuntimeException.class, () -> FloodMonitorServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS).listStations(ListStationsRequest.getDefaultInstance()));

        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE);
    }

    private void assertStreamCleanup(boolean letDeadlineExpire, Status.Code expectedStatus) throws Exception {
        var simulation = mock(SimulationService.class);
        var feed = mock(MeasurementFeed.class);
        var registered = new CountDownLatch(1);
        var removed = new CountDownLatch(1);
        when(simulation.getStationById("1")).thenReturn(Optional.of(new Station()));
        when(simulation.measurementFeed()).thenReturn(feed);
        when(feed.subscribe(any())).thenAnswer(invocation -> {
            registered.countDown();
            return (Runnable) removed::countDown;
        });
        start(new FloodMonitorGrpcService(simulation));
        var request = SubscribeMeasurementsRequest.newBuilder().setStationId("1").build();

        try (Context.CancellableContext context = Context.current().withCancellation()) {
            var response = context.call(() -> stream(request, letDeadlineExpire ? 1 : 5));
            assertThat(registered.await(5, TimeUnit.SECONDS)).isTrue();
            if (!letDeadlineExpire) {
                context.cancel(null);
            }
            assertThat(response.status.get(5, TimeUnit.SECONDS)).isEqualTo(expectedStatus);
            assertThat(removed.await(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void start(BindableService service) throws IOException {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor().addService(service).build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    }

    private StreamResult stream(SubscribeMeasurementsRequest request, long timeoutSeconds) {
        var response = new StreamResult();
        FloodMonitorServiceGrpc.newStub(channel).withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
                .subscribeMeasurements(request, response);
        return response;
    }

    private static final class StreamResult implements StreamObserver<Measurement> {
        private final CompletableFuture<Status.Code> status = new CompletableFuture<>();

        @Override
        public void onNext(Measurement value) {
            status.completeExceptionally(new AssertionError("Unexpected measurement"));
        }

        @Override
        public void onError(Throwable error) {
            status.complete(Status.fromThrowable(error).getCode());
        }

        @Override
        public void onCompleted() {
            status.complete(Status.Code.OK);
        }
    }
}
