package com.pdipatria.sensibo.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class DeviceInfoService {
    private static final String UPSERT = """
            MERGE INTO device_info AS target
            USING (VALUES (?, ?, ?, ?)) AS source (device_id, source_type, latitude, longitude)
            ON target.device_id = source.device_id
            WHEN MATCHED THEN UPDATE SET
                source_type = source.source_type,
                latitude = source.latitude,
                longitude = source.longitude,
                updated_at = CURRENT_TIMESTAMP
            WHEN NOT MATCHED THEN INSERT (device_id, source_type, latitude, longitude, updated_at)
                VALUES (source.device_id, source.source_type, source.latitude, source.longitude, CURRENT_TIMESTAMP)
            """;
    private static final String UPDATE = """
            UPDATE device_info
            SET source_type = ?, latitude = ?, longitude = ?, updated_at = CURRENT_TIMESTAMP
            WHERE device_id = ?
            """;

    private final JdbcTemplate jdbc;

    public DeviceInfoService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void upsert(String deviceId, String sourceType, double latitude, double longitude) {
        try {
            jdbc.update(UPSERT, deviceId, sourceType, latitude, longitude);
        } catch (DuplicateKeyException ex) {
            // PostgreSQL MERGE can race when two startup/scheduled refreshes both
            // observe a missing row and attempt to insert the same station.
            int updated = jdbc.update(UPDATE, sourceType, latitude, longitude, deviceId);
            if (updated == 0) throw ex;
        }
    }
}
