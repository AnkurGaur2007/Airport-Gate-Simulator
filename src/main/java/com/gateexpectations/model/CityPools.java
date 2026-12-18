package com.gateexpectations.model;

import java.util.List;

/** Real 3-letter IATA codes used as origins and destinations (12 domestic, 12 international). */
public final class CityPools {
    public static final List<String> DOMESTIC = List.of(
            "ADL", "BNE", "CBR", "CNS", "DRW", "HBA",
            "MEL", "NTL", "OOL", "PER", "SYD", "TSV");

    public static final List<String> INTERNATIONAL = List.of(
            "AKL", "BKK", "DEL", "DXB", "HKG", "ICN",
            "LAX", "LHR", "NRT", "PVG", "SFO", "SIN");

    private CityPools() {
    }
}
