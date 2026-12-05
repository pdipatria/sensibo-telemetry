package com.pdipatria.sensibo.service;

import com.pdipatria.sensibo.model.ComparisonChartDataPoint;
import com.pdipatria.sensibo.model.PublicWeatherStationInfo;
import com.pdipatria.sensibo.model.WeatherComparisonResponse;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class WeatherComparisonService {
    private final SvgChartService charts;
    private final PublicWeatherStationService stations;

    public WeatherComparisonService(SvgChartService charts, PublicWeatherStationService stations) {
        this.charts = charts;
        this.stations = stations;
    }

    public WeatherComparisonResponse compare(String deviceId, Instant from, Instant to,
                                               List<String> types, int smoothFactor) {
        var station = stations.nearestStationForDevice(deviceId);
        var points = new ArrayList<ComparisonChartDataPoint>();
        charts.fetchChartData(deviceId, from, to, types, smoothFactor).forEach(point ->
                points.add(new ComparisonChartDataPoint("SENSIBO", point.type(), point.time(),
                        point.value(), point.plottedValue())));
        charts.fetchChartData(station.deviceId(), from, to, types, smoothFactor).forEach(point ->
                points.add(new ComparisonChartDataPoint(station.provider(), point.type(), point.time(),
                        point.value(), point.plottedValue())));
        points.sort(java.util.Comparator.comparing(ComparisonChartDataPoint::time)
                .thenComparing(ComparisonChartDataPoint::source)
                .thenComparing(ComparisonChartDataPoint::type));
        return new WeatherComparisonResponse(PublicWeatherStationInfo.from(station), List.copyOf(points));
    }
}
