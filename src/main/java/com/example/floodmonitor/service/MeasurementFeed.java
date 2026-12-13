package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Measurement;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class MeasurementFeed {

    public record Update(String stationId, Measurement measurement) {
    }

    private final List<Consumer<Update>> listeners = new CopyOnWriteArrayList<>();

    public Runnable subscribe(Consumer<Update> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    // Capture the recipients before generation so subscribers never receive an in-progress sample.
    Consumer<Update> recipients() {
        List<Consumer<Update>> snapshot = List.copyOf(listeners);
        return update -> snapshot.forEach(listener -> listener.accept(update));
    }
}
