package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.config.DeviceConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile({"import", "poll"})
@Order(2)
public class PublicWeatherStationSync implements ApplicationRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(PublicWeatherStationSync.class);

    private final DeviceConfiguration devices;
    private final PublicWeatherStationService stations;
    private final MeasurementIngestionService measurements;
    private final DeviceInfoService deviceInfo;

    public PublicWeatherStationSync(DeviceConfiguration devices, PublicWeatherStationService stations,
                                    MeasurementIngestionService measurements, DeviceInfoService deviceInfo) {
        this.devices = devices;
        this.stations = stations;
        this.measurements = measurements;
        this.deviceInfo = deviceInfo;
    }

    @Override
    public void run(ApplicationArguments args) {
        refreshAll();
    }

    @Scheduled(fixedDelayString = "${weather.arpav.refresh-interval:PT15M}")
    public void refreshAll() {
        for (String deviceId : devices.ids()) {
            try {
                refresh(deviceId);
            } catch (RuntimeException ex) {
                LOGGER.warn("Could not refresh public weather measurements for configured device {}: {}",
                        deviceId, ex.getMessage());
            }
        }
    }

    private void refresh(String deviceId) {
        var station = stations.nearestStationForDevice(deviceId);
        deviceInfo.upsert(station.deviceId(), station.provider(), station.latitude(), station.longitude());
        var observations = stations.provider().observations(station);
        measurements.ingestPublicStationMeasurements(station.deviceId(), observations);
        LOGGER.info("Stored {} public measurements for {} from {} station {} ({})",
                observations.size(), deviceId, station.provider(), station.stationId(), station.name());
    }
}
