package com.pdipatria.sensibo.web;

import com.pdipatria.sensibo.config.DeviceConfiguration;
import com.pdipatria.sensibo.model.WeatherComparisonResponse;
import com.pdipatria.sensibo.service.WeatherComparisonService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/weather/comparison")
public class WeatherComparisonController {
    private final WeatherComparisonService comparisons;
    private final DeviceConfiguration devices;

    public WeatherComparisonController(WeatherComparisonService comparisons, DeviceConfiguration devices) {
        this.comparisons = comparisons;
        this.devices = devices;
    }

    @GetMapping(path = "/devices", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<String> devices() {
        return devices.ids();
    }

    @GetMapping(path = "/data", produces = MediaType.APPLICATION_JSON_VALUE)
    public WeatherComparisonResponse data(
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String types,
            @RequestParam(required = false) Integer sf) {
        if (devices.ids().isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "No Sensibo devices are configured");
        String selectedDeviceId = deviceId == null || deviceId.isBlank() ? devices.ids().getFirst() : deviceId.trim();
        if (!devices.ids().contains(selectedDeviceId)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown deviceId");
        if (sf != null && sf < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sf must be zero or greater");

        try {
            Instant upper = parse(to, true);
            if (upper == null) upper = Instant.now();
            Instant lower = parse(from, false);
            if (lower == null) lower = upper.minus(java.time.Duration.ofDays(7));
            List<String> selectedTypes = types == null || types.isBlank()
                    ? List.of("TEMPERATURE", "HUMIDITY")
                    : Arrays.stream(types.split(",")).map(String::trim).toList();
            return comparisons.compare(selectedDeviceId, lower, upper, selectedTypes, sf == null ? 3 : sf);
        } catch (DateTimeParseException | IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
        }
    }

    private Instant parse(String value, boolean endOfDate) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (DateTimeParseException ignoredOffset) {
                LocalDate date = LocalDate.parse(value);
                return endOfDate ? date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).minusNanos(1)
                        : date.atStartOfDay().toInstant(ZoneOffset.UTC);
            }
        }
    }
}
