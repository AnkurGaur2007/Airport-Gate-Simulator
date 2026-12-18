package com.gateexpectations.sim;

import com.gateexpectations.score.HassleComponents;

/** Reported run metrics. */
public record Metrics(
        double walkKm,
        double walkPassengerMinutes,
        double delayPassengerMinutes,
        int waitingPlanesMax,
        int missedPassengers,
        int bussedPassengers,
        int gateChanges,
        int affectedPassengers,
        HassleComponents hassle) {
}
