package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationAlert;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.repository.StationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WarningCalculationTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);
    private static final String RIVER = "TestRiver";

    private final StationRepository repository = new StationRepository();
    private final SimulationService simulation = new SimulationService(repository, CLOCK);

    @ParameterizedTest
    @CsvSource({
            "199.99, NORMAL",
            "200.00, WARNING",
            "299.99, WARNING",
            "300.00, CRITICAL"
    })
    void appliesThresholdsAtTheirExactBoundaries(double waterLevel, WarningLevel expected) {
        assertThat(simulation.calculateWarningLevel(station("test"), waterLevel, null, 0, StationStatus.ONLINE))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "185.00, 200.00, 10.00, WARNING",
            "184.99, 200.00, 0.00, CRITICAL",
            "200.00, 200.00, 10.01, CRITICAL",
            "184.00, 199.99, 10.01, NORMAL"
    })
    void appliesEarlyWarningOnlyBeyondTheLimitsAndAtTheWarningThreshold(
            double previousLevel, double waterLevel, double rainfall, WarningLevel expected) {
        Measurement previous = measurement(NOW.minusSeconds(10), previousLevel, WarningLevel.NORMAL);
        assertThat(simulation.calculateWarningLevel(station("test"), waterLevel, previous, rainfall, StationStatus.ONLINE))
                .isEqualTo(expected);
    }

    @Test
    void doesNotEscalateHeavyRainWithoutPreviousMeasurement() {
        assertThat(simulation.calculateWarningLevel(station("test"), 200.0, null, 10.01, StationStatus.ONLINE))
                .isEqualTo(WarningLevel.WARNING);
    }

    @Test
    void invalidReadingsReceiveUnknownEvenAboveTheCriticalThreshold() {
        Station station = station("test");
        assertThat(simulation.calculateWarningLevel(station, 400.0, null, 0, StationStatus.OFFLINE))
                .isEqualTo(WarningLevel.UNKNOWN);
        assertThat(simulation.calculateWarningLevel(station, 400.0, null, 0, null))
                .isEqualTo(WarningLevel.UNKNOWN);
        assertThat(simulation.calculateWarningLevel(station, Double.NaN, null, 0, StationStatus.ONLINE))
                .isEqualTo(WarningLevel.UNKNOWN);
        assertThat(simulation.calculateWarningLevel(station, -0.01, null, 0, StationStatus.ONLINE))
                .isEqualTo(WarningLevel.UNKNOWN);
        station.setActive(false);
        assertThat(simulation.calculateWarningLevel(station, 400.0, null, 0, StationStatus.ONLINE))
                .isEqualTo(WarningLevel.UNKNOWN);
    }

    @Test
    void usesTheSameAgeBoundaryForStationFiltersAndCurrentAlerts() {
        store("fresh", measurement(NOW.minusSeconds(60), 250, WarningLevel.WARNING));
        store("stale", measurement(NOW.minusSeconds(60).minusNanos(1), 300, WarningLevel.CRITICAL));
        store("future", measurement(NOW.plusNanos(1), 300, WarningLevel.CRITICAL));
        Measurement offline = measurement(NOW, 300, WarningLevel.CRITICAL);
        offline.setStatus(StationStatus.OFFLINE);
        store("offline", offline);
        repository.save(station("missing"));

        assertThat(simulation.getStations(RIVER, null, WarningLevel.UNKNOWN))
                .extracting(Station::getId).containsExactlyInAnyOrder("stale", "future", "offline", "missing");
        assertThat(simulation.getAlerts(RIVER, WarningLevel.UNKNOWN))
                .extracting(StationAlert::getStationId).containsExactlyInAnyOrder("stale", "future", "offline", "missing");
        assertThat(simulation.getCurrentAlerts(RIVER, null))
                .extracting(StationAlert::getStationId).containsExactly("fresh");
        assertThat(simulation.getLatestMeasurement("stale").orElseThrow().getWarningLevel())
                .isEqualTo(WarningLevel.CRITICAL);
    }

    @Test
    void recomputesAllProvidedWarningLevelsBeforeSaving() {
        Station station = station("imported");
        Measurement first = measurement(NOW.minusSeconds(10), 195, WarningLevel.CRITICAL);
        Measurement second = measurement(NOW, 220, WarningLevel.NORMAL);
        station.setMeasurements(List.of(first, second));

        simulation.addStation(station);

        assertThat(first.getWarningLevel()).isEqualTo(WarningLevel.NORMAL);
        assertThat(second.getWarningLevel()).isEqualTo(WarningLevel.CRITICAL);
    }

    private static Station station(String id) {
        return new Station(id, id, RIVER, new Location(0, 0), 100, 200, 300, true);
    }

    private void store(String id, Measurement measurement) {
        Station station = station(id);
        station.setMeasurements(List.of(measurement));
        repository.save(station);
    }

    private static Measurement measurement(LocalDateTime timestamp, double waterLevel, WarningLevel warning) {
        return new Measurement(timestamp, waterLevel, 0, 0, 15, 85, StationStatus.ONLINE, warning);
    }
}
