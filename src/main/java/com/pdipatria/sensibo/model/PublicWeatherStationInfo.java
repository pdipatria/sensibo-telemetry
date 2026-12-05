package com.pdipatria.sensibo.model;

public record PublicWeatherStationInfo(
        String provider,
        String stationId,
        String name,
        double latitude,
        double longitude,
        double distanceMeters
) {
    public static PublicWeatherStationInfo from(PublicWeatherStation station) {
        return new PublicWeatherStationInfo(station.provider(), station.stationId(), station.name(),
                station.latitude(), station.longitude(), station.distanceMeters());
    }
}
