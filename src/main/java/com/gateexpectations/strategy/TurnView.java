package com.gateexpectations.strategy;

import com.gateexpectations.layout.Hall;
import com.gateexpectations.model.AircraftType;
import com.gateexpectations.model.SizeClass;
import java.util.Objects;

/** Publicly known planning facts for one unlocked turn. */
public record TurnView(
        int turnId,
        AircraftType type,
        SizeClass sizeClass,
        boolean international,
        int scheduledArr,
        int scheduledDep,
        int plannedReady,
        int arrivingPax,
        int departingPax,
        Hall homeHall,
        boolean waiting) {

    public TurnView {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(sizeClass, "sizeClass");
        Objects.requireNonNull(homeHall, "homeHall");
    }

    public int minTurnMinutes() {
        return type.minTurnMinutes();
    }

    public int clearanceMinutes() {
        return type.clearanceMinutes();
    }
}
