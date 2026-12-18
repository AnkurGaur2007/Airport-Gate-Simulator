package com.gateexpectations.model;

/** Simplified aircraft catalog; values are typical assumptions, not official data. */
public enum AircraftType {
    E175("E175", 76, SizeClass.REGIONAL, 35, 8),
    A320("A320", 180, SizeClass.NARROW, 45, 10),
    B737_800("B737-800", 175, SizeClass.NARROW, 45, 10),
    A321("A321", 205, SizeClass.NARROW, 55, 10),
    B787_9("B787-9", 290, SizeClass.WIDE, 95, 15),
    A350_900("A350-900", 325, SizeClass.WIDE, 100, 15),
    B777_300ER("B777-300ER", 380, SizeClass.WIDE, 110, 15);

    private final String code;
    private final int seats;
    private final SizeClass sizeClass;
    private final int minTurnMinutes;
    private final int clearanceMinutes;

    AircraftType(String code, int seats, SizeClass sizeClass, int minTurnMinutes, int clearanceMinutes) {
        this.code = code;
        this.seats = seats;
        this.sizeClass = sizeClass;
        this.minTurnMinutes = minTurnMinutes;
        this.clearanceMinutes = clearanceMinutes;
    }

    public String code() {
        return code;
    }

    public int seats() {
        return seats;
    }

    public SizeClass sizeClass() {
        return sizeClass;
    }

    public int minTurnMinutes() {
        return minTurnMinutes;
    }

    public int clearanceMinutes() {
        return clearanceMinutes;
    }

    public static AircraftType fromCode(String code) {
        for (AircraftType type : values()) {
            if (type.code.equals(code)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown aircraft type: " + code);
    }

    @Override
    public String toString() {
        return code;
    }
}
