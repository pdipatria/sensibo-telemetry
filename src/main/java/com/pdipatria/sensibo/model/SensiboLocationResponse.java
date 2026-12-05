package com.pdipatria.sensibo.model;

import java.util.List;

public record SensiboLocationResponse(String status, Result result) {
    public record Result(Location location) {}
    public record Location(List<Double> latLon) {}
}
