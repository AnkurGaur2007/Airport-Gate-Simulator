package com.gateexpectations.score;

/** Scoring v1 weights and policy constants (passenger-minutes unless noted). */
public record ScoringConfig(
        String version,
        double walkWeight,
        double delayWeight,
        double missedConnectionPenalty,
        double busPenalty,
        double gateChangePenalty,
        int maxHoldMinutes,
        int replanHorizonMinutes,
        int greedyRemoteThresholdMinutes,
        int gateChangeAnnouncedMinutes,
        int deplaneMinutes,
        int minConnectionBufferMinutes,
        int borderHallMeters) {

    private static final ScoringConfig V1 = new ScoringConfig(
            "v1", 1.0, 2.0, 240.0, 12.0, 10.0,
            25, 180, 20, 45, 10, 15, 300);

    public static ScoringConfig v1() {
        return V1;
    }
}
