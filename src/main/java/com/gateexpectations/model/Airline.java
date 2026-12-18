package com.gateexpectations.model;

import java.util.List;

/** Fictional airlines with their fleets and international share. */
public enum Airline {
    KIWI_AIR("KA", "Kiwi Air",
            List.of(AircraftType.A320, AircraftType.B737_800, AircraftType.A321), 0.0),
    SKYHOP("SH", "SkyHop",
            List.of(AircraftType.E175, AircraftType.A320), 0.0),
    NIMBUS("NB", "Nimbus",
            List.of(AircraftType.A320, AircraftType.A321, AircraftType.B787_9), 0.35),
    ORBIT_GLOBAL("OG", "Orbit Global",
            List.of(AircraftType.B787_9, AircraftType.A350_900, AircraftType.B777_300ER), 1.0);

    private final String code;
    private final String displayName;
    private final List<AircraftType> fleet;
    private final double internationalShare;

    Airline(String code, String displayName, List<AircraftType> fleet, double internationalShare) {
        this.code = code;
        this.displayName = displayName;
        this.fleet = fleet;
        this.internationalShare = internationalShare;
    }

    public String code() {
        return code;
    }

    public String displayName() {
        return displayName;
    }

    public List<AircraftType> fleet() {
        return fleet;
    }

    public double internationalShare() {
        return internationalShare;
    }
}
