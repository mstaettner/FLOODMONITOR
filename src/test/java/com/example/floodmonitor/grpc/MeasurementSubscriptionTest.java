package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.service.MeasurementFeed;
import com.example.floodmonitor.service.SimulationService;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MeasurementSubscriptionTest {

    @Mock private ServerCallStreamObserver<Measurement> observer;
    @Mock private SimulationService simulation;
    @Mock private Runnable unsubscribe;

    @Captor private ArgumentCaptor<Consumer<MeasurementFeed.Update>> listener;
    @Captor private ArgumentCaptor<Runnable> readiness;
    @Captor private ArgumentCaptor<Runnable> cancellation;

    @BeforeEach
    void registerSubscription() {
        when(simulation.subscribeMeasurements(eq("1"), isNull(), any())).thenReturn(unsubscribe);
        new MeasurementSubscription(observer).register(simulation, "1", null);
        verify(simulation).subscribeMeasurements(eq("1"), isNull(), listener.capture());
        verify(observer).setOnReadyHandler(readiness.capture());
        verify(observer).setOnCancelHandler(cancellation.capture());
    }

    @Test
    void closesWithResourceExhaustedOnceWhenTheThirtyThirdMeasurementArrives() {
        for (int sample = 1; sample <= 32; sample++) {
            publish(sample);
        }
        verify(observer, never()).onError(any());
        verify(observer, never()).onNext(any());

        publish(33);
        publish(34);
        readiness.getValue().run();
        cancellation.getValue().run();

        var terminalError = ArgumentCaptor.forClass(Throwable.class);
        verify(observer).onError(terminalError.capture());
        assertThat(Status.fromThrowable(terminalError.getValue()).getCode()).isEqualTo(Status.Code.RESOURCE_EXHAUSTED);
        verify(unsubscribe).run();
        verify(observer, never()).onNext(any());
        verify(observer, never()).onCompleted();
    }

    @Test
    void deliversQueuedMeasurementsInOrderWhenTheTransportIsReady() {
        publish(1);
        publish(2);
        verify(observer, never()).onNext(any());

        when(observer.isReady()).thenReturn(true);
        readiness.getValue().run();

        var delivered = ArgumentCaptor.forClass(Measurement.class);
        verify(observer, times(2)).onNext(delivered.capture());
        assertThat(delivered.getAllValues()).extracting(Measurement::getWaterLevel).containsExactly(1.0, 2.0);
        verify(observer, never()).onError(any());
    }

    @Test
    void cancellationDiscardsTheBufferAndRemovesTheListenerOnlyOnce() {
        publish(1);
        cancellation.getValue().run();
        readiness.getValue().run();
        publish(2);
        cancellation.getValue().run();

        verify(unsubscribe).run();
        verify(observer, never()).onNext(any());
        verify(observer, never()).onCompleted();
        verify(observer, never()).onError(any());
    }

    private void publish(int waterLevel) {
        var measurement = new com.example.floodmonitor.model.Measurement(
                LocalDateTime.of(2026, 12, 13, 12, 0), waterLevel, 0, 0, 15, 90,
                StationStatus.ONLINE, WarningLevel.NORMAL);
        listener.getValue().accept(new MeasurementFeed.Update("1", measurement));
    }
}
