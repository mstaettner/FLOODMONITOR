package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.Measurement;
import com.example.floodmonitor.grpc.v1.StationStatus;
import com.example.floodmonitor.grpc.v1.WarningLevel;
import com.google.protobuf.Timestamp;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

final class MeasurementMapper {

    private MeasurementMapper() {
    }

    static Measurement toProto(String stationId, com.example.floodmonitor.model.Measurement measurement) {
        Measurement.Builder result = Measurement.newBuilder()
                .setStationId(stationId)
                .setWaterLevel(measurement.getWaterLevel())
                .setFlowRate(measurement.getFlowRate())
                .setRainfall(measurement.getRainfall())
                .setTemperature(measurement.getTemperature())
                .setBatteryLevel(measurement.getBatteryLevel())
                .setStatus(toProtoStatus(measurement.getStatus()))
                .setWarningLevel(toProtoWarning(measurement.getWarningLevel()));
        LocalDateTime time = measurement.getTimestamp();
        if (time != null) {
            result.setTimestamp(Timestamp.newBuilder()
                    .setSeconds(time.toEpochSecond(ZoneOffset.UTC)).setNanos(time.getNano()));
        }
        return result.build();
    }

    static LocalDateTime toUtc(Timestamp timestamp) {
        if (timestamp.getSeconds() < -62135596800L || timestamp.getSeconds() > 253402300799L
                || timestamp.getNanos() < 0 || timestamp.getNanos() > 999999999) {
            throw new IllegalArgumentException("Invalid timestamp");
        }
        return LocalDateTime.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos(), ZoneOffset.UTC);
    }

    private static StationStatus toProtoStatus(com.example.floodmonitor.model.StationStatus status) {
        if (status == null) {
            return StationStatus.STATION_STATUS_UNSPECIFIED;
        }
        return switch (status) {
            case ONLINE -> StationStatus.STATION_STATUS_ONLINE;
            case MAINTENANCE -> StationStatus.STATION_STATUS_MAINTENANCE;
            case OFFLINE -> StationStatus.STATION_STATUS_OFFLINE;
        };
    }

    private static WarningLevel toProtoWarning(com.example.floodmonitor.model.WarningLevel level) {
        if (level == null) {
            return WarningLevel.WARNING_LEVEL_UNSPECIFIED;
        }
        return switch (level) {
            case NORMAL -> WarningLevel.WARNING_LEVEL_NORMAL;
            case WARNING -> WarningLevel.WARNING_LEVEL_WARNING;
            case CRITICAL -> WarningLevel.WARNING_LEVEL_CRITICAL;
            case UNKNOWN -> WarningLevel.WARNING_LEVEL_UNKNOWN;
        };
    }
}
