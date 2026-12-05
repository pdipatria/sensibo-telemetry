package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.model.Measurement;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SvgChartServiceTest {
    @Test
    void generatesSvgWithTemperatureAndHumiditySeries() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant timestamp = Instant.parse("2026-11-28T00:00:00Z");
        when(ingestion.fetchMeasurements(null, null, null)).thenReturn(List.of(
                new Measurement("TEMPERATURE", timestamp, 23.5),
                new Measurement("HUMIDITY", timestamp, 52.0)));

        String svg = new SvgChartService(ingestion).generateSvgChart(null, null, null,
                List.of("TEMPERATURE", "HUMIDITY"));

        assertTrue(svg.startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\""));
        assertTrue(svg.contains("text-anchor=\"middle\" fill=\"#d33\">Temperature</text>"));
        assertTrue(svg.contains("text-anchor=\"middle\" fill=\"#2673c9\">Humidity</text>"));
        assertTrue(svg.contains("#d33"));
        assertTrue(svg.contains("#2673c9"));
    }

    @Test
    void rendersThinSeriesAndDottedSegmentsAcrossMissingMeasurements() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant start = Instant.parse("2026-11-28T00:00:00Z");
        when(ingestion.fetchMeasurements(null, null, null)).thenReturn(List.of(
                new Measurement("TEMPERATURE", start, 20),
                new Measurement("TEMPERATURE", start.plusSeconds(300), 21),
                new Measurement("TEMPERATURE", start.plusSeconds(1200), 22)));

        String svg = new SvgChartService(ingestion).generateSvgChart(null, null, null, List.of("TEMPERATURE"));

        assertTrue(svg.contains("stroke-width=\"1\""));
        assertTrue(svg.contains("stroke-dasharray=\"3 3\""));
        assertEquals(1, occurrences(svg, "stroke-dasharray=\"3 3\""));
    }

    @Test
    void labelsTimeRangeAndFormatsAxisValuesToOneDecimal() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant from = Instant.parse("2026-11-27T00:00:00Z");
        Instant to = Instant.parse("2026-11-28T23:59:59Z");
        Instant sample = Instant.parse("2026-11-28T12:00:00Z");
        when(ingestion.fetchMeasurements(null, from, to)).thenReturn(List.of(
                new Measurement("TEMPERATURE", sample, 16.24),
                new Measurement("HUMIDITY", sample, 16.25)));

        String svg = new SvgChartService(ingestion).generateSvgChart(null, from, to,
                List.of("TEMPERATURE", "HUMIDITY"));

        assertTrue(svg.contains("text-anchor=\"start\">2026-11-28 12:00:00 UTC</text>"));
        assertTrue(svg.contains("text-anchor=\"end\">2026-11-28 12:00:00 UTC</text>"));
        assertTrue(svg.contains("fill=\"#d33\">16.2</text>"));
        assertTrue(svg.contains("fill=\"#2673c9\">16.3%</text>"));
    }

    @Test
    void drawsHourlyTicksAndLongerDailyTicks() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant first = Instant.parse("2026-11-27T00:30:00Z");
        Instant last = Instant.parse("2026-11-28T01:30:00Z");
        when(ingestion.fetchMeasurements(null, null, null)).thenReturn(List.of(
                new Measurement("TEMPERATURE", first, 20),
                new Measurement("TEMPERATURE", last, 22)));

        String svg = new SvgChartService(ingestion).generateSvgChart(null, null, null, List.of("TEMPERATURE"));

        assertTrue(svg.contains("class=\"x-tick-hour\""));
        assertEquals(24, occurrences(svg, "class=\"x-tick-hour\""));
        assertEquals(1, occurrences(svg, "class=\"x-tick-day\""));
        assertEquals(25, occurrences(svg, "class=\"x-tick-grid\""));
        assertTrue(svg.contains("text-anchor=\"start\">2026-11-27 00:30:00 UTC</text>"));
        assertTrue(svg.contains("text-anchor=\"end\">2026-11-28 01:30:00 UTC</text>"));
    }

    @Test
    void rangesOfTwoDaysOrMoreShowOnlyDailyTicksWithoutHourlyGridLines() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant first = Instant.parse("2026-11-27T12:00:00Z");
        Instant last = Instant.parse("2026-11-30T12:00:00Z");
        when(ingestion.fetchMeasurements(null, null, null)).thenReturn(List.of(
                new Measurement("TEMPERATURE", first, 20),
                new Measurement("TEMPERATURE", last, 22)));

        String svg = new SvgChartService(ingestion).generateSvgChart(null, null, null, List.of("TEMPERATURE"), 0);

        assertEquals(3, occurrences(svg, "class=\"x-tick-day\""));
        assertEquals(0, occurrences(svg, "class=\"x-tick-hour\""));
        assertEquals(0, occurrences(svg, "class=\"x-tick-grid\""));
    }

    @Test
    void smoothsWithinWindowAndRepeatsLastReadingAcrossLongTimeGaps() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant start = Instant.parse("2026-11-28T08:30:00Z");
        var readings = List.of(
                new Measurement("TEMPERATURE", start, 10.0),
                new Measurement("TEMPERATURE", start.plusSeconds(20 * 60), 12.2),
                new Measurement("TEMPERATURE", start.plusSeconds(21 * 60 + 30), 12.3),
                new Measurement("TEMPERATURE", start.plusSeconds(23 * 60), 12.5),
                new Measurement("TEMPERATURE", start.plusSeconds(160 * 60), 18.0));
        when(ingestion.fetchMeasurements(null, null, null)).thenReturn(readings);
        var service = new SvgChartService(ingestion);

        String smoothedSvg = service.generateSvgChart(null, null, null, List.of("TEMPERATURE"), 2);
        var smoothed = service.smooth(readings, 2);
        var unfiltered = service.smooth(readings, 0);

        assertEquals(12.34, smoothed.get(2).value(), 1e-9);
        assertEquals(12.3, unfiltered.get(2).value(), 1e-9);
        assertEquals(readings.size(), smoothed.size());
        assertTrue(smoothedSvg.contains("stroke=\"#d33\""));
    }

    @Test
    void minimumTemperatureAndHumidityRangesAreCenteredOnObservedMidpoint() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant timestamp = Instant.parse("2026-11-28T00:00:00Z");
        when(ingestion.fetchMeasurements(null, null, null)).thenReturn(List.of(
                new Measurement("TEMPERATURE", timestamp, 20.0),
                new Measurement("TEMPERATURE", timestamp.plusSeconds(60), 21.0),
                new Measurement("HUMIDITY", timestamp, 50.0),
                new Measurement("HUMIDITY", timestamp.plusSeconds(60), 53.0)));

        String svg = new SvgChartService(ingestion).generateSvgChart(null, null, null,
                List.of("TEMPERATURE", "HUMIDITY"), 0);

        assertTrue(svg.contains("fill=\"#d33\">19.5</text>"));
        assertTrue(svg.contains("fill=\"#d33\">21.5</text>"));
        assertTrue(svg.contains("fill=\"#2673c9\">49.0%</text>"));
        assertTrue(svg.contains("fill=\"#2673c9\">54.0%</text>"));
    }

    @Test
    void chartDataKeepsRawAndSmoothedValuesTogether() {
        var ingestion = mock(MeasurementIngestionService.class);
        Instant start = Instant.parse("2026-11-28T08:30:00Z");
        when(ingestion.fetchMeasurements(null, null, null)).thenReturn(List.of(
                new Measurement("TEMPERATURE", start, 10.0),
                new Measurement("TEMPERATURE", start.plusSeconds(60), 12.0),
                new Measurement("TEMPERATURE", start.plusSeconds(120), 14.0)));

        var data = new SvgChartService(ingestion).fetchChartData(null, null, null, List.of("TEMPERATURE"), 1);

        assertEquals(3, data.size());
        assertEquals(12.0, data.get(1).value(), 1e-9);
        assertEquals(12.0, data.get(1).plottedValue(), 1e-9);
        assertEquals(start.plusSeconds(60), data.get(1).time());
        assertEquals("TEMPERATURE", data.get(1).type());
    }

    private int occurrences(String value, String token) {
        return (value.length() - value.replace(token, "").length()) / token.length();
    }
}
