package com.pdipatria.sensibo.service;                                                                                                                                                                  
                                                                                                                                                                                                        
import org.springframework.stereotype.Service;

import com.pdipatria.sensibo.model.Measurement;
import com.pdipatria.sensibo.model.ChartDataPoint;

import java.time.Instant;                                                                                                                                                                               
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;                                                                                                                                                                                  
                                                                                                                                                                                                        
@Service                                                                                                                                                                                                
public class SvgChartService {                                                                                                                                                                          
    private static final Duration EXPECTED_MEASUREMENT_INTERVAL = Duration.ofMinutes(5);
                                                                                                                                                                                                        
    private final MeasurementIngestionService measurementIngestionService;                                                                                                                              
                                                                                                                                                                                                        
    public SvgChartService(MeasurementIngestionService measurementIngestionService) {                                                                                                                   
        this.measurementIngestionService = measurementIngestionService;                                                                                                                                 
    }                                                                                                                                                                                                   
                                                                                                                                                                                                        
    public String generateSvgChart(String deviceId, Instant from, Instant to, List<String> types) {                                                                                                     
        return generateSvgChart(deviceId, from, to, types, 3);
    }

    public String generateSvgChart(String deviceId, Instant from, Instant to, List<String> types, int smoothFactor) {
        var chartData = fetchChartData(deviceId, from, to, types, smoothFactor);
        var plottedMeasurements = chartData.stream()
                .map(point -> new Measurement(point.type(), point.time(), point.plottedValue()))
                .toList();
        return generateSvg(plottedMeasurements);
    }

    public List<ChartDataPoint> fetchChartData(String deviceId, Instant from, Instant to,
                                              List<String> types, int smoothFactor) {
        if (smoothFactor < 0) throw new IllegalArgumentException("Smooth factor must be zero or greater");
        var selectedTypes = normalizeTypes(types);
        var measurements = measurementIngestionService.fetchMeasurements(deviceId, from, to);
        var filteredMeasurements = measurements.stream()
                .filter(measurement -> selectedTypes.contains(measurement.type()))
                .filter(measurement -> measurement.time() != null && Double.isFinite(measurement.value()))
                .toList();
        var result = new java.util.ArrayList<ChartDataPoint>();
        for (String type : selectedTypes) {
            var series = filteredMeasurements.stream()
                    .filter(measurement -> type.equals(measurement.type()))
                    .sorted(java.util.Comparator.comparing(Measurement::time))
                    .toList();
            var plotted = smooth(series, smoothFactor);
            for (int i = 0; i < series.size(); i++) {
                Measurement raw = series.get(i);
                result.add(new ChartDataPoint(type, raw.time(), raw.value(), plotted.get(i).value()));
            }
        }
        result.sort(java.util.Comparator.comparing(ChartDataPoint::time).thenComparing(ChartDataPoint::type));
        return List.copyOf(result);
    }

    public List<String> findDistinctDeviceIds() {
        return measurementIngestionService.findDistinctDeviceIds();
    }

    private List<String> normalizeTypes(List<String> types) {
        var selectedTypes = types == null || types.isEmpty()
                ? List.of("TEMPERATURE", "HUMIDITY")
                : types.stream().map(type -> type.trim().toUpperCase()).distinct().toList();
        if (selectedTypes.stream().anyMatch(type -> !type.equals("TEMPERATURE") && !type.equals("HUMIDITY"))) {
            throw new IllegalArgumentException("Supported measurement types are TEMPERATURE and HUMIDITY");
        }
        return selectedTypes;
    }                                                                                                                                                                                                   

    List<Measurement> smooth(List<Measurement> measurements, int smoothFactor) {
        if (smoothFactor == 0 || measurements.isEmpty()) return measurements;
        var ordered = measurements.stream().sorted(java.util.Comparator.comparing(Measurement::time)).toList();
        var result = new java.util.ArrayList<Measurement>(ordered.size());
        for (int centerIndex = 0; centerIndex < ordered.size(); centerIndex++) {
            Measurement center = ordered.get(centerIndex);
            double total = center.value();
            int count = 1;
            total += neighboringValues(ordered, centerIndex, -1, smoothFactor, center.value());
            total += neighboringValues(ordered, centerIndex, 1, smoothFactor, center.value());
            count += smoothFactor * 2;
            result.add(new Measurement(center.type(), center.time(), total / count));
        }
        return List.copyOf(result);
    }

    private double neighboringValues(List<Measurement> ordered, int centerIndex, int direction,
                                     int smoothFactor, double centerValue) {
        double sum = 0;
        double lastValid = centerValue;
        boolean gapReached = false;
        for (int distance = 1; distance <= smoothFactor; distance++) {
            int index = centerIndex + direction * distance;
            if (index < 0 || index >= ordered.size()) {
                // Missing readings beyond either end of the chart repeat the center reading.
                sum += centerValue;
                continue;
            }
            Measurement current = ordered.get(index);
            Measurement nearer = ordered.get(centerIndex + direction * (distance - 1));
            if (!gapReached && Duration.between(nearer.time(), current.time()).abs().compareTo(Duration.ofMinutes(3)) > 0) {
                gapReached = true;
            }
            if (!gapReached) lastValid = current.value();
            sum += gapReached ? lastValid : current.value();
        }
        return sum;
    }
                                                                                                                                                                                                        
    private String generateSvg(List<Measurement> measurements) {
        final int width = 800, height = 420, left = 90, right = 90, top = 45, bottom = 55;
        var points = measurements.stream().filter(m -> m.time() != null && Double.isFinite(m.value())).toList();
        if (points.isEmpty()) return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"800\" height=\"420\" viewBox=\"0 0 800 420\"><text x=\"400\" y=\"210\" text-anchor=\"middle\">No measurements</text></svg>";
        double minX = points.stream().mapToLong(m -> m.time().toEpochMilli()).min().orElse(0);
        double maxX = points.stream().mapToLong(m -> m.time().toEpochMilli()).max().orElse(1);
        if (minX == maxX) maxX = minX + 1;
        double x0 = left, x1 = width - right, y0 = height - bottom, y1 = top;
        var temperature = points.stream().filter(m -> "TEMPERATURE".equals(m.type())).toList();
        var humidity = points.stream().filter(m -> "HUMIDITY".equals(m.type())).toList();
        double[] temperatureRange = range(temperature, 2.0);
        double[] humidityRange = range(humidity, 5.0);
        StringBuilder svg = new StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"800\" height=\"420\" viewBox=\"0 0 800 420\"><rect width=\"100%\" height=\"100%\" fill=\"white\"/><g font-family=\"sans-serif\" font-size=\"12\" fill=\"#333\">\n");
        svg.append("<path d=\"M ").append(x0).append(' ').append(y1).append(" V ").append(y0).append(" H ").append(x1).append("\" fill=\"none\" stroke=\"#555\"/>\n");
        svg.append("<text x=\"400\" y=\"22\" text-anchor=\"middle\" font-size=\"16\">Temperature / Humidity</text>\n");
        appendTimeTicks(svg, minX, maxX, x0, x1, y1, y0);
        for (int i = 0; i <= 4; i++) {
            double y = y0 - (y0 - y1) * i / 4.0;
            svg.append("<path d=\"M ").append(x0).append(' ').append(y).append(" H ").append(x1).append("\" stroke=\"#ddd\"/>\n");
            if (temperatureRange != null) {
                double value = temperatureRange[0] + (temperatureRange[1] - temperatureRange[0]) * i / 4.0;
                svg.append("<text x=\"").append(x0 - 8).append("\" y=\"").append(y + 4).append("\" text-anchor=\"end\" fill=\"#d33\">").append(format(value)).append("</text>\n");
            }
            if (humidityRange != null) {
                double value = humidityRange[0] + (humidityRange[1] - humidityRange[0]) * i / 4.0;
                svg.append("<text x=\"").append(x1 + 8).append("\" y=\"").append(y + 4).append("\" text-anchor=\"start\" fill=\"#2673c9\">").append(format(value)).append("%</text>\n");
            }
        }
        Instant leftInstant = points.stream().map(Measurement::time).min(Instant::compareTo).orElseThrow();
        Instant rightInstant = points.stream().map(Measurement::time).max(Instant::compareTo).orElseThrow();
        svg.append("<text x=\"").append(x0).append("\" y=\"").append(height - 18).append("\" text-anchor=\"start\">")
                .append(formatInstant(leftInstant)).append("</text>\n");
        svg.append("<text x=\"").append(x1).append("\" y=\"").append(height - 18).append("\" text-anchor=\"end\">")
                .append(formatInstant(rightInstant)).append("</text>\n");
        if (temperatureRange != null) svg.append("<text transform=\"translate(18 210) rotate(-90)\" text-anchor=\"middle\" fill=\"#d33\">Temperature</text>\n");
        if (humidityRange != null) svg.append("<text transform=\"translate(782 210) rotate(90)\" text-anchor=\"middle\" fill=\"#2673c9\">Humidity</text>\n");
        appendSeries(svg, temperature, "#d33", minX, maxX, x0, x1, y0, y1, temperatureRange);
        appendSeries(svg, humidity, "#2673c9", minX, maxX, x0, x1, y0, y1, humidityRange);
        return svg.append("</g></svg>").toString();
    }                                                                                                                                                                                                   

    private double[] range(List<Measurement> measurements, double minimumRange) {
        if (measurements.isEmpty()) return null;
        double min = measurements.stream().mapToDouble(Measurement::value).min().orElseThrow();
        double max = measurements.stream().mapToDouble(Measurement::value).max().orElseThrow();
        if (max - min < minimumRange) {
            double midpoint = (min + max) / 2.0;
            min = midpoint - minimumRange / 2.0;
            max = midpoint + minimumRange / 2.0;
        } else {
            double padding = (max - min) * 0.05;
            min -= padding;
            max += padding;
        }
        return new double[]{min, max};
    }

    private void appendSeries(StringBuilder svg, List<Measurement> series, String color,
                              double minX, double maxX, double x0, double x1, double y0, double y1,
                              double[] range) {
        if (series.isEmpty() || range == null) return;
        for (int i = 1; i < series.size(); i++) {
            var previous = series.get(i - 1);
            var current = series.get(i);
            double xStart = x0 + (previous.time().toEpochMilli() - minX) / (maxX - minX) * (x1 - x0);
            double yStart = y0 - (previous.value() - range[0]) / (range[1] - range[0]) * (y0 - y1);
            double xEnd = x0 + (current.time().toEpochMilli() - minX) / (maxX - minX) * (x1 - x0);
            double yEnd = y0 - (current.value() - range[0]) / (range[1] - range[0]) * (y0 - y1);
            boolean gap = Duration.between(previous.time(), current.time()).compareTo(EXPECTED_MEASUREMENT_INTERVAL) > 0;
            svg.append("<line x1=\"").append(xStart).append("\" y1=\"").append(yStart)
                    .append("\" x2=\"").append(xEnd).append("\" y2=\"").append(yEnd)
                    .append("\" fill=\"none\" stroke=\"").append(color).append("\" stroke-width=\"1\"");
            if (gap) svg.append(" stroke-dasharray=\"3 3\"");
            svg.append("/>\n");
        }
    }

    private String format(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toPlainString();
    }

    private String formatInstant(Instant instant) {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(instant);
    }

    private void appendTimeTicks(StringBuilder svg, double minX, double maxX, double x0, double x1,
                                double chartTop, double axisY) {
        long hourMillis = Duration.ofHours(1).toMillis();
        long dayMillis = Duration.ofDays(1).toMillis();
        boolean includeHours = maxX - minX < Duration.ofDays(2).toMillis();
        long intervalMillis = includeHours ? hourMillis : dayMillis;
        long firstTick = (long) (Math.ceil(minX / intervalMillis) * intervalMillis);
        for (long tick = firstTick; tick <= maxX; tick += intervalMillis) {
            Instant tickInstant = Instant.ofEpochMilli(tick);
            boolean dayTick = tickInstant.atOffset(ZoneOffset.UTC).getHour() == 0;
            double x = x0 + (tick - minX) / (maxX - minX) * (x1 - x0);
            double tickLength = dayTick ? 10 : 5;
            if (includeHours) {
                svg.append("<line class=\"x-tick-grid\" x1=\"").append(x).append("\" y1=\"").append(chartTop)
                        .append("\" x2=\"").append(x).append("\" y2=\"").append(axisY)
                        .append("\" stroke=\"#ddd\" stroke-dasharray=\"1 3\"/>\n");
            }
            svg.append("<line class=\"").append(dayTick ? "x-tick-day" : "x-tick-hour")
                    .append("\" x1=\"").append(x).append("\" y1=\"").append(axisY)
                    .append("\" x2=\"").append(x).append("\" y2=\"").append(axisY + tickLength)
                    .append("\" stroke=\"#555\"/>\n");
        }
    }
}  
