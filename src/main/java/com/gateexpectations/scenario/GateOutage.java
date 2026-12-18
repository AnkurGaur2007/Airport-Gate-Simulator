package com.gateexpectations.scenario;

import java.util.Objects;

/** A gate closure on [start, end), announced at {@code announcedAt}. */
public record GateOutage(String gateId, int start, int end, int announcedAt) {
    public GateOutage {
        Objects.requireNonNull(gateId, "gateId");
        if (end <= start) {
            throw new IllegalArgumentException("gate outage end must be after start");
        }
    }
}
