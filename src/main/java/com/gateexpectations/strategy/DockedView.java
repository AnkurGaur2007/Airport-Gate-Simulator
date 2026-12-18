package com.gateexpectations.strategy;

import com.gateexpectations.model.AircraftType;
import java.util.Objects;

/** A locked (docked) aircraft with its public estimated pushback. */
public record DockedView(
        int turnId,
        String gate,
        boolean remote,
        int dockAt,
        int estimatedPushback,
        AircraftType type) {

    public DockedView {
        Objects.requireNonNull(gate, "gate");
        Objects.requireNonNull(type, "type");
    }

    public int clearanceMinutes() {
        return type.clearanceMinutes();
    }
}
