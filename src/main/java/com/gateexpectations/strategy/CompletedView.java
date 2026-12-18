package com.gateexpectations.strategy;

import com.gateexpectations.model.AircraftType;
import java.util.Objects;

/** A completed turn: its gate, actual dock and pushback, and gate clearance end are public now. */
public record CompletedView(
        int turnId,
        String gate,
        boolean remote,
        int dockAt,
        int pushAt,
        int clearUntil,
        AircraftType type) {

    public CompletedView {
        Objects.requireNonNull(gate, "gate");
        Objects.requireNonNull(type, "type");
    }
}
