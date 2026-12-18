package com.gateexpectations.scenario;

import com.gateexpectations.model.AircraftType;
import com.gateexpectations.model.SizeClass;
import java.util.Objects;

/**
 * An announced equipment swap. The matching Turn reflects the new type and rescaled loads;
 * oldScheduledDep, oldArrivingPax and oldDepartingPax preserve what planners knew before the announcement.
 */
public record AircraftSwap(
        int turnId,
        AircraftType oldType,
        SizeClass oldSizeClass,
        AircraftType newType,
        SizeClass newSizeClass,
        int announcedAt,
        int oldScheduledDep,
        int oldArrivingPax,
        int oldDepartingPax) {

    public AircraftSwap {
        Objects.requireNonNull(oldType, "oldType");
        Objects.requireNonNull(oldSizeClass, "oldSizeClass");
        Objects.requireNonNull(newType, "newType");
        Objects.requireNonNull(newSizeClass, "newSizeClass");
    }
}
