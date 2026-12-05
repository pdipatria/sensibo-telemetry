package com.pdipatria.sensibo.model;

import java.time.Instant;

public record ComparisonChartDataPoint(
        String source,
        String type,
        Instant time,
        double value,
        double plottedValue
) {
}
