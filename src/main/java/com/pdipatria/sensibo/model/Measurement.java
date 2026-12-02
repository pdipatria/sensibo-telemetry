package com.pdipatria.sensibo.model;

import java.time.Instant;

public record Measurement(
    String type,
    Instant time,
    double value
) {
    public Measurement(Instant time, double value) {
        this(null, time, value);
    }
}
