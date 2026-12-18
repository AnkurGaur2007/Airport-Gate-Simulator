package com.gateexpectations.scenario;

import java.util.Objects;

/** Preset weather settings. Extra delay and pushback holds stay in hidden truth. */
public record WeatherSpec(WeatherKind kind, int start, int end, int addMin, int addMax, double prob) {
    public WeatherSpec {
        Objects.requireNonNull(kind, "kind");
        if (end <= start) {
            throw new IllegalArgumentException("weather spec end must be after start");
        }
        if (addMin < 0 || addMax < addMin) {
            throw new IllegalArgumentException("invalid weather delay range");
        }
        if (prob < 0.0 || prob > 1.0) {
            throw new IllegalArgumentException("weather probability must be in [0,1]");
        }
    }
}
