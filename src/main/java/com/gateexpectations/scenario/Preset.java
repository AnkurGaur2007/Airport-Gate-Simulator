package com.gateexpectations.scenario;

import java.util.Objects;

/** Scenario preset parameters. Weather may be null (no weather window). */
public record Preset(
        String id,
        String displayName,
        int defaultSeed,
        int turns,
        double lateShare,
        double heavyShare,
        boolean highLoadFactors,
        int slackMin,
        int slackMax,
        WeatherSpec weather,
        int outageCount,
        int swapCount,
        int cancelCount,
        boolean wideHallBOutage) {

    public Preset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        if (turns <= 0 || lateShare < 0 || heavyShare < 0 || slackMin < 1 || slackMax < slackMin) {
            throw new IllegalArgumentException("invalid preset: " + id);
        }
        if (outageCount < 0 || swapCount < 0 || cancelCount < 0) {
            throw new IllegalArgumentException("invalid event count in preset: " + id);
        }
    }
}
