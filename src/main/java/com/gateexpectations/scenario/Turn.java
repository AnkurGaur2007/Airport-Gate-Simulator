package com.gateexpectations.scenario;

import com.gateexpectations.layout.Hall;
import com.gateexpectations.model.AircraftType;
import com.gateexpectations.model.Airline;
import com.gateexpectations.model.SizeClass;
import java.util.Objects;

/** One aircraft visit: inbound flight, time at the gate, outbound flight. */
public record Turn(
        int id,
        Airline airline,
        AircraftType type,
        SizeClass sizeClass,
        boolean international,
        String inboundNo,
        String outboundNo,
        String origin,
        String destination,
        int scheduledArr,
        int scheduledDep,
        int arrivingPax,
        int departingPax,
        Hall homeHall) {

    public Turn {
        Objects.requireNonNull(airline, "airline");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(sizeClass, "sizeClass");
        Objects.requireNonNull(inboundNo, "inboundNo");
        Objects.requireNonNull(outboundNo, "outboundNo");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(homeHall, "homeHall");
        if (scheduledDep < scheduledArr) {
            throw new IllegalArgumentException("scheduledDep before scheduledArr on turn " + id);
        }
        if (arrivingPax < 0 || departingPax < 0) {
            throw new IllegalArgumentException("negative passenger count on turn " + id);
        }
    }

    public int groundMinutes() {
        return scheduledDep - scheduledArr;
    }
}
