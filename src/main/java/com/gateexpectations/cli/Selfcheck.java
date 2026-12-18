package com.gateexpectations.cli;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import com.gateexpectations.layout.Hall;
import com.gateexpectations.layout.Pier;
import com.gateexpectations.model.AircraftType;
import com.gateexpectations.model.Airline;
import com.gateexpectations.model.CityPools;
import com.gateexpectations.model.SizeClass;
import com.gateexpectations.scenario.AircraftSwap;
import com.gateexpectations.scenario.Cancellation;
import com.gateexpectations.scenario.CanonicalDump;
import com.gateexpectations.scenario.EtaUpdate;
import com.gateexpectations.scenario.GateOutage;
import com.gateexpectations.scenario.GeneratedScenario;
import com.gateexpectations.scenario.Link;
import com.gateexpectations.scenario.Preset;
import com.gateexpectations.scenario.Presets;
import com.gateexpectations.scenario.Scenario;
import com.gateexpectations.scenario.ScenarioGenerator;
import com.gateexpectations.scenario.ScenarioStats;
import com.gateexpectations.scenario.ScenarioTruth;
import com.gateexpectations.scenario.Turn;
import com.gateexpectations.scenario.TurnTruth;
import com.gateexpectations.scenario.WeatherWindow;
import com.gateexpectations.score.HassleComponents;
import com.gateexpectations.score.ScoreAuditor;
import com.gateexpectations.score.ScoringConfig;
import com.gateexpectations.sim.RunDigest;
import com.gateexpectations.sim.RunResult;
import com.gateexpectations.sim.RunValidator;
import com.gateexpectations.sim.Simulator;
import com.gateexpectations.strategy.CostModel;
import com.gateexpectations.strategy.DpStrategy;
import com.gateexpectations.strategy.GreedyStrategy;
import com.gateexpectations.strategy.LinkView;
import com.gateexpectations.strategy.StaticStrategy;
import com.gateexpectations.strategy.Strategy;
import com.gateexpectations.strategy.StrategyView;
import com.gateexpectations.strategy.TurnView;
import com.gateexpectations.strategy.WindowSolver;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Product self-check (no test framework). Prints PASS/FAIL lines, instance counts and the summary. */
final class Selfcheck {
    private static final Airport AIRPORT = Airport.standard();

    private Selfcheck() {
    }

    static int run(boolean quick) {
        List<CheckOutcome> outcomes = new ArrayList<>();
        outcomes.add(runCheck("layout", Selfcheck::checkLayout));
        outcomes.add(runCheck("catalog", Selfcheck::checkCatalog));
        outcomes.add(runCheck("generator-determinism", () -> checkDeterminism(quick)));
        outcomes.add(runCheck("invariants", () -> checkInvariants(quick)));
        outcomes.add(runCheck("realism", Selfcheck::checkRealism));
        outcomes.add(runCheck("performance", () -> checkPerformance(quick)));
        outcomes.add(runCheck("hand-cases", Selfcheck::checkHandCases));
        outcomes.add(runCheck("audit", () -> checkAudit(quick)));
        outcomes.add(runCheck("run-determinism", Selfcheck::checkRunDeterminism));
        outcomes.add(runCheck("no-peeking", Selfcheck::checkNoPeeking));
        outcomes.add(runCheck("dp-vs-brute-force", () -> checkDpVsBruteForce(quick)));
        outcomes.add(runCheck("dp-bookkeeping", Selfcheck::checkDpBookkeeping));
        outcomes.add(runCheck("information-policy", Selfcheck::checkInformationPolicy));
        outcomes.add(runCheck("run-performance", Selfcheck::checkRunPerformance));
        outcomes.add(runCheck("comparison-report", () -> checkComparisonReport(quick)));

        int passed = 0;
        int failed = 0;
        for (CheckOutcome outcome : outcomes) {
            if (outcome.passed()) {
                passed++;
                System.out.println("PASS " + outcome.name());
            } else {
                failed++;
                System.out.println("FAIL " + outcome.name() + ": " + outcome.reason());
            }
            System.out.println("  instances: " + outcome.instances());
        }
        System.out.println("selfcheck: " + passed + " passed, " + failed + " failed");
        return failed;
    }

    private static CheckOutcome runCheck(String name, CheckBody body) {
        try {
            CheckOutcome raw = body.run();
            return new CheckOutcome(name, raw.passed(), raw.reason(), raw.instances());
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new CheckOutcome(name, false, message.replace('\n', ' ').replace('\r', ' '), 0);
        }
    }

    // 1. layout
    private static CheckOutcome checkLayout() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        Airport airport = AIRPORT;
        if (airport.gates().size() != 18) {
            errors.add("expected 18 gates, got " + airport.gates().size());
            return result(instances, errors);
        }

        int[] anPos = {60, 105, 150, 195};
        for (int i = 0; i < 4; i++) {
            checkGateSpec(errors, airport, "A" + (i + 1), Pier.AN, anPos[i], SizeClass.NARROW, false);
        }
        for (int i = 0; i < 4; i++) {
            checkGateSpec(errors, airport, "A" + (i + 5), Pier.AS, anPos[i],
                    i < 2 ? SizeClass.NARROW : SizeClass.REGIONAL, false);
        }
        int[] bePos = {50, 105, 160, 215, 270, 325};
        for (int i = 0; i < 6; i++) {
            checkGateSpec(errors, airport, "B" + (i + 1), Pier.BE, bePos[i],
                    i < 2 ? SizeClass.WIDE : SizeClass.NARROW, true);
        }
        int[] csPos = {40, 100, 160, 220};
        for (int i = 0; i < 4; i++) {
            checkGateSpec(errors, airport, "C" + (i + 1), Pier.CS, csPos[i],
                    i < 2 ? SizeClass.WIDE : SizeClass.NARROW, true);
        }

        Gate a1 = airport.gate("A1");
        Gate a2 = airport.gate("A2");
        Gate a5 = airport.gate("A5");
        Gate b1 = airport.gate("B1");
        Gate b2 = airport.gate("B2");
        Gate c1 = airport.gate("C1");
        expectEquals(errors, "A1->A2", 45, airport.gateToGate(a1, a2));
        expectEquals(errors, "A1->A5", 240, airport.gateToGate(a1, a5));
        expectEquals(errors, "A1->B1", 910, airport.gateToGate(a1, b1));
        expectEquals(errors, "B1->C1", 1110, airport.gateToGate(b1, c1));
        expectEquals(errors, "gateToHome(C1,HALL_A)", 860, airport.gateToHome(c1, Hall.HALL_A));
        expectEquals(errors, "gateToHome(B2,HALL_A)", 755, airport.gateToHome(b2, Hall.HALL_A));
        expectEquals(errors, "gateToHome(A1,HALL_A)", 210, airport.gateToHome(a1, Hall.HALL_A));
        expectEquals(errors, "gateToHall(A1)", 210, airport.gateToHall(a1));
        expectEquals(errors, "gateToHome(B1,HALL_B)", 250, airport.gateToHome(b1, Hall.HALL_B));
        expect(errors, Math.abs(Airport.walkMinutes(75.0) - 1.0) < 1e-9, "walkMinutes(75) must be 1.0");
        expect(errors, Airport.REMOTE_WALK_METERS == 150 && Airport.REMOTE_BUS_MINUTES == 12,
                "remote stand must be 150 m walk and 12 bus minutes");
        expect(errors, Math.abs(airport.remoteTotalMinutes() - 14.0) < 1e-9, "remote total must be 14 minutes");

        for (Gate g1 : airport.gates()) {
            double x = airport.x(g1);
            double y = airport.y(g1);
            expect(errors, x >= 0.0 && x <= 1000.0 && y >= 0.0 && y <= 600.0,
                    "drawing coordinates out of bounds for " + g1.id());
            for (Gate g2 : airport.gates()) {
                expectEquals(errors, "symmetry " + g1.id() + "<->" + g2.id(),
                        airport.gateToGate(g1, g2), airport.gateToGate(g2, g1));
            }
        }
        for (Gate g1 : airport.gates()) {
            for (Gate g2 : airport.gates()) {
                if (g2.hall() != g1.hall()) {
                    continue;
                }
                for (Gate g3 : airport.gates()) {
                    if (g3.hall() != g1.hall()) {
                        continue;
                    }
                    expect(errors, airport.gateToGate(g1, g3)
                                    <= airport.gateToGate(g1, g2) + airport.gateToGate(g2, g3),
                            "triangle inequality fails within " + g1.hall() + " for "
                                    + g1.id() + "," + g2.id() + "," + g3.id());
                }
            }
        }

        for (Gate gate : airport.gates()) {
            for (SizeClass size : SizeClass.values()) {
                for (boolean international : new boolean[]{false, true}) {
                    boolean sizeOk = switch (gate.sizeClass()) {
                        case WIDE -> true;
                        case NARROW -> size != SizeClass.WIDE;
                        case REGIONAL -> size == SizeClass.REGIONAL;
                    };
                    boolean expected = sizeOk && (!international || gate.internationalCapable());
                    if (airport.canUse(gate, size, international) != expected) {
                        errors.add("compatibility mismatch for gate " + gate.id() + ", " + size
                                + ", international=" + international);
                    }
                }
            }
        }
        expectEquals(errors, "compatible gates for wide international", 4,
                airport.compatibleGates(SizeClass.WIDE, true).size());
        expectEquals(errors, "compatible gates for regional domestic", 18,
                airport.compatibleGates(SizeClass.REGIONAL, false).size());
        expectEquals(errors, "compatible gates for regional international", 10,
                airport.compatibleGates(SizeClass.REGIONAL, true).size());

        List<Gate> customGates = List.of(
                new Gate("X1", Pier.AN, 10, SizeClass.NARROW, false),
                new Gate("X2", Pier.AS, 30, SizeClass.NARROW, false));
        Airport custom = Airport.of(customGates,
                Map.of(Pier.AN, 100, Pier.AS, 120),
                Map.of("AN-AS", 50),
                Map.of());
        Gate x1 = custom.gate("X1");
        Gate x2 = custom.gate("X2");
        expectEquals(errors, "custom gateToHall(X1)", 110, custom.gateToHall(x1));
        expectEquals(errors, "custom gateToHall(X2)", 150, custom.gateToHall(x2));
        expectEquals(errors, "custom gateToGate(X1,X2)", 90, custom.gateToGate(x1, x2));
        expectEquals(errors, "custom gateToGate(X1,X1)", 0, custom.gateToGate(x1, x1));
        expectEquals(errors, "custom gateToHome(X1,HALL_A)", 110, custom.gateToHome(x1, Hall.HALL_A));
        expect(errors, !custom.canUse(x1, SizeClass.WIDE, false), "custom narrow gate must reject WIDE");
        expect(errors, !custom.canUse(x1, SizeClass.NARROW, true), "custom domestic gate must reject international");
        expect(errors, custom.canUse(x1, SizeClass.REGIONAL, false), "custom narrow gate must accept REGIONAL");

        return result(instances, errors);
    }

    private static void checkGateSpec(List<String> errors, Airport airport, String id, Pier pier,
                                      int pos, SizeClass size, boolean international) {
        Gate gate = airport.gate(id);
        if (gate.pier() != pier || gate.pos() != pos || gate.sizeClass() != size
                || gate.internationalCapable() != international) {
            errors.add("gate " + id + " spec mismatch");
        }
    }

    // 2. catalog
    private static CheckOutcome checkCatalog() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        Map<String, int[]> expectedTypes = new LinkedHashMap<>();
        expectedTypes.put("E175", new int[]{76, 35, 8, 0});
        expectedTypes.put("A320", new int[]{180, 45, 10, 1});
        expectedTypes.put("B737-800", new int[]{175, 45, 10, 1});
        expectedTypes.put("A321", new int[]{205, 55, 10, 1});
        expectedTypes.put("B787-9", new int[]{290, 95, 15, 2});
        expectedTypes.put("A350-900", new int[]{325, 100, 15, 2});
        expectedTypes.put("B777-300ER", new int[]{380, 110, 15, 2});
        Map<String, AircraftType> actualTypes = new LinkedHashMap<>();
        for (AircraftType type : AircraftType.values()) {
            actualTypes.put(type.code(), type);
        }
        expect(errors, actualTypes.size() == 7, "expected 7 aircraft types, got " + actualTypes.size());
        expect(errors, actualTypes.keySet().equals(expectedTypes.keySet()), "aircraft type set differs from catalog");
        for (Map.Entry<String, int[]> entry : expectedTypes.entrySet()) {
            AircraftType type = actualTypes.get(entry.getKey());
            if (type == null) {
                errors.add("missing aircraft type " + entry.getKey());
                continue;
            }
            int[] want = entry.getValue();
            if (type.seats() != want[0] || type.minTurnMinutes() != want[1]
                    || type.clearanceMinutes() != want[2]
                    || type.sizeClass() != SizeClass.values()[want[3]]) {
                errors.add("aircraft type " + entry.getKey() + " does not match pinned values");
            }
        }

        Map<String, AirlineSpec> expectedAirlines = new LinkedHashMap<>();
        expectedAirlines.put("KA", new AirlineSpec("Kiwi Air", 0.0, List.of("A320", "B737-800", "A321")));
        expectedAirlines.put("SH", new AirlineSpec("SkyHop", 0.0, List.of("E175", "A320")));
        expectedAirlines.put("NB", new AirlineSpec("Nimbus", 0.35, List.of("A320", "A321", "B787-9")));
        expectedAirlines.put("OG", new AirlineSpec("Orbit Global", 1.0,
                List.of("B787-9", "A350-900", "B777-300ER")));
        Map<String, Airline> actualAirlines = new LinkedHashMap<>();
        for (Airline airline : Airline.values()) {
            actualAirlines.put(airline.code(), airline);
        }
        expect(errors, actualAirlines.size() == 4, "expected 4 airlines, got " + actualAirlines.size());
        for (Map.Entry<String, AirlineSpec> entry : expectedAirlines.entrySet()) {
            Airline airline = actualAirlines.get(entry.getKey());
            if (airline == null) {
                errors.add("missing airline " + entry.getKey());
                continue;
            }
            AirlineSpec spec = entry.getValue();
            if (!airline.displayName().equals(spec.displayName())
                    || Math.abs(airline.internationalShare() - spec.internationalShare()) > 1e-9) {
                errors.add("airline " + entry.getKey() + " header values mismatch");
            }
            List<String> fleetCodes = new ArrayList<>();
            for (AircraftType type : airline.fleet()) {
                fleetCodes.add(type.code());
                if (!actualTypes.containsKey(type.code())) {
                    errors.add("airline " + entry.getKey() + " uses unknown type " + type.code());
                }
            }
            if (!fleetCodes.equals(spec.fleet())) {
                errors.add("airline " + entry.getKey() + " fleet mismatch");
            }
        }

        checkCityPool(errors, "domestic", CityPools.DOMESTIC);
        checkCityPool(errors, "international", CityPools.INTERNATIONAL);
        Set<String> allCodes = new HashSet<>(CityPools.DOMESTIC);
        allCodes.retainAll(new HashSet<>(CityPools.INTERNATIONAL));
        expect(errors, allCodes.isEmpty(), "domestic and international city pools overlap");
        return result(instances, errors);
    }

    private static void checkCityPool(List<String> errors, String name, List<String> pool) {
        expect(errors, pool.size() == 12, name + " city pool must have 12 codes");
        Set<String> unique = new HashSet<>();
        for (String code : pool) {
            expect(errors, code.matches("[A-Z]{3}"), name + " code is not 3 uppercase letters: " + code);
            expect(errors, unique.add(code), name + " city pool has duplicate " + code);
        }
    }

    // 3. generator determinism
    private static CheckOutcome checkDeterminism(boolean quick) {
        int seedCount = quick ? 10 : 50;
        int instances = 0;
        List<String> errors = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            String previousHash = null;
            for (int seed = 0; seed < seedCount; seed++) {
                GeneratedScenario first = ScenarioGenerator.generate(preset.id(), seed);
                GeneratedScenario second = ScenarioGenerator.generate(preset.id(), seed);
                instances += 2;
                String firstHash = CanonicalDump.sha256(first);
                String secondHash = CanonicalDump.sha256(second);
                if (!firstHash.equals(secondHash)) {
                    errors.add(preset.id() + " seed " + seed + " differs between two runs");
                    return result(instances, errors);
                }
                if (previousHash != null && firstHash.equals(previousHash)) {
                    errors.add(preset.id() + " seed " + seed + " has the same hash as the previous seed");
                    return result(instances, errors);
                }
                previousHash = firstHash;
            }
        }
        return result(instances, errors);
    }

    // 4. scenario invariants
    private static CheckOutcome checkInvariants(boolean quick) {
        int seedCount = quick ? 6 : 30;
        int instances = 0;
        List<String> errors = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            for (int seed = 0; seed < seedCount; seed++) {
                instances++;
                GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), seed);
                String violation = invariantError(generated, preset);
                if (violation != null) {
                    errors.add(preset.id() + " seed " + seed + ": " + violation);
                    if (errors.size() >= 3) {
                        return result(instances, errors);
                    }
                }
            }
        }
        return result(instances, errors);
    }

    private static String invariantError(GeneratedScenario generated, Preset preset) {
        Scenario scenario = generated.scenario();
        ScenarioTruth truth = generated.truth();
        if (!scenario.presetId().equals(preset.id())) {
            return "preset id mismatch";
        }
        if (scenario.turns().size() != preset.turns()) {
            return "expected " + preset.turns() + " turns, got " + scenario.turns().size();
        }
        Map<Integer, Turn> turns = new LinkedHashMap<>();
        for (Turn turn : scenario.turns()) {
            if (turns.put(turn.id(), turn) != null) {
                return "duplicate turn id " + turn.id();
            }
            if (!inRange(turn.scheduledArr()) || !inRange(turn.scheduledDep())) {
                return "turn " + turn.id() + " scheduled time outside [0,1800]";
            }
            if (turn.scheduledDep() - turn.scheduledArr() < turn.type().minTurnMinutes()) {
                return "turn " + turn.id() + " ground time below minTurn";
            }
            Hall expectedHome = turn.international() ? Hall.HALL_B : Hall.HALL_A;
            if (turn.homeHall() != expectedHome) {
                return "turn " + turn.id() + " home hall mismatch";
            }
            if (turn.arrivingPax() < 0 || turn.arrivingPax() > turn.type().seats()
                    || turn.departingPax() < 0 || turn.departingPax() > turn.type().seats()) {
                return "turn " + turn.id() + " passenger counts outside seats";
            }
            if (turn.sizeClass() != turn.type().sizeClass()) {
                return "turn " + turn.id() + " size class mismatch";
            }
            if (AIRPORT.compatibleGates(turn.sizeClass(), turn.international()).isEmpty()) {
                return "turn " + turn.id() + " has no compatible gate";
            }
        }

        Map<Integer, Integer> cancelled = new LinkedHashMap<>();
        for (Cancellation cancellation : scenario.cancellations()) {
            Turn turn = turns.get(cancellation.turnId());
            if (turn == null) {
                return "cancellation references unknown turn " + cancellation.turnId();
            }
            if (!inRange(cancellation.announcedAt()) || cancellation.announcedAt() > turn.scheduledArr()) {
                return "cancellation announcedAt invalid on turn " + cancellation.turnId();
            }
            if (cancelled.put(cancellation.turnId(), cancellation.announcedAt()) != null) {
                return "duplicate cancellation on turn " + cancellation.turnId();
            }
        }

        Map<Integer, Long> outgoing = new HashMap<>();
        Map<Integer, Long> incoming = new HashMap<>();
        for (Link link : scenario.links()) {
            if (link.pax() <= 0) {
                return "link with non-positive passengers";
            }
            Turn from = turns.get(link.fromTurn());
            Turn to = turns.get(link.toTurn());
            if (from == null || to == null) {
                return "link references an unknown turn";
            }
            if (cancelled.containsKey(link.fromTurn()) || cancelled.containsKey(link.toTurn())) {
                return "a cancelled turn has a link";
            }
            int gap = to.scheduledDep() - from.scheduledArr();
            if (gap < 75 || gap > 300) {
                return "link " + link.fromTurn() + "->" + link.toTurn() + " gap " + gap + " outside [75,300]";
            }
            outgoing.merge(link.fromTurn(), (long) link.pax(), Long::sum);
            incoming.merge(link.toTurn(), (long) link.pax(), Long::sum);
        }
        for (Turn turn : scenario.turns()) {
            long out = outgoing.getOrDefault(turn.id(), 0L);
            if (out * 100L > 85L * turn.arrivingPax()) {
                return "turn " + turn.id() + " outgoing transfers exceed 85% of arriving passengers";
            }
            long in = incoming.getOrDefault(turn.id(), 0L);
            if (in * 100L > 60L * turn.departingPax()) {
                return "turn " + turn.id() + " incoming transfers exceed 60% of departing passengers";
            }
        }

        List<WeatherWindow> windows = new ArrayList<>(scenario.weatherWindows());
        for (WeatherWindow window : windows) {
            if (window.start() < 0 || window.end() > 1800 || window.start() >= window.end()
                    || window.announcedAt() < 0 || window.announcedAt() > window.start()) {
                return "invalid weather window " + window;
            }
        }
        windows.sort(Comparator.comparingInt(WeatherWindow::start));
        for (int i = 1; i < windows.size(); i++) {
            if (windows.get(i).start() < windows.get(i - 1).end()) {
                return "weather windows overlap";
            }
        }
        if ((preset.weather() == null) != windows.isEmpty()) {
            return "weather window presence disagrees with preset";
        }

        Set<String> gateIds = new HashSet<>();
        for (Gate gate : AIRPORT.gates()) {
            gateIds.add(gate.id());
        }
        for (GateOutage outage : scenario.gateOutages()) {
            if (!gateIds.contains(outage.gateId())) {
                return "outage on unknown gate " + outage.gateId();
            }
            if (!inRange(outage.start()) || !inRange(outage.end()) || outage.end() <= outage.start()
                    || !inRange(outage.announcedAt()) || outage.announcedAt() > outage.start()) {
                return "invalid outage on gate " + outage.gateId();
            }
        }

        if (!truth.turns().keySet().equals(turns.keySet())) {
            return "truth turn ids differ from scenario turns";
        }
        Map<Integer, List<EtaUpdate>> etaByTurn = new HashMap<>();
        for (EtaUpdate update : scenario.etaUpdates()) {
            if (!turns.containsKey(update.turnId())) {
                return "ETA update references unknown turn " + update.turnId();
            }
            if (!inRange(update.knownAt()) || !inRange(update.eta())) {
                return "ETA update time outside [0,1800]";
            }
            etaByTurn.computeIfAbsent(update.turnId(), key -> new ArrayList<>()).add(update);
        }

        for (Turn turn : scenario.turns()) {
            TurnTruth turnTruth = truth.turns().get(turn.id());
            if (turnTruth.turnId() != turn.id()) {
                return "truth turn id mismatch on turn " + turn.id();
            }
            int ready = turnTruth.readyForGate(turn);
            if (ready != turn.scheduledArr() + turnTruth.delayMinutes() + turnTruth.taxiInMinutes()) {
                return "readyForGate inconsistent on turn " + turn.id();
            }
            if (!inRange(ready)) {
                return "readyForGate outside [0,1800] on turn " + turn.id();
            }
            if (turnTruth.taxiInMinutes() < 5 || turnTruth.taxiInMinutes() > 12) {
                return "taxi-in outside 5..12 on turn " + turn.id();
            }
            if (turnTruth.delayMinutes() < -20 || turnTruth.delayMinutes() > 240) {
                return "delay outside -20..240 on turn " + turn.id();
            }
            if (turnTruth.weatherExtraMinutes() < 0) {
                return "negative weather extra on turn " + turn.id();
            }
            if (turnTruth.overrunMinutes() < 0 || (turnTruth.overrunMinutes() > 0 && turnTruth.overrunMinutes() < 5)) {
                return "invalid handling overrun on turn " + turn.id();
            }
            if (turnTruth.holdMinutes() < 0 || turnTruth.holdMinutes() > 45) {
                return "invalid departure hold on turn " + turn.id();
            }
            if (turnTruth.trueTurn(turn) < turn.type().minTurnMinutes()) {
                return "trueTurn below minTurn on turn " + turn.id();
            }
            int computedPushback = ready + turnTruth.trueTurn(turn);
            int pushback = computedPushback
                    + (scenario.inWeatherWindow(computedPushback) ? turnTruth.holdMinutes() : 0);
            if (!inRange(pushback)) {
                return "true pushback outside [0,1800] on turn " + turn.id();
            }

            List<EtaUpdate> updates = etaByTurn.getOrDefault(turn.id(), new ArrayList<>());
            if (Math.abs(turnTruth.delayMinutes()) < 5) {
                if (!updates.isEmpty()) {
                    return "ETA update exists for turn " + turn.id() + " with |delay| < 5";
                }
            } else {
                if (updates.size() != 2) {
                    return "turn " + turn.id() + " expected 2 ETA updates, got " + updates.size();
                }
                updates.sort(Comparator.comparingInt(EtaUpdate::sequence));
                int previousKnown = -1;
                for (int i = 0; i < 2; i++) {
                    EtaUpdate update = updates.get(i);
                    if (update.sequence() != i + 1) {
                        return "ETA sequence invalid on turn " + turn.id();
                    }
                    if (update.knownAt() <= previousKnown) {
                        return "ETA update times not strictly ascending on turn " + turn.id();
                    }
                    if (update.knownAt() > ready) {
                        return "ETA update known after true ready time on turn " + turn.id();
                    }
                    previousKnown = update.knownAt();
                }
            }
        }

        Set<Integer> swappedIds = new HashSet<>();
        for (AircraftSwap swap : scenario.aircraftSwaps()) {
            Turn turn = turns.get(swap.turnId());
            if (turn == null) {
                return "swap references unknown turn " + swap.turnId();
            }
            if (!swappedIds.add(swap.turnId())) {
                return "duplicate swap on turn " + swap.turnId();
            }
            boolean allowed = (swap.oldSizeClass() == SizeClass.NARROW
                    && (swap.newSizeClass() == SizeClass.WIDE || swap.newSizeClass() == SizeClass.REGIONAL))
                    || (swap.oldSizeClass() == SizeClass.WIDE && swap.newSizeClass() == SizeClass.NARROW);
            if (!allowed) {
                return "swap does not make an allowed class change on turn " + swap.turnId();
            }
            if (swap.oldType().sizeClass() != swap.oldSizeClass()
                    || swap.newType().sizeClass() != swap.newSizeClass()) {
                return "swap type and class disagree on turn " + swap.turnId();
            }
            if (turn.type() != swap.newType() || turn.sizeClass() != swap.newSizeClass()) {
                return "swapped turn does not reflect new type on turn " + swap.turnId();
            }
            if (turn.arrivingPax() > turn.type().seats() || turn.departingPax() > turn.type().seats()) {
                return "passenger count exceeds seats after swap on turn " + swap.turnId();
            }
            if (!inRange(swap.announcedAt()) || swap.announcedAt() > turn.scheduledArr()) {
                return "swap announce time invalid on turn " + swap.turnId();
            }
        }

        if (scenario.gateOutages().size() != preset.outageCount()) {
            return "outage count mismatch";
        }
        if (scenario.aircraftSwaps().size() != preset.swapCount()) {
            return "swap count mismatch";
        }
        if (scenario.cancellations().size() != preset.cancelCount()) {
            return "cancellation count mismatch";
        }
        return null;
    }

    private static boolean inRange(int minute) {
        return minute >= 0 && minute <= 1800;
    }

    // 5. realism report with gates
    private static CheckOutcome checkRealism() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        Map<String, ScenarioStats> byPreset = new LinkedHashMap<>();
        System.out.println("realism report (default seeds):");
        for (Preset preset : Presets.all()) {
            GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), preset.defaultSeed());
            instances++;
            ScenarioStats stats = ScenarioStats.of(generated.scenario(), generated.truth());
            byPreset.put(preset.id(), stats);
            double shareOver15 = 100.0 * stats.laterThan15() / stats.turns();
            System.out.printf(Locale.ROOT,
                    "  %-21s turns=%2d mean=%5.1f median=%4.1f p95=%5.1f over15=%4.1f%% load=%.3f schedPeak=%2d truePeak=%2d overlaps=%d%n",
                    preset.id(), stats.turns(), stats.meanLateness(), stats.medianLateness(),
                    stats.p95Lateness(), shareOver15, stats.meanLoadFactor(),
                    stats.scheduledPeak(), stats.truePeak(), stats.scheduledOverlapPairs());
        }
        ScenarioStats calm = byPreset.get(Presets.CALM_TUESDAY);
        ScenarioStats storm = byPreset.get(Presets.THUNDERSTORM_THURSDAY);
        ScenarioStats holiday = byPreset.get(Presets.HOLIDAY_FRIDAY);
        ScenarioStats fog = byPreset.get(Presets.FOGGY_MORNING);
        ScenarioStats chaos = byPreset.get(Presets.GATE_OUTAGE_CHAOS);
        if (calm.meanLateness() < -2.0 || calm.meanLateness() > 12.0) {
            errors.add("calm mean lateness " + calm.meanLateness() + " outside [-2,12]");
        }
        if (storm.meanLateness() < calm.meanLateness() + 10.0) {
            errors.add("thunderstorm mean lateness " + storm.meanLateness() + " is not >= calm + 10");
        }
        if (fog.meanLateness() <= calm.meanLateness()) {
            errors.add("fog mean lateness " + fog.meanLateness() + " is not above calm");
        }
        if (chaos.outages() != 3 || chaos.cancellations() != 3) {
            errors.add("chaos must have exactly 3 outages and 3 cancellations, got "
                    + chaos.outages() + " and " + chaos.cancellations());
        }
        if (holiday.meanLoadFactor() < 0.9) {
            errors.add("holiday mean load factor " + holiday.meanLoadFactor() + " is below 0.9");
        }
        if (calm.scheduledPeak() > 16) {
            errors.add("calm scheduled peak " + calm.scheduledPeak() + " is above 16");
        }
        if (storm.scheduledOverlapPairs() <= 0) {
            errors.add("thunderstorm scheduled overlap pairs must be > 0");
        }
        return result(instances, errors);
    }

    // 6. performance
    private static CheckOutcome checkPerformance(boolean quick) {
        int seedCount = quick ? 10 : 50;
        int instances = 0;
        long start = System.nanoTime();
        for (Preset preset : Presets.all()) {
            for (int seed = 0; seed < seedCount; seed++) {
                ScenarioGenerator.generate(preset.id(), seed);
                instances++;
            }
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        System.out.println("performance: " + instances + " generations in " + elapsedMs + " ms (gate <= 3000 ms)");
        List<String> errors = new ArrayList<>();
        if (elapsedMs > 3000L) {
            errors.add(instances + " generations took " + elapsedMs + " ms, above 3000 ms");
        }
        return result(instances, errors);
    }

    // 7. hand cases H1-H3
    private static CheckOutcome checkHandCases() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        Airport h1Airport = Airport.of(
                List.of(new Gate("G1", Pier.AN, 0, SizeClass.WIDE, false),
                        new Gate("G2", Pier.AS, 0, SizeClass.NARROW, false)),
                Map.of(Pier.AN, 100, Pier.AS, 300), Map.of(), Map.of());
        Turn h1t1 = new Turn(0, Airline.KIWI_AIR, AircraftType.A320, SizeClass.NARROW, false,
                "KA 100", "KA 101", "SYD", "MEL", 100, 145, 100, 100, Hall.HALL_A);
        Turn h1t2 = new Turn(1, Airline.ORBIT_GLOBAL, AircraftType.B787_9, SizeClass.WIDE, false,
                "OG 200", "OG 201", "SYD", "MEL", 110, 205, 300, 300, Hall.HALL_A);
        Scenario h1 = new Scenario("hand-H1", "H1", 0, List.of(h1t1, h1t2), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of());
        ScenarioTruth h1Truth = zeroTruth(h1t1, h1t2);
        RunResult h1Greedy = Simulator.run(h1, h1Truth, h1Airport, new GreedyStrategy());
        RunResult h1Dp = Simulator.run(h1, h1Truth, h1Airport, new DpStrategy());
        instances += 2;
        expectHassle(errors, "H1 greedy", h1Greedy, 1466.6667, 0, 7200, 0, 0, 8666.6667, 6.0185);
        expectHassle(errors, "H1 dp", h1Dp, 1600, 0, 0, 0, 0, 1600, 1.1111);
        expect(errors, h1Greedy.metrics().bussedPassengers() == 600, "H1 greedy bussed passengers must be 600");
        expect(errors, h1Dp.metrics().bussedPassengers() == 0, "H1 dp bussed passengers must be 0");
        expect(errors, h1Dp.metrics().hassle().total() < h1Greedy.metrics().hassle().total(),
                "H1 dp must beat greedy");

        Turn h2t1 = new Turn(0, Airline.KIWI_AIR, AircraftType.A320, SizeClass.NARROW, false,
                "KA 110", "KA 111", "SYD", "MEL", 40, 90, 100, 100, Hall.HALL_A);
        Turn h2t2 = new Turn(1, Airline.KIWI_AIR, AircraftType.A320, SizeClass.NARROW, false,
                "KA 120", "KA 121", "SYD", "MEL", 115, 165, 100, 100, Hall.HALL_A);
        Scenario h2 = new Scenario("hand-H2", "H2", 0, List.of(h2t1, h2t2), List.of(),
                List.of(new EtaUpdate(0, 1, 20, 80)), List.of(), List.of(), List.of(), List.of());
        Map<Integer, TurnTruth> h2Map = new LinkedHashMap<>();
        h2Map.put(0, new TurnTruth(0, 40, 0, 0, 0, 0));
        h2Map.put(1, new TurnTruth(1, 0, 0, 0, 0, 0));
        ScenarioTruth h2Truth = new ScenarioTruth(h2Map);
        RunResult h2Static = Simulator.run(h2, h2Truth, h1Airport, new StaticStrategy());
        RunResult h2Greedy = Simulator.run(h2, h2Truth, h1Airport, new GreedyStrategy());
        RunResult h2Dp = Simulator.run(h2, h2Truth, h1Airport, new DpStrategy());
        instances += 3;
        expectHassle(errors, "H2 static", h2Static, 533.3333, 8000, 0, 0, 0, 8533.3333, 5.9259);
        expectHassle(errors, "H2 greedy", h2Greedy, 1066.6667, 0, 0, 0, 0, 1066.6667, 0.7407);
        expectHassle(errors, "H2 dp", h2Dp, 1066.6667, 0, 0, 0, 0, 1066.6667, 0.7407);
        expectClose(errors, "H2 static delay passenger-minutes", 4000, h2Static.metrics().delayPassengerMinutes(), 1e-3);
        expect(errors, h2Greedy.metrics().hassle().total() < h2Static.metrics().hassle().total(),
                "H2 greedy must beat static");
        expect(errors, h2Dp.metrics().hassle().total() < h2Static.metrics().hassle().total(),
                "H2 dp must beat static");

        for (int variant = 0; variant < 2; variant++) {
            int pierLink = variant == 0 ? 75 : 2400;
            Airport h3Airport = Airport.of(
                    List.of(new Gate("P", Pier.AN, 0, SizeClass.NARROW, false),
                            new Gate("Q", Pier.AS, 0, SizeClass.WIDE, false)),
                    Map.of(Pier.AN, 100, Pier.AS, 175), Map.of("AN-AS", pierLink), Map.of());
            Turn a = new Turn(0, Airline.KIWI_AIR, AircraftType.A320, SizeClass.NARROW, false,
                    "KA 130", "KA 131", "SYD", "MEL", 200, 260, 100, 100, Hall.HALL_A);
            Turn b = new Turn(1, Airline.ORBIT_GLOBAL, AircraftType.B787_9, SizeClass.WIDE, false,
                    "OG 140", "OG 141", "SYD", "MEL", 160, 255, 300, 300, Hall.HALL_A);
            Scenario h3 = new Scenario("hand-H3" + (variant == 0 ? "a" : "b"),
                    variant == 0 ? "H3a" : "H3b", 0, List.of(a, b), List.of(new Link(0, 1, 20)),
                    List.of(), List.of(), List.of(), List.of(), List.of());
            ScenarioTruth h3Truth = zeroTruth(a, b);
            RunResult h3Greedy = Simulator.run(h3, h3Truth, h3Airport, new GreedyStrategy());
            RunResult h3Dp = Simulator.run(h3, h3Truth, h3Airport, new DpStrategy());
            instances += 2;
            String label = variant == 0 ? "H3a" : "H3b";
            if (variant == 0) {
                expectHassle(errors, label + " greedy", h3Greedy, 1686.6667, 0, 0, 0, 0, 1686.6667, 1.1713);
                expectHassle(errors, label + " dp", h3Dp, 1686.6667, 0, 0, 0, 0, 1686.6667, 1.1713);
                expect(errors, h3Greedy.metrics().missedPassengers() == 0, "H3a greedy missed passengers must be 0");
                expectClose(errors, "H3a greedy transfer walk", 20, h3Greedy.metrics().hassle().transferWalk(), 1e-3);
            } else {
                expectHassle(errors, label + " greedy", h3Greedy, 1666.6667, 0, 0, 4800, 0, 6466.6667, 4.4907);
                expectHassle(errors, label + " dp", h3Dp, 1840, 0, 2400, 0, 0, 4240, 2.9444);
                expect(errors, h3Greedy.metrics().missedPassengers() == 20, "H3b greedy missed passengers must be 20");
                expect(errors, h3Dp.metrics().missedPassengers() == 0, "H3b dp missed passengers must be 0");
                expect(errors, h3Dp.metrics().bussedPassengers() == 200, "H3b dp bussed passengers must be 200");
                expectClose(errors, "H3b greedy transfer walk", 0, h3Greedy.metrics().hassle().transferWalk(), 1e-3);
                expectClose(errors, "H3b dp transfer walk", 40, h3Dp.metrics().hassle().transferWalk(), 1e-3);
            }
        }
        return result(instances, errors);
    }

    private static ScenarioTruth zeroTruth(Turn... turns) {
        Map<Integer, TurnTruth> map = new LinkedHashMap<>();
        for (Turn turn : turns) {
            map.put(turn.id(), new TurnTruth(turn.id(), 0, 0, 0, 0, 0));
        }
        return new ScenarioTruth(map);
    }

    private static void expectHassle(List<String> errors, String label, RunResult result,
                                     double walk, double waitCost, double bus, double missed,
                                     double change, double total, double personDays) {
        HassleComponents h = result.metrics().hassle();
        expectClose(errors, label + " walk", walk, h.walk() + h.transferWalk(), 1e-3);
        expectClose(errors, label + " wait", waitCost, h.waitCost(), 1e-3);
        expectClose(errors, label + " bus", bus, h.bus(), 1e-3);
        expectClose(errors, label + " missed", missed, h.missedConnection(), 1e-3);
        expectClose(errors, label + " change", change, h.gateChange(), 1e-3);
        expectClose(errors, label + " total", total, h.total(), 1e-3);
        expectClose(errors, label + " personDays", personDays, h.personDays(), 1e-4);
    }

    private static void expectClose(List<String> errors, String label, double expected, double actual, double tol) {
        if (Math.abs(expected - actual) > tol) {
            errors.add(label + " expected " + expected + " got " + actual);
        }
    }

    private static Strategy strategyFor(String id) {
        return switch (id) {
            case StaticStrategy.ID -> new StaticStrategy();
            case GreedyStrategy.ID -> new GreedyStrategy();
            case DpStrategy.ID -> new DpStrategy();
            default -> throw new IllegalArgumentException("unknown strategy: " + id);
        };
    }

    // 8. audit and validator
    private static CheckOutcome checkAudit(boolean quick) {
        int seedCount = quick ? 3 : 10;
        int instances = 0;
        List<String> errors = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            for (int seed = 0; seed < seedCount; seed++) {
                GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), seed);
                for (String id : List.of(StaticStrategy.ID, GreedyStrategy.ID, DpStrategy.ID)) {
                    RunResult result = Simulator.run(generated, strategyFor(id));
                    instances++;
                    ScoreAuditor.AuditResult audit = ScoreAuditor.audit(result, AIRPORT);
                    if (!audit.passed()) {
                        errors.add(preset.id() + " seed " + seed + " " + id + " audit: " + audit.reason());
                    }
                    RunValidator.ValidationResult validation = RunValidator.validate(
                            generated.scenario(), generated.truth(), AIRPORT, result);
                    if (!validation.passed()) {
                        errors.add(preset.id() + " seed " + seed + " " + id + " validator: " + validation.reason());
                    }
                    if (errors.size() >= 3) {
                        return result(instances, errors);
                    }
                }
            }
        }
        return result(instances, errors);
    }

    // 9. determinism
    private static CheckOutcome checkRunDeterminism() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), preset.defaultSeed());
            for (String id : List.of(StaticStrategy.ID, GreedyStrategy.ID, DpStrategy.ID)) {
                RunResult first = Simulator.run(generated, strategyFor(id));
                RunResult second = Simulator.run(generated, strategyFor(id));
                instances++;
                String h1 = RunDigest.hash(first);
                String h2 = RunDigest.hash(second);
                if (!h1.equals(h2)) {
                    errors.add(preset.id() + " " + id + " hashes differ");
                }
                if (errors.size() >= 3) {
                    return result(instances, errors);
                }
            }
        }
        return result(instances, errors);
    }

    // 10. no-peeking
    private static CheckOutcome checkNoPeeking() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        Preset preset = Presets.require(Presets.THUNDERSTORM_THURSDAY);
        GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), preset.defaultSeed());
        Scenario scenario = generated.scenario();
        ScenarioTruth truth = generated.truth();
        Turn delayTurn = null;
        for (Turn turn : scenario.turns()) {
            if (!isCancelled(scenario, turn.id()) && truth.readyForGate(turn) > 0) {
                delayTurn = turn;
                break;
            }
        }
        if (delayTurn == null) {
            return result(0, List.of("no non-cancelled turn for delay test"));
        }
        int delayCutoff = truth.readyForGate(delayTurn);
        ScenarioTruth delayTruth = copyTruth(truth, delayTurn.id(), 20, 0);

        RunResult staticOriginal = Simulator.run(generated, strategyFor(StaticStrategy.ID));
        Turn overrunTurn = null;
        for (RunResult.TurnResult tr : staticOriginal.turns()) {
            if (RunResult.COMPLETED.equals(tr.status()) && tr.dockAt() > 0) {
                overrunTurn = turnById(scenario, tr.turnId());
                break;
            }
        }
        if (overrunTurn == null) {
            return result(0, List.of("no completed turn for overrun test"));
        }
        ScenarioTruth overrunTruth = copyTruth(truth, overrunTurn.id(), 0, 20);

        for (String id : List.of(StaticStrategy.ID, GreedyStrategy.ID, DpStrategy.ID)) {
            RunResult original = "static".equals(id) ? staticOriginal : Simulator.run(generated, strategyFor(id));
            RunResult delayed = Simulator.run(scenario, delayTruth, AIRPORT, strategyFor(id));
            instances++;
            if (!replansBefore(original, delayCutoff).equals(replansBefore(delayed, delayCutoff))) {
                errors.add(id + " delay no-peeking replans differ before " + delayCutoff);
            }
            RunResult.TurnResult originalOverrunTurn = null;
            for (RunResult.TurnResult tr : original.turns()) {
                if (tr.turnId() == overrunTurn.id()) {
                    originalOverrunTurn = tr;
                    break;
                }
            }
            if (originalOverrunTurn == null || !RunResult.COMPLETED.equals(originalOverrunTurn.status())) {
                errors.add(id + " overrun turn not completed in original run");
                continue;
            }
            int overrunCutoff = originalOverrunTurn.dockAt();
            RunResult overrun = Simulator.run(scenario, overrunTruth, AIRPORT, strategyFor(id));
            instances++;
            if (!replansBefore(original, overrunCutoff).equals(replansBefore(overrun, overrunCutoff))) {
                errors.add(id + " overrun no-peeking replans differ before " + overrunCutoff);
            }
            if (errors.size() >= 3) {
                return result(instances, errors);
            }
        }
        return result(instances, errors);
    }

    private static boolean isCancelled(Scenario scenario, int turnId) {
        for (Cancellation cancellation : scenario.cancellations()) {
            if (cancellation.turnId() == turnId) {
                return true;
            }
        }
        return false;
    }

    private static Turn turnById(Scenario scenario, int turnId) {
        for (Turn turn : scenario.turns()) {
            if (turn.id() == turnId) {
                return turn;
            }
        }
        throw new IllegalArgumentException("unknown turn " + turnId);
    }

    private static ScenarioTruth copyTruth(ScenarioTruth truth, int turnId, int addDelay, int addOverrun) {
        Map<Integer, TurnTruth> map = new LinkedHashMap<>(truth.turns());
        TurnTruth old = map.get(turnId);
        map.put(turnId, new TurnTruth(turnId, old.delayMinutes() + addDelay, old.taxiInMinutes(),
                old.overrunMinutes() + addOverrun, old.holdMinutes(), old.weatherExtraMinutes()));
        return new ScenarioTruth(map);
    }

    private static List<RunResult.ReplanEntry> replansBefore(RunResult result, int cutoff) {
        List<RunResult.ReplanEntry> list = new ArrayList<>();
        for (RunResult.ReplanEntry entry : result.replans()) {
            if (entry.time() < cutoff) {
                list.add(entry);
            }
        }
        return list;
    }

    // 11. DP vs brute force
    private static CheckOutcome checkDpVsBruteForce(boolean quick) {
        int count = quick ? 40 : 200;
        int instances = 0;
        List<String> errors = new ArrayList<>();
        List<Gate> standardGates = AIRPORT.gates();
        for (int p = 0; p < count; p++) {
            Random rng = new Random(900_000L + p);
            int gateCount = 2 + rng.nextInt(5);
            List<Gate> shuffled = new ArrayList<>(standardGates);
            for (int i = shuffled.size() - 1; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                Collections.swap(shuffled, i, j);
            }
            List<Gate> gates = new ArrayList<>(shuffled.subList(0, gateCount));
            Airport airport = Airport.custom(gates);
            int turnCount = 1 + rng.nextInt(5);
            List<TurnView> turns = new ArrayList<>();
            for (int i = 0; i < turnCount; i++) {
                AircraftType type = AircraftType.values()[rng.nextInt(AircraftType.values().length)];
                boolean international = rng.nextBoolean();
                int scheduledArr = rng.nextInt(61);
                int scheduledDep = scheduledArr + type.minTurnMinutes() + rng.nextInt(31);
                int plannedReady = scheduledArr + rng.nextInt(16);
                int arrivingPax = rng.nextInt(type.seats() + 1);
                int departingPax = rng.nextInt(type.seats() + 1);
                Hall home = gates.get(0).hall();
                turns.add(new TurnView(i, type, type.sizeClass(), international, scheduledArr, scheduledDep,
                        plannedReady, arrivingPax, departingPax, home, false));
            }
            List<LinkView> links = new ArrayList<>();
            int linkCount = rng.nextInt(3);
            for (int l = 0; l < linkCount && turnCount >= 2; l++) {
                int a = rng.nextInt(turnCount);
                int b = rng.nextInt(turnCount);
                if (a != b) {
                    links.add(new LinkView(a, b, 1 + rng.nextInt(20)));
                }
            }
            StrategyView view = new StrategyView(0, airport, ScoringConfig.v1(), 180, turns,
                    List.of(), List.of(), links, Map.of(), Set.of(), Set.of());
            CostModel model = new CostModel(view);
            Map<String, Integer> baseFree = model.baseFreeTimes();
            List<List<String>> candidates = new ArrayList<>();
            for (TurnView turn : turns) {
                candidates.add(model.usableCompatibleGates(turn, false));
            }
            WindowSolver.Solution solution = WindowSolver.solve(turns, candidates, baseFree, model,
                    Map.of(), 10_000_000L);
            instances++;
            if (solution.budgetExceeded()) {
                errors.add("problem " + p + " DP budget exceeded");
            } else {
                double brute = bruteForceCost(turns, candidates, baseFree, model);
                if (Math.abs(solution.cost() - brute) > 1e-6) {
                    errors.add("problem " + p + " DP " + solution.cost() + " != brute " + brute);
                }
                double assignmentCost = costOfAssignments(turns, solution.assignments(), baseFree, model);
                if (Math.abs(assignmentCost - solution.cost()) > 1e-6) {
                    errors.add("problem " + p + " DP assignment cost " + assignmentCost
                            + " != " + solution.cost());
                }
                double greedy = greedyWindowCost(turns, candidates, baseFree, model);
                if (solution.cost() > greedy + 1e-6) {
                    errors.add("problem " + p + " DP " + solution.cost() + " > greedy " + greedy);
                }
            }
            if (errors.size() >= 3) {
                break;
            }
        }
        return result(instances, errors);
    }

    private static double bruteForceCost(List<TurnView> turns, List<List<String>> candidates,
                                         Map<String, Integer> baseFree, CostModel model) {
        return bruteRec(turns, candidates, model, 0, new LinkedHashMap<>(baseFree));
    }

    private static double bruteRec(List<TurnView> turns, List<List<String>> candidates, CostModel model,
                                   int index, Map<String, Integer> free) {
        if (index == turns.size()) {
            return 0.0;
        }
        TurnView turn = turns.get(index);
        double best = Double.POSITIVE_INFINITY;
        for (String gate : candidates.get(index)) {
            int freeTime = free.getOrDefault(gate, 0);
            double cost = model.costFor(turn, gate, freeTime, Map.of());
            Map<String, Integer> next = new LinkedHashMap<>(free);
            int dock = Math.max(turn.plannedReady(), freeTime);
            int push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
            next.put(gate, push + turn.clearanceMinutes());
            double total = cost + bruteRec(turns, candidates, model, index + 1, next);
            if (total < best) {
                best = total;
            }
        }
        double remoteCost = model.costFor(turn, Airport.REMOTE_ID, 0, Map.of());
        double total = remoteCost + bruteRec(turns, candidates, model, index + 1, free);
        if (total < best) {
            best = total;
        }
        return best;
    }

    private static double costOfAssignments(List<TurnView> turns, Map<Integer, String> assignments,
                                            Map<String, Integer> baseFree, CostModel model) {
        Map<String, Integer> free = new LinkedHashMap<>(baseFree);
        double total = 0.0;
        for (TurnView turn : turns) {
            String gate = assignments.get(turn.turnId());
            if (gate == null) {
                return Double.POSITIVE_INFINITY;
            }
            int freeTime = Airport.REMOTE_ID.equals(gate) ? 0 : free.getOrDefault(gate, 0);
            total += model.costFor(turn, gate, freeTime, Map.of());
            if (!Airport.REMOTE_ID.equals(gate)) {
                int dock = Math.max(turn.plannedReady(), freeTime);
                int push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
                free.put(gate, push + turn.clearanceMinutes());
            }
        }
        return total;
    }

    private static double greedyWindowCost(List<TurnView> turns, List<List<String>> candidates,
                                           Map<String, Integer> baseFree, CostModel model) {
        Map<String, Integer> free = new LinkedHashMap<>(baseFree);
        double total = 0.0;
        for (int i = 0; i < turns.size(); i++) {
            TurnView turn = turns.get(i);
            String bestGate = null;
            double bestCost = Double.POSITIVE_INFINITY;
            for (String gate : candidates.get(i)) {
                int freeTime = free.getOrDefault(gate, 0);
                int wait = Math.max(0, freeTime - turn.plannedReady());
                if (wait > ScoringConfig.v1().greedyRemoteThresholdMinutes()) {
                    continue;
                }
                double cost = model.costFor(turn, gate, freeTime, Map.of());
                if (cost < bestCost - 1e-12) {
                    bestCost = cost;
                    bestGate = gate;
                }
            }
            if (bestGate == null) {
                total += model.costFor(turn, Airport.REMOTE_ID, 0, Map.of());
            } else {
                total += bestCost;
                int freeTime = free.getOrDefault(bestGate, 0);
                int dock = Math.max(turn.plannedReady(), freeTime);
                int push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
                free.put(bestGate, push + turn.clearanceMinutes());
            }
        }
        return total;
    }

    // 12. DP bookkeeping
    private static CheckOutcome checkDpBookkeeping() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), preset.defaultSeed());
            RunResult result = Simulator.run(generated, new DpStrategy());
            instances++;
            RunResult.Timings timings = result.timings();
            System.out.println("dp-bookkeeping: " + preset.id() + " exact=" + timings.windowsExact()
                    + " shrunk=" + timings.windowsShrunk() + " states=" + timings.dpStates()
                    + " run_ms=" + timings.runMs());
            if (timings.windowsExact() + timings.windowsShrunk() <= 0) {
                errors.add(preset.id() + " reported no DP windows");
            }
        }
        return result(instances, errors);
    }

    // 13. information policy
    private static CheckOutcome checkInformationPolicy() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), preset.defaultSeed());
            Scenario scenario = generated.scenario();
            for (String id : List.of(StaticStrategy.ID, GreedyStrategy.ID, DpStrategy.ID)) {
                RunResult result = Simulator.run(generated, strategyFor(id));
                instances++;
                for (RunResult.ReplanEntry entry : result.replans()) {
                    int time = entry.time();
                    for (RunResult.AssignmentChange change : entry.changes()) {
                        if (change.to() == null) {
                            continue;
                        }
                        Turn turn = turnById(scenario, change.turnId());
                        if (StaticStrategy.ID.equals(id)) {
                            if (change.from() != null && !change.from().equals(change.to())
                                    && isGateLegalAt(change.from(), turn, scenario, time)) {
                                errors.add(preset.id() + " static changed legal gate " + change.from()
                                        + " at " + time + " turn " + change.turnId());
                            }
                        } else if (!isGateLegalAt(change.to(), turn, scenario, time)) {
                            errors.add(preset.id() + " " + id + " assigned illegal gate " + change.to()
                                    + " at " + time + " turn " + change.turnId());
                        }
                    }
                }
                for (AircraftSwap swap : scenario.aircraftSwaps()) {
                    if (!hasReplanReason(result, swap.announcedAt(), "swap:" + swap.turnId())) {
                        errors.add(preset.id() + " " + id + " missing swap replan " + swap.turnId());
                    }
                }
                for (Cancellation cancellation : scenario.cancellations()) {
                    if (!hasReplanReason(result, cancellation.announcedAt(), "cancel:" + cancellation.turnId())) {
                        errors.add(preset.id() + " " + id + " missing cancel replan " + cancellation.turnId());
                    }
                }
                if (errors.size() >= 3) {
                    return result(instances, errors);
                }
            }
        }
        return result(instances, errors);
    }

    private static boolean isGateLegalAt(String gate, Turn turn, Scenario scenario, int time) {
        if (Airport.REMOTE_ID.equals(gate)) {
            return true;
        }
        for (GateOutage outage : scenario.gateOutages()) {
            if (outage.gateId().equals(gate) && outage.announcedAt() <= time && outage.end() > time) {
                return false;
            }
        }
        SizeClass knownSize = turn.sizeClass();
        for (AircraftSwap swap : scenario.aircraftSwaps()) {
            if (swap.turnId() == turn.id() && swap.announcedAt() > time) {
                knownSize = swap.oldSizeClass();
                break;
            }
        }
        try {
            return AIRPORT.canUse(AIRPORT.gate(gate), knownSize, turn.international());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean hasReplanReason(RunResult result, int time, String reason) {
        for (RunResult.ReplanEntry entry : result.replans()) {
            if (entry.time() == time && entry.reasons().contains(reason)) {
                return true;
            }
        }
        return false;
    }

    // 14. run performance
    private static CheckOutcome checkRunPerformance() {
        int instances = 0;
        List<String> errors = new ArrayList<>();
        System.out.println("machine: " + System.getProperty("os.name") + " " + System.getProperty("os.arch")
                + " " + System.getProperty("os.version") + ", Java " + System.getProperty("java.version")
                + ", " + Runtime.getRuntime().availableProcessors() + " CPUs");
        for (Preset preset : Presets.all()) {
            GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), preset.defaultSeed());
            for (String id : List.of(StaticStrategy.ID, GreedyStrategy.ID, DpStrategy.ID)) {
                RunResult result = Simulator.run(generated, strategyFor(id));
                instances++;
                long ms = result.timings().runMs();
                System.out.println("run-performance: " + preset.id() + " " + id + " " + ms + " ms");
                if (DpStrategy.ID.equals(id) && ms > 8000L) {
                    errors.add(preset.id() + " dp " + ms + " ms > 8000 ms");
                }
            }
        }
        return result(instances, errors);
    }

    // 15. comparison report (informational)
    private static CheckOutcome checkComparisonReport(boolean quick) {
        int seedCount = quick ? 5 : 15;
        int instances = 0;
        List<String> errors = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            double sumStatic = 0.0;
            double sumGreedy = 0.0;
            double sumDp = 0.0;
            int dpWins = 0;
            int dpTies = 0;
            int dpLosses = 0;
            int greedyWins = 0;
            int greedyTies = 0;
            int greedyLosses = 0;
            for (int seed = 0; seed < seedCount; seed++) {
                GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), seed);
                double s = Simulator.run(generated, strategyFor(StaticStrategy.ID)).metrics().hassle().total();
                double g = Simulator.run(generated, strategyFor(GreedyStrategy.ID)).metrics().hassle().total();
                double d = Simulator.run(generated, strategyFor(DpStrategy.ID)).metrics().hassle().total();
                instances += 3;
                sumStatic += s;
                sumGreedy += g;
                sumDp += d;
                if (d < g - 1e-6) {
                    dpWins++;
                } else if (d > g + 1e-6) {
                    dpLosses++;
                } else {
                    dpTies++;
                }
                if (g < s - 1e-6) {
                    greedyWins++;
                } else if (g > s + 1e-6) {
                    greedyLosses++;
                } else {
                    greedyTies++;
                }
            }
            System.out.printf(Locale.ROOT,
                    "comparison-report: %s seeds=%d mean_hassle static=%.2f greedy=%.2f dp=%.2f "
                            + "dp_vs_greedy W/T/L=%d/%d/%d greedy_vs_static W/T/L=%d/%d/%d%n",
                    preset.id(), seedCount, sumStatic / seedCount, sumGreedy / seedCount, sumDp / seedCount,
                    dpWins, dpTies, dpLosses, greedyWins, greedyTies, greedyLosses);
        }
        return result(instances, errors);
    }

    private static void expect(List<String> errors, boolean condition, String message) {
        if (!condition) {
            errors.add(message);
        }
    }

    private static void expectEquals(List<String> errors, String label, int expected, int actual) {
        if (expected != actual) {
            errors.add(label + " expected " + expected + " got " + actual);
        }
    }

    private static CheckOutcome result(int instances, List<String> errors) {
        if (errors.isEmpty()) {
            return new CheckOutcome("", true, "", instances);
        }
        return new CheckOutcome("", false, String.join("; ", errors.subList(0, Math.min(3, errors.size()))), instances);
    }

    @FunctionalInterface
    private interface CheckBody {
        CheckOutcome run();
    }

    private record CheckOutcome(String name, boolean passed, String reason, int instances) {
    }

    private record AirlineSpec(String displayName, double internationalShare, List<String> fleet) {
    }
}
