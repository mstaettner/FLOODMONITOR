package com.example.floodmonitor.grpc;

import com.example.floodmonitor.grpc.v1.Location;
import com.example.floodmonitor.grpc.v1.Station;
import com.example.floodmonitor.grpc.v1.WarningLevel;

final class StationMapper {

    private StationMapper() {
    }

    static Station toProto(com.example.floodmonitor.model.Station station) {
        Station.Builder message = Station.newBuilder()
                .setId(station.getId())
                .setName(station.getName())
                .setRiver(station.getRiver())
                .setNormalWaterLevel(station.getNormalWaterLevel())
                .setWarningWaterLevel(station.getWarningWaterLevel())
                .setCriticalWaterLevel(station.getCriticalWaterLevel())
                .setIsActive(station.isActive());
        if (station.getLocation() != null) {
            message.setLocation(Location.newBuilder()
                    .setLatitude(station.getLocation().getLatitude())
                    .setLongitude(station.getLocation().getLongitude()));
        }
        return message.build();
    }

    static com.example.floodmonitor.model.WarningLevel toDomain(WarningLevel warningLevel) {
        return switch (warningLevel) {
            case WARNING_LEVEL_NORMAL -> com.example.floodmonitor.model.WarningLevel.NORMAL;
            case WARNING_LEVEL_WARNING -> com.example.floodmonitor.model.WarningLevel.WARNING;
            case WARNING_LEVEL_CRITICAL -> com.example.floodmonitor.model.WarningLevel.CRITICAL;
            case WARNING_LEVEL_UNKNOWN -> com.example.floodmonitor.model.WarningLevel.UNKNOWN;
            case WARNING_LEVEL_UNSPECIFIED, UNRECOGNIZED ->
                    throw new IllegalArgumentException("Invalid warning level filter");
        };
    }
}
