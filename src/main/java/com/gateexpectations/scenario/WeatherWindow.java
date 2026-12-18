package com.gateexpectations.scenario;

import java.util.Objects;

/** Public weather warning: weather affects pushbacks inside [start, end). */
public record WeatherWindow(WeatherKind kind, int start, int end, int announcedAt) {
    public WeatherWindow {
        Objects.requireNonNull(kind, "kind");
        if (end <= start) {
            throw new IllegalArgumentException("weather window end must be after start");
        }
    }
}
