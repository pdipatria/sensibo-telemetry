package com.pdipatria.sensibo.model;

import java.util.List;

public record WeatherComparisonResponse(
        PublicWeatherStationInfo station,
        List<ComparisonChartDataPoint> points
) {
}
