package com.gateexpectations.strategy;

import java.util.Objects;

/** A planned gate id, or {@code Airport.REMOTE_ID} for the remote stand. */
public record Assignment(String gateId) {
    public Assignment {
        Objects.requireNonNull(gateId, "gateId");
        if (gateId.isBlank()) {
            throw new IllegalArgumentException("gateId must not be blank");
        }
    }
}
