package com.example.floodmonitor.repository;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Repository
public class StationRepository {
    private final List<Station> stations = new ArrayList<>();

    public synchronized List<Station> findAll() {
        return new ArrayList<>(stations);
    }

    public synchronized Optional<Station> findById(String id) {
        return stations.stream().filter(s -> s.getId().equals(id)).findFirst();
    }

    public List<Measurement> findMeasurements(Station station) {
        return List.copyOf(station.getMeasurements());
    }

    public Optional<Measurement> findLatestMeasurement(Station station) {
        return station.getMeasurements().stream()
                .max(Comparator.comparing(Measurement::getTimestamp,
                        Comparator.nullsFirst(Comparator.naturalOrder())));
    }

    public void addMeasurement(Station station, Measurement measurement) {
        station.getMeasurements().add(measurement);
    }

    public synchronized Station save(Station station) {
        if (station.getId() == null || station.getId().isBlank()) {
            int candidate = stations.size() + 1;
            while (findById(String.valueOf(candidate)).isPresent()) {
                candidate++;
            }
            station.setId(String.valueOf(candidate));
        } else if (findById(station.getId()).isPresent()) {
            throw new IllegalArgumentException("Eine Station mit dieser ID existiert bereits");
        }
        stations.add(station);
        return station;
    }
}
