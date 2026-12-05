package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.model.Measurement;
import com.pdipatria.sensibo.model.PublicWeatherStation;

import java.util.List;

/** Adapter contract for station discovery and observation retrieval from public weather providers. */
public interface PublicWeatherStationProvider {
    String providerId();

    List<PublicWeatherStation> stations();

    List<Measurement> observations(PublicWeatherStation station);

    default PublicWeatherStation nearest(double latitude, double longitude) {
        return stations().stream()
                .map(station -> new PublicWeatherStation(station.provider(), station.stationId(), station.name(),
                        station.latitude(), station.longitude(), station.observationsUri(),
                        distanceMeters(latitude, longitude, station.latitude(), station.longitude())))
                .min(java.util.Comparator.comparingDouble(PublicWeatherStation::distanceMeters))
                .orElseThrow(() -> new IllegalStateException("No public weather stations are available"));
    }

    private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earthRadius = 6_371_000.0;
        double deltaLat = Math.toRadians(lat2 - lat1);
        double deltaLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(deltaLat / 2) * Math.sin(deltaLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(deltaLon / 2) * Math.sin(deltaLon / 2);
        return earthRadius * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
