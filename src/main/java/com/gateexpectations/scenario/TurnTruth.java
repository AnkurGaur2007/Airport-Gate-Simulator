package com.gateexpectations.scenario;

/** Hidden truth for one turn. Delays are whole minutes versus the scheduled times. */
public record TurnTruth(
        int turnId,
        int delayMinutes,
        int taxiInMinutes,
        int overrunMinutes,
        int holdMinutes,
        int weatherExtraMinutes) {

    /** True time the aircraft is ready for a gate (landing delay plus taxi-in). */
    public int readyForGate(Turn turn) {
        return turn.scheduledArr() + delayMinutes + taxiInMinutes;
    }

    /** True minimum time at the gate, including any handling overrun. */
    public int trueTurn(Turn turn) {
        return turn.type().minTurnMinutes() + overrunMinutes;
    }
}
