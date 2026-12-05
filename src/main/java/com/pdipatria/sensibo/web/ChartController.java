package com.pdipatria.sensibo.web;

import com.pdipatria.sensibo.service.SvgChartService;
import com.pdipatria.sensibo.model.ChartDataPoint;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/chart")
public class ChartController {
    private final SvgChartService charts;

    public ChartController(SvgChartService charts) {
        this.charts = charts;
    }

    @GetMapping(produces = "image/svg+xml")
    public ResponseEntity<String> chart(
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String types,
            @RequestParam(required = false) Integer sf) {
        ChartQuery query = resolveQuery(from, to, types, sf);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("image/svg+xml"))
                .body(charts.generateSvgChart(deviceId, query.from(), query.to(), query.types(), query.smoothFactor()));
    }

    @GetMapping(path = "/data", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ChartDataPoint> chartData(
            @RequestParam(required = false) String deviceId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String types,
            @RequestParam(required = false) Integer sf) {
        ChartQuery query = resolveQuery(from, to, types, sf);
        return charts.fetchChartData(deviceId, query.from(), query.to(), query.types(), query.smoothFactor());
    }

    @GetMapping(path = "/devices", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<String> devices() {
        return charts.findDistinctDeviceIds();
    }

    private ChartQuery resolveQuery(String from, String to, String types, Integer sf) {
        if (sf != null && sf < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sf must be zero or greater");
        Instant requestedTo = parseInstant(to, true);
        Instant upperBound = requestedTo == null ? Instant.now() : requestedTo;
        Instant lowerBound = parseInstant(from, false);
        if (lowerBound == null) lowerBound = upperBound.minus(java.time.Duration.ofDays(7));
        List<String> selectedTypes = types == null || types.isBlank()
                ? List.of("TEMPERATURE", "HUMIDITY")
                : Arrays.stream(types.split(",")).map(String::trim).toList();
        return new ChartQuery(lowerBound, upperBound, selectedTypes, sf == null ? 3 : sf);
    }

    private Instant parseInstant(String value, boolean endOfDate) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value);
        } catch (java.time.format.DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (java.time.format.DateTimeParseException ignoredOffset) {
                LocalDate date = LocalDate.parse(value);
                return endOfDate
                        ? date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).minusNanos(1)
                        : date.atStartOfDay().toInstant(ZoneOffset.UTC);
            }
        }
    }

    private record ChartQuery(Instant from, Instant to, List<String> types, int smoothFactor) {}
}
