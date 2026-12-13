package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.service.MeasurementFeed;
import com.example.floodmonitor.service.SimulationService;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;

import java.util.ArrayDeque;
import java.util.Queue;

final class MeasurementSubscription {

    private static final int BUFFER_LIMIT = 32;

    private final ServerCallStreamObserver<Measurement> observer;
    private final Queue<Measurement> pending = new ArrayDeque<>();
    private Runnable unsubscribe = () -> { };
    private boolean closed;

    MeasurementSubscription(ServerCallStreamObserver<Measurement> observer) {
        this.observer = observer;
    }

    void register(SimulationService simulation, String stationId, WarningLevel warning) {
        observer.setOnCancelHandler(this::cancel);
        observer.setOnReadyHandler(this::drain);
        synchronized (this) {
            if (!closed && !observer.isCancelled()) {
                unsubscribe = simulation.subscribeMeasurements(stationId, warning, this::accept);
            }
        }
    }

    private synchronized void accept(MeasurementFeed.Update update) {
        if (closed) {
            return;
        }
        if (observer.isCancelled()) {
            cancel();
            return;
        }
        if (pending.size() == BUFFER_LIMIT) {
            drain();
            if (closed) {
                return;
            }
            if (pending.size() == BUFFER_LIMIT) {
                fail(Status.RESOURCE_EXHAUSTED.withDescription("Subscription buffer is full").asRuntimeException());
                return;
            }
        }
        try {
            pending.add(MeasurementMapper.toProto(update.stationId(), update.measurement()));
        } catch (RuntimeException error) {
            fail(GrpcErrors.toStatus(error));
            return;
        }
        drain();
    }

    private synchronized void drain() {
        while (!closed && !pending.isEmpty() && observer.isReady() && !observer.isCancelled()) {
            try {
                observer.onNext(pending.remove());
            } catch (RuntimeException error) {
                fail(GrpcErrors.toStatus(error));
            }
        }
    }

    private void fail(StatusRuntimeException error) {
        cancel();
        if (!observer.isCancelled()) {
            observer.onError(error);
        }
    }

    private synchronized void cancel() {
        if (closed) {
            return;
        }
        closed = true;
        pending.clear();
        unsubscribe.run();
    }
}
