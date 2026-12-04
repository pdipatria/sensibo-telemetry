package com.pdipatria.sensibo.model;

import java.time.Instant;

/** A raw measurement and the corresponding value displayed by the chart. */
public record ChartDataPoint(String type, Instant time, double value, double plottedValue) {}
