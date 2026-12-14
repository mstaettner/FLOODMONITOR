package com.example.floodmonitor.service;

import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.model.*;
import com.example.floodmonitor.repository.StationRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Service
public class SimulationService {

    private static final double RAPID_RISE_CM = 15.0;
    private static final double HEAVY_RAIN_MM_PER_HOUR = 10.0;

    private final StationRepository stationRepository;
    private final Clock clock;
    private final MeasurementFeed measurementFeed = new MeasurementFeed();

    @Value("${measurement.max-age-seconds:60}")
    private long maxMeasurementAgeSeconds = 60;
    private final Random random = new Random();
    @Value("${simulation.enabled:true}")
    private boolean simulationEnabled = true;

    @Autowired
    public SimulationService(StationRepository stationRepository) {
        this(stationRepository, Clock.systemUTC());
    }

    SimulationService(StationRepository stationRepository, Clock clock) {
        this.stationRepository = stationRepository;
        this.clock = clock;
        initStations();
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private void initStations() {
        Location loc1 = new Location(48.2082, 16.3738);
        Station vienna = new Station("1", "Station Vienna", "Donau", loc1, 150.0, 300.0, 450.0, true);

        Location loc2 = new Location(48.3069, 14.2858);
        Station linz = new Station("2", "Station Linz", "Donau", loc2, 120.0, 250.0, 380.0, true);

        Location loc3 = new Location(47.8095, 13.0550);
        Station salzburg = new Station("3", "Station Salzburg", "Salzach", loc3, 90.0, 190.0, 290.0, true);

        stationRepository.save(vienna);
        stationRepository.save(linz);
        stationRepository.save(salzburg);

        // Ersten Initial-Messwert erzeugen
        for (Station s : stationRepository.findAll()) {
            generateNextMeasurement(s, null);
        }
    }

    @Scheduled(fixedRateString = "${simulation.interval:10000}")
    public synchronized void runSimulationCycle() {
        if (!simulationEnabled) {
            return;
        }
        for (Station station : stationRepository.findAll()) {
            if (!station.isActive()) {
                continue;
            }

            List<Measurement> history = stationRepository.findMeasurements(station);
            int size = history.size();
            Measurement previous = size == 0 ? null : history.get(size - 1);
            if (previous != null && previous.getStatus() != StationStatus.ONLINE) {
                continue;
            }

            generateNextMeasurement(station, previous);
        }
    }

    private void generateNextMeasurement(Station station, Measurement prev) {
        var publish = measurementFeed.recipients();

        double lastLevel = (prev != null) ? prev.getWaterLevel() : station.getNormalWaterLevel();
        double lastBattery = (prev != null) ? prev.getBatteryLevel() : 100.0;
        double lastTemp = (prev != null) ? prev.getTemperature() : 15.0;

        double rainfall = Math.round((random.nextDouble() * 15.0) * 10.0) / 10.0;
        double temperature = Math.round((lastTemp + (random.nextDouble() - 0.5)) * 10.0) / 10.0;

        double delta = (rainfall > 3.0) ? (rainfall * 0.8) : ((random.nextDouble() - 0.55) * 2.0);
        double currentWaterLevel = Math.max(0.0, Math.round((lastLevel + delta) * 100.0) / 100.0);

        double levelInMeters = currentWaterLevel / 100.0;
        double flowRate = Math.round((5.0 * Math.pow(levelInMeters, 1.5)) * 100.0) / 100.0;

        double batteryLevel = Math.min(100.0, Math.max(0.0, Math.round((lastBattery - 0.2) * 10.0) / 10.0));

        StationStatus status = StationStatus.ONLINE;
        if (batteryLevel < 10.0) {
            status = StationStatus.MAINTENANCE;
        }

        // --- WARNSTUFE ZENTRAL BERECHNEN ---
        WarningLevel warningLevel = calculateWarningLevel(station, currentWaterLevel, prev, rainfall, status);

        Measurement newMeasurement = new Measurement(
                nowUtc(),
                currentWaterLevel,
                flowRate,
                rainfall,
                temperature,
                batteryLevel,
                status,
                warningLevel
        );

        stationRepository.addMeasurement(station, newMeasurement);
        publish.accept(new MeasurementFeed.Update(station.getId(), newMeasurement));
    }

    /**
     * Serverseitige Berechnung der Warnstufe basierend auf Schwellenwerten,
     * Anstiegsgeschwindigkeit und Niederschlag.
     */
    public WarningLevel calculateWarningLevel(Station station, Double currentWaterLevel, Measurement previousMeasurement, double rainfall, StationStatus status) {
        if (!isValidWaterLevel(station, currentWaterLevel, status)) {
            return WarningLevel.UNKNOWN;
        }

        // Regel 2: Kritischer Wasserstand -> CRITICAL
        if (currentWaterLevel >= station.getCriticalWaterLevel()) {
            return WarningLevel.CRITICAL;
        }

        if (currentWaterLevel < station.getWarningWaterLevel()) {
            return WarningLevel.NORMAL;
        }

        // A previous sample is required for the early warning rule.
        if (previousMeasurement != null
                && (currentWaterLevel > previousMeasurement.getWaterLevel() + RAPID_RISE_CM
                    || rainfall > HEAVY_RAIN_MM_PER_HOUR)) {
            return WarningLevel.CRITICAL;
        }
        return WarningLevel.WARNING;
    }

    private static boolean isValidWaterLevel(Station station, Double waterLevel, StationStatus status) {
        return station.isActive() && status != null && status != StationStatus.OFFLINE
                && waterLevel != null && Double.isFinite(waterLevel) && waterLevel >= 0.0;
    }

    public List<Station> getStations() {
        return stationRepository.findAll();
    }

    public List<Station> getStations(String river, Boolean active, WarningLevel warningLevel) {
        LocalDateTime now = nowUtc();
        return stationRepository.findAll().stream()
                .filter(station -> river == null || river.isBlank() || river.equalsIgnoreCase(station.getRiver()))
                .filter(station -> active == null || station.isActive() == active)
                .filter(station -> warningLevel == null || currentWarningLevel(station, stationRepository.findLatestMeasurement(station).orElse(null), now) == warningLevel)
                .collect(Collectors.toList());
    }

    public Optional<Station> getStationById(String id) {
        return stationRepository.findById(id);
    }

    public List<Measurement> getMeasurements(String id, LocalDateTime from, LocalDateTime to,
                                             Integer limit, WarningLevel warningLevel) {
        Station station = getStationById(id)
                .orElseThrow(() -> new com.example.floodmonitor.exception.StationNotFoundException("Station " + id + " wurde nicht gefunden"));
        return stationRepository.findMeasurements(station).stream()
                .filter(measurement -> measurement.getTimestamp() != null)
                .filter(measurement -> from == null || !measurement.getTimestamp().isBefore(from))
                .filter(measurement -> to == null || !measurement.getTimestamp().isAfter(to))
                .filter(measurement -> warningLevel == null || measurement.getWarningLevel() == warningLevel)
                .sorted(Comparator.comparing(Measurement::getTimestamp).reversed())
                .limit(limit == null ? Long.MAX_VALUE : limit)
                .collect(Collectors.toList());
    }

    public Optional<Measurement> getLatestMeasurement(String id) {
        Station station = getStationById(id)
                .orElseThrow(() -> new com.example.floodmonitor.exception.StationNotFoundException("Station " + id + " wurde nicht gefunden"));
        return stationRepository.findLatestMeasurement(station);
    }

    public MeasurementStatistics getStatistics(String id) {
        Station station = getStationById(id)
                .orElseThrow(() -> new com.example.floodmonitor.exception.StationNotFoundException("Station " + id + " wurde nicht gefunden"));
        List<Measurement> measurements = stationRepository.findMeasurements(station);
        if (measurements.isEmpty()) {
            throw new com.example.floodmonitor.exception.StationNotFoundException("Für Station " + id + " existieren noch keine Messungen");
        }
        DoubleSummaryStatistics waterLevels = measurements.stream().mapToDouble(Measurement::getWaterLevel).summaryStatistics();
        double averageFlow = measurements.stream().mapToDouble(Measurement::getFlowRate).average().orElse(0.0);
        double totalRainfall = measurements.stream().mapToDouble(Measurement::getRainfall).sum();
        long warningCount = measurements.stream().filter(m -> m.getWarningLevel() == WarningLevel.WARNING
                || m.getWarningLevel() == WarningLevel.CRITICAL).count();
        long criticalCount = measurements.stream().filter(m -> m.getWarningLevel() == WarningLevel.CRITICAL).count();
        return new MeasurementStatistics(waterLevels.getMin(), waterLevels.getMax(), waterLevels.getAverage(),
                averageFlow, totalRainfall, measurements.size(), warningCount, criticalCount);
    }

    public List<StationAlert> getAlerts(String river, WarningLevel warningLevel) {
        LocalDateTime now = nowUtc();
        return stationRepository.findAll().stream()
                .filter(station -> river == null || river.isBlank()
                        || river.equalsIgnoreCase(station.getRiver()))
                .map(station -> {
                    Measurement current = stationRepository.findLatestMeasurement(station).orElse(null);
                    WarningLevel level = currentWarningLevel(station, current, now);
                    return new StationAlert(station.getId(), station.getName(), station.getRiver(), current, level);
                })
                .filter(alert -> warningLevel == null || alert.getWarningLevel() == warningLevel)
                .collect(Collectors.toList());
    }

    public List<StationAlert> getCurrentAlerts(String river, WarningLevel warningLevel) {
        return getAlerts(river, warningLevel).stream()
                .filter(alert -> alert.getWarningLevel() == WarningLevel.WARNING
                        || alert.getWarningLevel() == WarningLevel.CRITICAL)
                .toList();
    }

    private WarningLevel currentWarningLevel(Station station, Measurement measurement, LocalDateTime now) {
        if (measurement == null || !isValidWaterLevel(station, measurement.getWaterLevel(), measurement.getStatus())
                || measurement.getTimestamp() == null || measurement.getTimestamp().isAfter(now)
                || measurement.getTimestamp().isBefore(now.minusSeconds(maxMeasurementAgeSeconds))
                || measurement.getWarningLevel() == null) {
            return WarningLevel.UNKNOWN;
        }
        return measurement.getWarningLevel();
    }

    public Runnable subscribeMeasurements(String stationId, WarningLevel warningLevel,
                                          Consumer<MeasurementFeed.Update> listener) {
        return measurementFeed.subscribe(update -> {
            if (stationId.equals(update.stationId())
                    && (warningLevel == null || warningLevel == update.measurement().getWarningLevel())) {
                listener.accept(update);
            }
        });
    }

    public Station addStation(Station station) {
        if (station.getName() == null || station.getName().isBlank()
                || station.getRiver() == null || station.getRiver().isBlank()
                || station.getLocation() == null) {
            throw new IllegalArgumentException("Name, Fluss und Standort der Station sind erforderlich.");
        }
        List<Measurement> ordered = stationRepository.findMeasurements(station).stream()
                .sorted(Comparator.comparing(Measurement::getTimestamp,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        Measurement previous = null;
        for (Measurement measurement : ordered) {
            WarningLevel calculated = calculateWarningLevel(station, measurement.getWaterLevel(), previous,
                    measurement.getRainfall(), measurement.getStatus());
            measurement.setWarningLevel(calculated);
            if (measurement.getTimestamp() != null && calculated != WarningLevel.UNKNOWN) {
                previous = measurement;
            }
        }
        return stationRepository.save(station);
    }
}
