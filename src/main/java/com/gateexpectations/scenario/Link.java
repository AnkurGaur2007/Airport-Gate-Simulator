package com.gateexpectations.scenario;

/** Passengers connecting from one turn's inbound flight to another turn's outbound flight. */
public record Link(int fromTurn, int toTurn, int pax) {
    public Link {
        if (fromTurn == toTurn) {
            throw new IllegalArgumentException("a link cannot connect a turn to itself");
        }
        if (pax <= 0) {
            throw new IllegalArgumentException("link passengers must be > 0");
        }
    }
}
