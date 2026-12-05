package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.model.Measurement;
import com.pdipatria.sensibo.model.SensiboResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class MeasurementIngestionService {
    private static final String INSERT = """
        MERGE INTO measurement AS target
        USING (VALUES (?, ?, ?, ?, ?)) AS source
            (device_id, measurement_type, measured_at, value, import_seq_num)
        ON target.device_id = source.device_id
            AND target.measurement_type = source.measurement_type
            AND target.measured_at = source.measured_at
        WHEN MATCHED THEN UPDATE SET
            import_seq_num = source.import_seq_num
        WHEN NOT MATCHED THEN INSERT (device_id, measurement_type, measured_at, value, import_seq_num)
            VALUES (source.device_id, source.measurement_type, source.measured_at,
                    source.value, source.import_seq_num)
        """;

    private final JdbcTemplate jdbc;
    public MeasurementIngestionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void ingest(String deviceId, int seq, SensiboResponse response) {
        Assert.notNull(response, "Response must not be null");
        Assert.isTrue("success".equals(response.status()), "Response must have success status");
        Assert.notNull(response.result(), "Response result must not be null");
        persist(deviceId, seq, "TEMPERATURE", response.result().temperature());
        persist(deviceId, seq, "HUMIDITY", response.result().humidity());
        jdbc.update("UPDATE import_execution SET status = 'SUCCEEDED', completed_at = CURRENT_TIMESTAMP WHERE device_id = ? AND import_seq_num = ?", deviceId, seq);
    }

    @Transactional
    public void ingestPublicStationMeasurements(String stationDeviceId, List<Measurement> measurements) {
        Assert.hasText(stationDeviceId, "Station device ID must not be empty");
        Assert.notNull(measurements, "Measurements must not be null");
        jdbc.batchUpdate(INSERT, measurements, 500, (statement, measurement) -> {
            Assert.notNull(measurement, "Measurement must not be null");
            Assert.notNull(measurement.type(), "Measurement type must not be null");
            Assert.isTrue(measurement.type().equals("TEMPERATURE") || measurement.type().equals("HUMIDITY"),
                    "Unsupported measurement type");
            Assert.notNull(measurement.time(), "Measurement time must not be null");
            Assert.isTrue(Double.isFinite(measurement.value()), "Measurement value must be finite");
            statement.setString(1, stationDeviceId);
            statement.setString(2, measurement.type());
            statement.setObject(3, measurement.time().atOffset(ZoneOffset.UTC));
            statement.setDouble(4, measurement.value());
            statement.setNull(5, java.sql.Types.INTEGER);
        });
    }

    private void persist(String deviceId, int seq, String type, List<Measurement> measurements) {
        Assert.notNull(measurements, type + " measurements must not be null");
        jdbc.batchUpdate(INSERT, measurements, 500, (statement, measurement) -> {
            Assert.notNull(measurement, "Measurement must not be null");
            Assert.notNull(measurement.time(), "Measurement time must not be null");
            Assert.isTrue(Double.isFinite(measurement.value()), "Measurement value must be finite");
            statement.setString(1, deviceId);
            statement.setString(2, type);
            statement.setObject(3, measurement.time().atOffset(ZoneOffset.UTC));
            statement.setDouble(4, measurement.value());
            statement.setInt(5, seq);
        });
    }

    public List<Measurement> fetchMeasurements(String deviceId, Instant from, Instant to) {
        StringBuilder sql = new StringBuilder("SELECT measurement_type, measured_at, value FROM measurement WHERE 1 = 1");
        java.util.List<Object> parameters = new java.util.ArrayList<>();
        if (deviceId != null && !deviceId.isBlank()) {
            sql.append(" AND device_id = ?");
            parameters.add(deviceId);
        }
        if (from != null) {
            sql.append(" AND measured_at >= ?");
            parameters.add(java.sql.Timestamp.from(from));
        }
        if (to != null) {
            sql.append(" AND measured_at <= ?");
            parameters.add(java.sql.Timestamp.from(to));
        }
        sql.append(" ORDER BY measured_at, measurement_type");
        return jdbc.query(sql.toString(), (rs, rowNum) -> new Measurement(
                rs.getString("measurement_type"),
                rs.getTimestamp("measured_at").toInstant(),
                rs.getDouble("value")), parameters.toArray());
    }

    public List<String> findDistinctDeviceIds() {
        return jdbc.query("SELECT DISTINCT device_id FROM measurement WHERE device_id IS NOT NULL AND device_id <> ''",
                (rs, rowNum) -> rs.getString("device_id")).stream()
                .sorted(java.util.Comparator.comparing((String id) -> id.contains(":")).thenComparing(String::compareToIgnoreCase))
                .toList();
    }
}
