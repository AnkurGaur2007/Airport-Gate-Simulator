package com.gateexpectations.scenario;

import java.util.List;
import java.util.Objects;

/** Public knowledge: turns, connections, schedules and every announcement with its known minute. */
public record Scenario(
        String presetId,
        String presetName,
        int seed,
        List<Turn> turns,
        List<Link> links,
        List<EtaUpdate> etaUpdates,
        List<WeatherWindow> weatherWindows,
        List<GateOutage> gateOutages,
        List<AircraftSwap> aircraftSwaps,
        List<Cancellation> cancellations) {

    public Scenario {
        Objects.requireNonNull(presetId, "presetId");
        Objects.requireNonNull(presetName, "presetName");
        turns = List.copyOf(Objects.requireNonNull(turns, "turns"));
        links = List.copyOf(Objects.requireNonNull(links, "links"));
        etaUpdates = List.copyOf(Objects.requireNonNull(etaUpdates, "etaUpdates"));
        weatherWindows = List.copyOf(Objects.requireNonNull(weatherWindows, "weatherWindows"));
        gateOutages = List.copyOf(Objects.requireNonNull(gateOutages, "gateOutages"));
        aircraftSwaps = List.copyOf(Objects.requireNonNull(aircraftSwaps, "aircraftSwaps"));
        cancellations = List.copyOf(Objects.requireNonNull(cancellations, "cancellations"));
    }

    /** True when the minute is inside a public weather window [start, end). */
    public boolean inWeatherWindow(int minute) {
        for (WeatherWindow window : weatherWindows) {
            if (minute >= window.start() && minute < window.end()) {
                return true;
            }
        }
        return false;
    }
}
