package com.gateexpectations.score;

/** Weighted hassle components in passenger-minutes plus the total and person-days. */
public record HassleComponents(
        double walk,
        double transferWalk,
        double waitCost,
        double missedConnection,
        double bus,
        double gateChange,
        double total,
        double personDays) {
}
