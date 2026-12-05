package com.pdipatria.sensibo.model;

import java.net.URI;

public record PublicWeatherStation(
        String provider,
        String stationId,
        String name,
        double latitude,
        double longitude,
        URI observationsUri,
        double distanceMeters
) {
    public String deviceId() {
        return provider + ":" + stationId;
    }
}
