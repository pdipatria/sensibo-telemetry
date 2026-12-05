package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.model.PublicWeatherStation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.List;

@Service
public class PublicWeatherStationService {
    private final PublicWeatherStationProvider provider;
    private final JdbcTemplate jdbc;
    private final double maxDistanceMeters;

    public PublicWeatherStationService(PublicWeatherStationProvider provider, JdbcTemplate jdbc,
                                       @Value("${weather.max-station-distance-km:100}") double maxDistanceKm) {
        Assert.isTrue(Double.isFinite(maxDistanceKm) && maxDistanceKm > 0,
                "Maximum weather station distance must be greater than zero");
        this.provider = provider;
        this.jdbc = jdbc;
        this.maxDistanceMeters = maxDistanceKm * 1000;
    }

    public PublicWeatherStation nearestStationForDevice(String deviceId) {
        var rows = jdbc.query("SELECT latitude, longitude FROM device_info WHERE device_id = ?", (rs, rowNum) ->
                new double[]{rs.getDouble("latitude"), rs.getDouble("longitude")}, deviceId);
        if (rows.isEmpty()) throw new IllegalStateException("No stored location for configured device " + deviceId);
        double[] coordinates = rows.getFirst();
        PublicWeatherStation station = provider.nearest(coordinates[0], coordinates[1]);
        if (station.distanceMeters() > maxDistanceMeters) {
            throw new IllegalStateException("No " + provider.providerId() + " station within "
                    + Math.round(maxDistanceMeters / 1000) + " km of configured device " + deviceId);
        }
        return station;
    }

    public List<String> providerIds() {
        return List.of(provider.providerId());
    }

    public PublicWeatherStationProvider provider() {
        return provider;
    }
}
