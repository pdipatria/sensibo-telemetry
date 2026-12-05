package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.client.SensiboClient;
import com.pdipatria.sensibo.config.DeviceConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Profile({"import", "poll"})
@Order(1)
public class DeviceLocationSync implements ApplicationRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceLocationSync.class);
    private final SensiboClient client;
    private final DeviceConfiguration devices;
    private final DeviceInfoService deviceInfo;

    public DeviceLocationSync(SensiboClient client, DeviceConfiguration devices, DeviceInfoService deviceInfo) {
        this.client = client;
        this.devices = devices;
        this.deviceInfo = deviceInfo;
    }

    @Override
    public void run(ApplicationArguments args) {
        refreshAll();
    }

    @Scheduled(fixedDelayString = "${sensibo.location.refresh-interval:PT24H}")
    public void refreshAll() {
        for (String deviceId : devices.ids()) {
            try {
                refresh(deviceId);
            } catch (RuntimeException ex) {
                // Location is auxiliary metadata. A temporary location API failure must not
                // interrupt measurement ingestion or disclose API credentials in logs.
                LOGGER.warn("Could not refresh the location for configured Sensibo device {}", deviceId);
            }
        }
    }

    private void refresh(String deviceId) {
        var response = client.fetchDeviceLocation(deviceId);
        List<Double> coordinates = response.result().location().latLon();
        if (coordinates.size() != 2) {
            throw new IllegalStateException("Sensibo returned an invalid coordinate pair");
        }
        double latitude = coordinates.get(0);
        double longitude = coordinates.get(1);
        if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
                || !Double.isFinite(longitude) || longitude < -180 || longitude > 180) {
            throw new IllegalStateException("Sensibo returned invalid coordinates");
        }
        deviceInfo.upsert(deviceId, "SENSIBO", latitude, longitude);
    }
}
