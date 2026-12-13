package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.service.MeasurementFeed;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;

import java.util.ArrayDeque;
import java.util.Queue;

final class MeasurementSubscription {

    private static final int BUFFER_LIMIT = 32;

    private final ServerCallStreamObserver<Measurement> observer;
    private final String stationId;
    private final WarningLevel warning;
    private final Queue<Measurement> pending = new ArrayDeque<>();
    private Runnable unsubscribe = () -> { };
    private boolean closed;

    MeasurementSubscription(ServerCallStreamObserver<Measurement> observer, String stationId, WarningLevel warning) {
        this.observer = observer;
        this.stationId = stationId;
        this.warning = warning;
    }

    void register(MeasurementFeed feed) {
        observer.setOnCancelHandler(this::cancel);
        observer.setOnReadyHandler(this::drain);
        synchronized (this) {
            if (!closed && !observer.isCancelled()) {
                unsubscribe = feed.subscribe(this::accept);
            }
        }
    }

    private synchronized void accept(MeasurementFeed.Update update) {
        if (closed || !stationId.equals(update.stationId())
                || (warning != null && warning != update.measurement().getWarningLevel())) {
            return;
        }
        if (observer.isCancelled()) {
            cancel();
            return;
        }
        if (pending.size() == BUFFER_LIMIT) {
            cancel();
            observer.onError(Status.RESOURCE_EXHAUSTED.withDescription("Subscription buffer is full").asRuntimeException());
            return;
        }
        pending.add(MeasurementMapper.toProto(stationId, update.measurement()));
        drain();
    }

    private synchronized void drain() {
        while (!closed && !pending.isEmpty() && observer.isReady() && !observer.isCancelled()) {
            try {
                observer.onNext(pending.remove());
            } catch (RuntimeException error) {
                cancel();
                if (!observer.isCancelled()) {
                    observer.onError(GrpcErrors.toStatus(error));
                }
            }
        }
    }

    private synchronized void cancel() {
        closed = true;
        pending.clear();
        unsubscribe.run();
    }
}
