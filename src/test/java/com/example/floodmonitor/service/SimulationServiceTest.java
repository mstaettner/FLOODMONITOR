package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.repository.StationRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulationServiceTest {

    private final StationRepository repository = new StationRepository();
    private final SimulationService simulation = new SimulationService(repository);

    @Test
    void initializesThreeStationsAndSkipsInactiveAndNonOperationalStations() {
        assertThat(simulation.getStations()).extracting(Station::getId).containsExactly("1", "2", "3");
        Station active = station("1");
        Station inactive = station("2");
        Station offline = station("3");
        inactive.setActive(false);
        offline.getMeasurements().get(0).setStatus(StationStatus.OFFLINE);

        simulation.runSimulationCycle();

        assertThat(active.getMeasurements()).hasSize(2);
        assertThat(inactive.getMeasurements()).hasSize(1);
        assertThat(offline.getMeasurements()).hasSize(1);
    }

    @Test
    void usesPreviousReadingsAndKeepsWaterLevelDischargeAndBatteryConsistent() {
        Station operating = station("1");
        operating.setMeasurements(List.of(previousMeasurement(200, 80)));
        Station atFloor = station("2");
        atFloor.setMeasurements(List.of(previousMeasurement(-100, 0)));
        Station aboveBatteryCeiling = station("3");
        aboveBatteryCeiling.setMeasurements(List.of(previousMeasurement(150, 110)));

        simulation.runSimulationCycle();

        Measurement sample = operating.getMeasurements().get(1);
        assertThat(sample.getBatteryLevel()).isEqualTo(79.8);
        if (sample.getRainfall() > 3.0) {
            assertThat(sample.getWaterLevel()).isEqualTo(Math.round((200 + sample.getRainfall() * 0.8) * 100.0) / 100.0);
        } else {
            assertThat(sample.getWaterLevel()).isBetween(198.9, 200.9);
        }
        double discharge = 5.0 * Math.pow(sample.getWaterLevel() / 100.0, 1.5);
        assertThat(sample.getFlowRate()).isEqualTo(Math.round(discharge * 100.0) / 100.0);
        assertThat(atFloor.getMeasurements().get(1).getWaterLevel()).isZero();
        assertThat(atFloor.getMeasurements().get(1).getBatteryLevel()).isZero();
        assertThat(aboveBatteryCeiling.getMeasurements().get(1).getBatteryLevel()).isEqualTo(100.0);
    }

    @Test
    void concurrentRegistrationsGetDistinctIdsAndSkipOccupiedCandidate() throws Exception {
        Station reserved = registration("5");
        simulation.addStation(reserved);
        var executor = Executors.newFixedThreadPool(4);
        var start = new CountDownLatch(1);
        var tasks = new ArrayList<Callable<String>>();
        for (int index = 0; index < 12; index++) {
            tasks.add(() -> {
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Start signal missing");
                }
                return simulation.addStation(registration(null)).getId();
            });
        }
        try {
            var results = tasks.stream().map(executor::submit).toList();
            start.countDown();
            var ids = new ArrayList<String>();
            for (var result : results) {
                ids.add(result.get(5, TimeUnit.SECONDS));
            }
            assertThat(ids).hasSize(12).doesNotHaveDuplicates().doesNotContain("5");
        } finally {
            executor.shutdownNow();
        }

        Station duplicate = registration("5");
        assertThatThrownBy(() -> simulation.addStation(duplicate)).isInstanceOf(IllegalArgumentException.class);
        assertThat(repository.findById("5")).containsSame(reserved);
    }

    private static Station registration(String id) {
        return new Station(id, "Registration test", "Donau", new Location(0, 0), 100, 200, 300, true);
    }

    private Station station(String id) {
        return repository.findById(id).orElseThrow();
    }

    private static Measurement previousMeasurement(double waterLevel, double batteryLevel) {
        return new Measurement(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1),
                waterLevel, 0, 0, 15, batteryLevel, StationStatus.ONLINE, WarningLevel.NORMAL);
    }
}
