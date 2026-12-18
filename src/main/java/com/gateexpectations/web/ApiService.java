package com.gateexpectations.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import com.gateexpectations.layout.Hall;
import com.gateexpectations.layout.Pier;
import com.gateexpectations.model.SizeClass;
import com.gateexpectations.scenario.Cancellation;
import com.gateexpectations.scenario.GateOutage;
import com.gateexpectations.scenario.GeneratedScenario;
import com.gateexpectations.scenario.Link;
import com.gateexpectations.scenario.Preset;
import com.gateexpectations.scenario.Presets;
import com.gateexpectations.scenario.Scenario;
import com.gateexpectations.scenario.ScenarioGenerator;
import com.gateexpectations.scenario.Turn;
import com.gateexpectations.scenario.WeatherKind;
import com.gateexpectations.scenario.WeatherWindow;
import com.gateexpectations.score.HassleComponents;
import com.gateexpectations.score.ScoringConfig;
import com.gateexpectations.sim.Metrics;
import com.gateexpectations.sim.RunResult;
import com.gateexpectations.sim.Simulator;
import com.gateexpectations.strategy.StaticStrategy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds every JSON payload for the API from the simulation model. */
public final class ApiService {
    public static final String APP_NAME = "Gate Expectations";
    public static final String APP_VERSION = "1.0.0";
    public static final String START_CLOCK = "05:00";
    public static final List<String> STRATEGIES = List.of("static", "greedy", "dp");
    public static final List<String> MOMENT_KINDS = List.of(
            "STORM_HIT", "BIGGEST_WAIT", "MOST_CHANGES", "BEST_SAVE", "CHAIN_REACTION", "OUTAGE");
    public static final Map<String, String> MOMENT_TITLES = momentTitles();

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Airport AIRPORT = Airport.standard();
    private static final int GATE_CHANGE_ANNOUNCED_MINUTES = ScoringConfig.v1().gateChangeAnnouncedMinutes();

    private final Map<String, Object> metaPresets;

    public ApiService() {
        List<Map<String, Object>> presets = new ArrayList<>();
        for (Preset preset : Presets.all()) {
            GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), preset.defaultSeed());
            Scenario scenario = generated.scenario();
            boolean hasStorm = false;
            boolean hasFog = false;
            for (WeatherWindow window : scenario.weatherWindows()) {
                if (window.kind() == WeatherKind.STORM) {
                    hasStorm = true;
                } else if (window.kind() == WeatherKind.FOG) {
                    hasFog = true;
                }
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", preset.id());
            item.put("name", preset.displayName());
            item.put("seed", preset.defaultSeed());
            item.put("turns", scenario.turns().size());
            item.put("gates", AIRPORT.gates().size());
            item.put("hasStorm", hasStorm);
            item.put("hasFog", hasFog);
            item.put("outages", scenario.gateOutages().size());
            item.put("swaps", scenario.aircraftSwaps().size());
            item.put("cancellations", scenario.cancellations().size());
            presets.add(item);
        }
        this.metaPresets = Map.of("presets", presets);
    }

    private static Map<String, String> momentTitles() {
        Map<String, String> titles = new LinkedHashMap<>();
        titles.put("STORM_HIT", "moments.stormHit");
        titles.put("BIGGEST_WAIT", "moments.biggestWait");
        titles.put("MOST_CHANGES", "moments.mostChanges");
        titles.put("BEST_SAVE", "moments.bestSave");
        titles.put("CHAIN_REACTION", "moments.chainReaction");
        titles.put("OUTAGE", "moments.outage");
        return titles;
    }

    public static byte[] json(Object value) {
        try {
            return MAPPER.writeValueAsBytes(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("JSON encoding failed");
        }
    }

    public static Map<String, Object> ok(Object data) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("ok", true);
        envelope.put("data", data);
        return envelope;
    }

    public static Map<String, Object> error(String code, String message, Map<String, Object> details) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        if (details != null) {
            error.put("details", details);
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("ok", false);
        envelope.put("error", error);
        return envelope;
    }

    // ---- meta ----

    @SuppressWarnings("unchecked")
    public Map<String, Object> meta() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", APP_NAME);
        data.put("version", APP_VERSION);
        data.put("presets", metaPresets.get("presets"));
        data.put("strategies", STRATEGIES);
        Map<String, Object> limits = new LinkedHashMap<>();
        limits.put("bodyBytesMax", GateServer.MAX_BODY_BYTES);
        limits.put("solverThreads", RunService.SOLVER_THREADS);
        limits.put("timeoutSeconds", RunService.TIMEOUT_SECONDS);
        limits.put("cacheEntries", RunService.CACHE_ENTRIES);
        limits.put("maxOutstandingTasks", RunService.MAX_OUTSTANDING_TASKS);
        data.put("limits", limits);
        data.put("weights", ScoringConfig.v1());
        return data;
    }

    // ---- airport ----

    public Map<String, Object> airport() {
        Map<String, Object> data = new LinkedHashMap<>();

        List<Map<String, Object>> halls = new ArrayList<>();
        for (Hall hall : Hall.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", hall.name());
            item.put("name", hall.label());
            item.put("x", hall.drawX());
            item.put("y", hall.drawY());
            halls.add(item);
        }
        data.put("halls", halls);

        List<Map<String, Object>> piers = new ArrayList<>();
        for (Pier pier : Pier.values()) {
            int root = -1;
            int maxPos = -1;
            for (Gate gate : AIRPORT.gates()) {
                if (gate.pier() == pier) {
                    root = AIRPORT.gateToHall(gate) - gate.pos();
                    maxPos = Math.max(maxPos, gate.pos());
                }
            }
            if (root < 0) {
                continue;
            }
            double scale = pier.drawScale();
            double dx = pier.drawDx();
            double dy = pier.drawDy();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", pier.name());
            item.put("hall", pier.hall().name());
            item.put("x1", round3(pier.hall().drawX() + dx * scale * root));
            item.put("y1", round3(pier.hall().drawY() + dy * scale * root));
            item.put("x2", round3(pier.hall().drawX() + dx * scale * (root + maxPos + 25)));
            item.put("y2", round3(pier.hall().drawY() + dy * scale * (root + maxPos + 25)));
            piers.add(item);
        }
        data.put("piers", piers);

        List<Map<String, Object>> gates = new ArrayList<>();
        for (Gate gate : AIRPORT.gates()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", gate.id());
            item.put("hall", gate.hall().name());
            item.put("pier", gate.pier().name());
            item.put("size", gate.sizeClass().name());
            item.put("international", gate.internationalCapable());
            item.put("x", round3(AIRPORT.x(gate)));
            item.put("y", round3(AIRPORT.y(gate)));
            item.put("toHallM", AIRPORT.gateToHall(gate));
            gates.add(item);
        }
        data.put("gates", gates);

        data.put("pierLinkM", 120);

        List<Map<String, Object>> hallLinks = new ArrayList<>();
        Hall[] hallValues = Hall.values();
        for (int i = 0; i < hallValues.length; i++) {
            for (int j = i + 1; j < hallValues.length; j++) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("a", hallValues[i].name());
                item.put("b", hallValues[j].name());
                item.put("m", AIRPORT.hallLink(hallValues[i], hallValues[j]));
                hallLinks.add(item);
            }
        }
        data.put("hallLinks", hallLinks);

        List<String> gateIds = new ArrayList<>();
        List<List<Integer>> matrix = new ArrayList<>();
        for (Gate g1 : AIRPORT.gates()) {
            gateIds.add(g1.id());
            List<Integer> row = new ArrayList<>();
            for (Gate g2 : AIRPORT.gates()) {
                row.add(AIRPORT.gateToGate(g1, g2));
            }
            matrix.add(row);
        }
        Map<String, Object> gateToGate = new LinkedHashMap<>();
        gateToGate.put("gateIds", gateIds);
        gateToGate.put("matrix", matrix);
        data.put("gateToGateM", gateToGate);

        data.put("walkMetersPerMinute", Airport.WALK_METERS_PER_MINUTE);

        Map<String, Object> remote = new LinkedHashMap<>();
        remote.put("walkM", Airport.REMOTE_WALK_METERS);
        remote.put("busMinutes", Airport.REMOTE_BUS_MINUTES);
        data.put("remote", remote);

        List<Map<String, Object>> sizeRules = new ArrayList<>();
        for (SizeClass gateSize : List.of(SizeClass.REGIONAL, SizeClass.NARROW, SizeClass.WIDE)) {
            List<String> accepts = new ArrayList<>();
            for (SizeClass aircraft : SizeClass.values()) {
                if (aircraft.fitsIn(gateSize)) {
                    accepts.add(aircraft.name());
                }
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("gateSize", gateSize.name());
            item.put("accepts", accepts);
            sizeRules.add(item);
        }
        data.put("sizeRules", sizeRules);
        return data;
    }

    private static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    // ---- scenario ----

    public Map<String, Object> scenarioData(String presetId, int seed) {
        GeneratedScenario generated = ScenarioGenerator.generate(presetId, seed);
        Scenario scenario = generated.scenario();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("preset", scenario.presetId());
        data.put("seed", scenario.seed());
        data.put("startClock", START_CLOCK);

        List<Map<String, Object>> turns = new ArrayList<>();
        for (Turn turn : scenario.turns()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", turn.id());
            item.put("airline", turn.airline().code());
            item.put("airlineName", turn.airline().displayName());
            item.put("type", turn.type().code());
            item.put("sizeClass", turn.sizeClass().name());
            item.put("international", turn.international());
            item.put("inboundNo", turn.inboundNo());
            item.put("outboundNo", turn.outboundNo());
            item.put("origin", turn.origin());
            item.put("destination", turn.destination());
            item.put("scheduledArr", turn.scheduledArr());
            item.put("scheduledDep", turn.scheduledDep());
            item.put("arrivingPax", turn.arrivingPax());
            item.put("departingPax", turn.departingPax());
            item.put("homeHall", turn.homeHall().name());
            turns.add(item);
        }
        data.put("turns", turns);

        List<Map<String, Object>> links = new ArrayList<>();
        for (Link link : scenario.links()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fromTurn", link.fromTurn());
            item.put("toTurn", link.toTurn());
            item.put("pax", link.pax());
            links.add(item);
        }
        data.put("links", links);

        Map<String, Object> disruptions = new LinkedHashMap<>();
        List<Map<String, Object>> weather = new ArrayList<>();
        for (WeatherWindow window : scenario.weatherWindows()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("kind", window.kind().name());
            item.put("start", window.start());
            item.put("end", window.end());
            weather.add(item);
        }
        disruptions.put("weather", weather);

        List<Map<String, Object>> outages = new ArrayList<>();
        for (GateOutage outage : scenario.gateOutages()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("gate", outage.gateId());
            item.put("start", outage.start());
            item.put("end", outage.end());
            item.put("announcedAt", outage.announcedAt());
            outages.add(item);
        }
        disruptions.put("outages", outages);

        List<Map<String, Object>> swaps = new ArrayList<>();
        scenario.aircraftSwaps().forEach(swap -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("turn", swap.turnId());
            item.put("newClass", swap.newSizeClass().name());
            item.put("announcedAt", swap.announcedAt());
            swaps.add(item);
        });
        disruptions.put("swaps", swaps);

        List<Map<String, Object>> cancellations = new ArrayList<>();
        for (Cancellation cancellation : scenario.cancellations()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("turn", cancellation.turnId());
            item.put("announcedAt", cancellation.announcedAt());
            cancellations.add(item);
        }
        disruptions.put("cancellations", cancellations);
        data.put("disruptions", disruptions);

        data.put("planConflicts", planConflicts(generated));
        return data;
    }

    /** Pairs of non-cancelled turns in STATIC's first plan that share a gate and overlap in truth time. */
    public static int planConflicts(GeneratedScenario generated) {
        Scenario scenario = generated.scenario();
        RunResult staticRun = Simulator.run(generated, new StaticStrategy());
        Map<Integer, String> initialPlan = new LinkedHashMap<>();
        if (!staticRun.replans().isEmpty() && staticRun.replans().get(0).time() == 0) {
            for (RunResult.AssignmentChange change : staticRun.replans().get(0).changes()) {
                if (change.to() != null) {
                    initialPlan.put(change.turnId(), change.to());
                }
            }
        }
        Set<Integer> cancelled = new LinkedHashSet<>();
        for (Cancellation cancellation : scenario.cancellations()) {
            cancelled.add(cancellation.turnId());
        }
        Map<String, List<int[]>> windowsByGate = new LinkedHashMap<>();
        for (Turn turn : scenario.turns()) {
            if (cancelled.contains(turn.id())) {
                continue;
            }
            String gate = initialPlan.get(turn.id());
            if (gate == null || Airport.REMOTE_ID.equals(gate)) {
                continue;
            }
            int ready = generated.truth().readyForGate(turn);
            int push = Math.max(turn.scheduledDep(), ready + generated.truth().trueTurn(turn));
            if (scenario.inWeatherWindow(push)) {
                push += generated.truth().holdMinutes(turn);
            }
            windowsByGate.computeIfAbsent(gate, k -> new ArrayList<>()).add(new int[]{ready, push});
        }
        int conflicts = 0;
        for (List<int[]> windows : windowsByGate.values()) {
            for (int i = 0; i < windows.size(); i++) {
                for (int j = i + 1; j < windows.size(); j++) {
                    int[] a = windows.get(i);
                    int[] b = windows.get(j);
                    if (a[0] < b[1] && b[0] < a[1]) {
                        conflicts++;
                    }
                }
            }
        }
        return conflicts;
    }

    // ---- run ----

    public Map<String, Object> runData(RunResult result) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("presetId", result.presetId());
        data.put("presetName", result.presetName());
        data.put("seed", result.seed());
        data.put("strategyId", result.strategyId());
        data.put("scoringVersion", result.scoringVersion());

        Map<Integer, double[]> turnHassle = turnHassle(result);
        List<Map<String, Object>> turns = new ArrayList<>();
        for (RunResult.TurnResult turn : result.turns()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("turnId", turn.turnId());
            item.put("type", turn.type().code());
            item.put("sizeClass", turn.sizeClass().name());
            item.put("international", turn.international());
            item.put("homeHall", turn.homeHall().name());
            item.put("scheduledArr", turn.scheduledArr());
            item.put("scheduledDep", turn.scheduledDep());
            item.put("arrivingPax", turn.arrivingPax());
            item.put("departingPax", turn.departingPax());
            item.put("readyAt", turn.trueReadyAt());
            item.put("dockAt", turn.dockAt());
            item.put("pushAt", turn.pushAt());
            item.put("waitMin", turn.waitMin());
            item.put("gate", turn.gate());
            item.put("remote", turn.remote());
            item.put("forcedRemote", turn.forcedRemote());
            item.put("status", turn.status());
            item.put("trueTurnMinutes", turn.trueTurnMinutes());
            item.put("clearanceMinutes", turn.clearanceMinutes());
            item.put("hassle", turnHassleMap(turnHassle.get(turn.turnId())));
            turns.add(item);
        }
        data.put("turns", turns);

        List<Map<String, Object>> links = new ArrayList<>();
        for (RunResult.LinkOutcome link : result.links()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fromTurn", link.fromTurn());
            item.put("toTurn", link.toTurn());
            item.put("pax", link.pax());
            item.put("walkM", link.distanceMeters());
            item.put("walkMinutes", link.walkMinutes());
            item.put("missed", link.missed());
            links.add(item);
        }
        data.put("links", links);

        List<Map<String, Object>> replans = new ArrayList<>();
        for (RunResult.ReplanEntry entry : result.replans()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("t", entry.time());
            item.put("reasons", entry.reasons());
            List<Map<String, Object>> changes = new ArrayList<>();
            for (RunResult.AssignmentChange change : entry.changes()) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("turnId", change.turnId());
                c.put("from", change.from());
                c.put("to", change.to());
                c.put("announced", change.announced());
                changes.add(c);
            }
            item.put("changes", changes);
            replans.add(item);
        }
        data.put("replans", replans);

        Map<String, List<Map<String, Object>>> occupancy = new LinkedHashMap<>();
        for (Gate gate : AIRPORT.gates()) {
            occupancy.put(gate.id(), new ArrayList<>());
        }
        occupancy.put(Airport.REMOTE_ID, new ArrayList<>());
        for (RunResult.TurnResult turn : result.turns()) {
            if (RunResult.COMPLETED.equals(turn.status())) {
                Map<String, Object> interval = new LinkedHashMap<>();
                interval.put("turnId", turn.turnId());
                interval.put("start", turn.dockAt());
                interval.put("end", turn.pushAt());
                occupancy.computeIfAbsent(turn.gate(), k -> new ArrayList<>()).add(interval);
            }
        }
        data.put("occupancy", occupancy);

        data.put("metrics", metricsMap(result.metrics()));
        Map<String, Object> timings = new LinkedHashMap<>();
        timings.put("runMs", result.timings().runMs());
        timings.put("windowsExact", result.timings().windowsExact());
        timings.put("windowsShrunk", result.timings().windowsShrunk());
        timings.put("dpStates", result.timings().dpStates());
        data.put("timings", timings);
        return data;
    }

    private static Map<String, Object> turnHassleMap(double[] h) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("walk", h[0]);
        item.put("transferWalk", h[1]);
        item.put("waitCost", h[2]);
        item.put("missedConnection", h[3]);
        item.put("bus", h[4]);
        item.put("gateChange", h[5]);
        item.put("total", h[6]);
        return item;
    }

    /**
     * Per-turn hassle components in passenger-minutes. Terminal walk, wait, bus and gate change
     * belong to the turn itself; transfer walk and missed-connection cost belong to the inbound
     * turn (fromTurn) of each link. Arrays: walk, transferWalk, waitCost, missedConnection, bus,
     * gateChange, total.
     */
    public static Map<Integer, double[]> turnHassle(RunResult run) {
        ScoringConfig config = ScoringConfig.v1();
        Map<Integer, double[]> result = new LinkedHashMap<>();
        Map<Integer, RunResult.TurnResult> byId = new HashMap<>();
        for (RunResult.TurnResult turn : run.turns()) {
            byId.put(turn.turnId(), turn);
            result.put(turn.turnId(), new double[7]);
        }
        for (RunResult.TurnResult turn : run.turns()) {
            if (!RunResult.COMPLETED.equals(turn.status())) {
                continue;
            }
            double[] h = result.get(turn.turnId());
            double base = turn.remote()
                    ? Airport.REMOTE_WALK_METERS
                    : AIRPORT.gateToHome(AIRPORT.gate(turn.gate()), turn.homeHall());
            double arrive = base + (turn.international() ? config.borderHallMeters() : 0.0);
            double meters = turn.arrivingPax() * arrive + turn.departingPax() * base;
            h[0] = meters / Airport.WALK_METERS_PER_MINUTE * config.walkWeight();
            h[2] = turn.waitMin() * (turn.arrivingPax() + turn.departingPax()) * config.delayWeight();
            if (turn.remote()) {
                h[4] = (turn.arrivingPax() + turn.departingPax()) * config.busPenalty();
            }
        }
        for (RunResult.LinkOutcome link : run.links()) {
            double[] h = result.get(link.fromTurn());
            if (h == null) {
                continue;
            }
            if (link.missed()) {
                h[3] += link.pax() * config.missedConnectionPenalty();
            } else {
                h[1] += link.pax() * (link.distanceMeters() / Airport.WALK_METERS_PER_MINUTE) * config.walkWeight();
            }
        }
        for (RunResult.ReplanEntry entry : run.replans()) {
            for (RunResult.AssignmentChange change : entry.changes()) {
                if (change.from() != null && change.to() != null
                        && !change.from().equals(change.to()) && change.announced()) {
                    double[] h = result.get(change.turnId());
                    RunResult.TurnResult turn = byId.get(change.turnId());
                    if (h != null && turn != null) {
                        h[5] += turn.arrivingPax() * config.gateChangePenalty();
                    }
                }
            }
        }
        for (double[] h : result.values()) {
            h[6] = h[0] + h[1] + h[2] + h[3] + h[4] + h[5];
        }
        return result;
    }

    private static Map<String, Object> metricsMap(Metrics metrics) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("walkKm", metrics.walkKm());
        map.put("walkPassengerMinutes", metrics.walkPassengerMinutes());
        map.put("delayPassengerMinutes", metrics.delayPassengerMinutes());
        map.put("waitingPlanesMax", metrics.waitingPlanesMax());
        map.put("missedPassengers", metrics.missedPassengers());
        map.put("bussedPassengers", metrics.bussedPassengers());
        map.put("gateChanges", metrics.gateChanges());
        map.put("affectedPassengers", metrics.affectedPassengers());
        Map<String, Object> hassle = new LinkedHashMap<>();
        HassleComponents h = metrics.hassle();
        hassle.put("walk", h.walk());
        hassle.put("transferWalk", h.transferWalk());
        hassle.put("waitCost", h.waitCost());
        hassle.put("missedConnection", h.missedConnection());
        hassle.put("bus", h.bus());
        hassle.put("gateChange", h.gateChange());
        hassle.put("total", h.total());
        hassle.put("personDays", h.personDays());
        map.put("hassle", hassle);
        return map;
    }

    // ---- compare ----

    public Map<String, Object> compareData(String presetId, int seed, RunService.CompareRuns runs) {
        RunResult staticRun = runs.staticRun();
        RunResult greedyRun = runs.greedyRun();
        RunResult dpRun = runs.dpRun();

        Map<String, Object> summaries = new LinkedHashMap<>();
        summaries.put("static", summary(staticRun));
        summaries.put("greedy", summary(greedyRun));
        summaries.put("dp", summary(dpRun));

        double s = staticRun.metrics().hassle().total();
        double g = greedyRun.metrics().hassle().total();
        double d = dpRun.metrics().hassle().total();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("summaries", summaries);
        data.put("winner", winner(s, g, d));
        Map<String, Object> margins = new LinkedHashMap<>();
        margins.put("dpVsGreedyPct", pct(d, g));
        margins.put("dpVsStaticPct", pct(d, s));
        margins.put("greedyVsStaticPct", pct(g, s));
        data.put("margins", margins);
        data.put("moments", moments(presetId, seed, staticRun, greedyRun, dpRun));
        return data;
    }

    private static Map<String, Object> summary(RunResult result) {
        Map<String, Object> map = metricsMap(result.metrics());
        map.put("personDays", result.metrics().hassle().personDays());
        map.put("runMs", result.timings().runMs());
        return map;
    }

    private static double pct(double value, double base) {
        if (base == 0.0) {
            return value == 0.0 ? 0.0 : 0.0;
        }
        return (value - base) / base * 100.0;
    }

    private static String winner(double s, double g, double d) {
        Map<String, Double> totals = new LinkedHashMap<>();
        totals.put("static", s);
        totals.put("greedy", g);
        totals.put("dp", d);
        String bestKey = null;
        double best = Double.POSITIVE_INFINITY;
        double second = Double.POSITIVE_INFINITY;
        for (Map.Entry<String, Double> entry : totals.entrySet()) {
            double value = entry.getValue();
            if (value < best) {
                second = best;
                best = value;
                bestKey = entry.getKey();
            } else if (value < second) {
                second = value;
            }
        }
        double tolerance = Math.abs(best) * 0.005;
        if (second - best <= tolerance) {
            return "tie";
        }
        return bestKey;
    }

    public List<Map<String, Object>> moments(String presetId, int seed,
                                             RunResult staticRun, RunResult greedyRun, RunResult dpRun) {
        List<Map<String, Object>> moments = new ArrayList<>();
        GeneratedScenario generated = ScenarioGenerator.generate(presetId, seed);
        Scenario scenario = generated.scenario();
        Map<String, RunResult> runs = new LinkedHashMap<>();
        runs.put("static", staticRun);
        runs.put("greedy", greedyRun);
        runs.put("dp", dpRun);
        Map<String, Map<Integer, RunResult.TurnResult>> byStrategy = new LinkedHashMap<>();
        Map<String, Map<Integer, double[]>> hassleByStrategy = new LinkedHashMap<>();
        for (Map.Entry<String, RunResult> entry : runs.entrySet()) {
            Map<Integer, RunResult.TurnResult> turns = new LinkedHashMap<>();
            for (RunResult.TurnResult turn : entry.getValue().turns()) {
                turns.put(turn.turnId(), turn);
            }
            byStrategy.put(entry.getKey(), turns);
            hassleByStrategy.put(entry.getKey(), turnHassle(entry.getValue()));
        }

        // STORM_HIT: first completed turn made at least 30 minutes late inside a weather eligibility window.
        RunResult.TurnResult stormHit = null;
        for (RunResult.TurnResult turn : dpRun.turns()) {
            if (!RunResult.COMPLETED.equals(turn.status())) {
                continue;
            }
            if (turn.trueReadyAt() - turn.scheduledArr() < 30) {
                continue;
            }
            boolean weatherEligible = false;
            for (WeatherWindow window : scenario.weatherWindows()) {
                if (turn.scheduledArr() >= window.start() - 45 && turn.scheduledArr() <= window.end() + 30) {
                    weatherEligible = true;
                    break;
                }
            }
            if (!weatherEligible) {
                continue;
            }
            if (stormHit == null || turn.trueReadyAt() < stormHit.trueReadyAt()
                    || (turn.trueReadyAt() == stormHit.trueReadyAt() && turn.turnId() < stormHit.turnId())) {
                stormHit = turn;
            }
        }
        if (stormHit != null) {
            Map<String, Object> numbers = new LinkedHashMap<>();
            numbers.put("delayMinutes", stormHit.trueReadyAt() - stormHit.scheduledArr());
            numbers.put("scheduledArr", stormHit.scheduledArr());
            numbers.put("readyAt", stormHit.trueReadyAt());
            moments.add(moment("STORM_HIT", stormHit.turnId(), null,
                    stormHit.trueReadyAt(), numbers));
        }

        // BIGGEST_WAIT: longest wait under STATIC, with that turn's wait under each strategy.
        RunResult.TurnResult biggestWait = null;
        for (RunResult.TurnResult turn : staticRun.turns()) {
            if (!RunResult.COMPLETED.equals(turn.status()) || turn.waitMin() <= 0) {
                continue;
            }
            if (biggestWait == null || turn.waitMin() > biggestWait.waitMin()) {
                biggestWait = turn;
            }
        }
        if (biggestWait != null) {
            Map<String, Object> numbers = new LinkedHashMap<>();
            for (String strategy : List.of("static", "greedy", "dp")) {
                RunResult.TurnResult turn = byStrategy.get(strategy).get(biggestWait.turnId());
                numbers.put(strategy, turn == null || !RunResult.COMPLETED.equals(turn.status())
                        ? 0 : turn.waitMin());
            }
            moments.add(moment("BIGGEST_WAIT", biggestWait.turnId(), biggestWait.gate(),
                    biggestWait.dockAt(), numbers));
        }

        // MOST_CHANGES: most announced gate changes per strategy for GREEDY and DP.
        for (String strategy : List.of("greedy", "dp")) {
            RunResult run = runs.get(strategy);
            Map<Integer, Integer> counts = new LinkedHashMap<>();
            Map<Integer, Integer> lastTime = new LinkedHashMap<>();
            Map<Integer, String> lastTo = new LinkedHashMap<>();
            for (RunResult.ReplanEntry entry : run.replans()) {
                for (RunResult.AssignmentChange change : entry.changes()) {
                    if (change.from() != null && change.to() != null
                            && !change.from().equals(change.to()) && change.announced()) {
                        counts.merge(change.turnId(), 1, Integer::sum);
                        lastTime.put(change.turnId(), entry.time());
                        lastTo.put(change.turnId(), change.to());
                    }
                }
            }
            int bestTurn = -1;
            int bestCount = 0;
            for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
                if (entry.getValue() > bestCount) {
                    bestCount = entry.getValue();
                    bestTurn = entry.getKey();
                }
            }
            if (bestTurn >= 0) {
                Map<String, Object> numbers = new LinkedHashMap<>();
                numbers.put("strategy", strategy);
                numbers.put("changes", bestCount);
                moments.add(moment("MOST_CHANGES", bestTurn, lastTo.get(bestTurn),
                        lastTime.get(bestTurn), numbers));
            }
        }

        // BEST_SAVE: turn with the largest per-turn saving of DP over GREEDY.
        int bestSaveTurn = -1;
        double bestSave = 1e-6;
        double bestGreedyHassle = 0.0;
        double bestDpHassle = 0.0;
        for (Map.Entry<Integer, double[]> entry : hassleByStrategy.get("dp").entrySet()) {
            int turnId = entry.getKey();
            double greedyTotal = hassleByStrategy.get("greedy").get(turnId)[6];
            double dpTotal = entry.getValue()[6];
            RunResult.TurnResult greedyTurn = byStrategy.get("greedy").get(turnId);
            RunResult.TurnResult dpTurn = byStrategy.get("dp").get(turnId);
            if (greedyTurn == null || dpTurn == null
                    || !RunResult.COMPLETED.equals(greedyTurn.status())
                    || !RunResult.COMPLETED.equals(dpTurn.status())) {
                continue;
            }
            double saving = greedyTotal - dpTotal;
            if (saving > bestSave) {
                bestSave = saving;
                bestSaveTurn = turnId;
                bestGreedyHassle = greedyTotal;
                bestDpHassle = dpTotal;
            }
        }
        if (bestSaveTurn >= 0) {
            RunResult.TurnResult greedyTurn = byStrategy.get("greedy").get(bestSaveTurn);
            RunResult.TurnResult dpTurn = byStrategy.get("dp").get(bestSaveTurn);
            Map<String, Object> numbers = new LinkedHashMap<>();
            numbers.put("greedyGate", greedyTurn.gate());
            numbers.put("dpGate", dpTurn.gate());
            numbers.put("greedyHassle", bestGreedyHassle);
            numbers.put("dpHassle", bestDpHassle);
            numbers.put("savingPassengerMinutes", bestSave);
            moments.add(moment("BEST_SAVE", bestSaveTurn, dpTurn.gate(), dpTurn.trueReadyAt(), numbers));
        }

        // CHAIN_REACTION: largest missed connection among the three runs.
        RunResult.LinkOutcome missedLink = null;
        String missedStrategy = null;
        RunResult.TurnResult missedFrom = null;
        int missedAt = 0;
        for (String strategy : List.of("static", "greedy", "dp")) {
            RunResult run = runs.get(strategy);
            Map<Integer, RunResult.TurnResult> turnMap = byStrategy.get(strategy);
            for (RunResult.LinkOutcome link : run.links()) {
                if (!link.missed()) {
                    continue;
                }
                boolean better = missedLink == null
                        || link.pax() > missedLink.pax()
                        || (link.pax() == missedLink.pax()
                        && (link.fromTurn() < missedLink.fromTurn()
                        || (link.fromTurn() == missedLink.fromTurn() && link.toTurn() < missedLink.toTurn())));
                if (better) {
                    missedLink = link;
                    missedStrategy = strategy;
                    missedFrom = turnMap.get(link.fromTurn());
                    RunResult.TurnResult to = turnMap.get(link.toTurn());
                    missedAt = to == null ? 0 : to.pushAt();
                }
            }
        }
        if (missedLink != null) {
            Map<String, Object> numbers = new LinkedHashMap<>();
            numbers.put("fromTurn", missedLink.fromTurn());
            numbers.put("toTurn", missedLink.toTurn());
            numbers.put("pax", missedLink.pax());
            numbers.put("strategy", missedStrategy);
            numbers.put("walkM", missedLink.distanceMeters());
            moments.add(moment("CHAIN_REACTION", missedLink.fromTurn(),
                    missedFrom == null ? null : missedFrom.gate(), missedAt, numbers));
        }

        // OUTAGE: first outage that caused at least one turn to move away from its gate.
        List<GateOutage> outages = new ArrayList<>(scenario.gateOutages());
        outages.sort(Comparator.comparingInt(GateOutage::start)
                .thenComparingInt(GateOutage::announcedAt).thenComparing(GateOutage::gateId));
        for (GateOutage outage : outages) {
            Set<Integer> moved = new java.util.TreeSet<>();
            for (String strategy : List.of("static", "greedy", "dp")) {
                for (RunResult.ReplanEntry entry : runs.get(strategy).replans()) {
                    boolean outageReason = entry.reasons().contains("outage:" + outage.gateId())
                            || entry.reasons().contains("outage-start:" + outage.gateId());
                    if (!outageReason) {
                        continue;
                    }
                    for (RunResult.AssignmentChange change : entry.changes()) {
                        if (outage.gateId().equals(change.from()) && change.to() != null
                                && !outage.gateId().equals(change.to())) {
                            moved.add(change.turnId());
                        }
                    }
                }
            }
            if (moved.isEmpty()) {
                continue;
            }
            List<Integer> movedIds = new ArrayList<>(moved);
            Map<String, Object> numbers = new LinkedHashMap<>();
            numbers.put("start", outage.start());
            numbers.put("end", outage.end());
            numbers.put("announcedAt", outage.announcedAt());
            numbers.put("movedCount", movedIds.size());
            numbers.put("movedTurnIds", movedIds);
            moments.add(moment("OUTAGE", movedIds.get(0), outage.gateId(), outage.start(), numbers));
            break;
        }
        return moments;
    }

    private static Map<String, Object> moment(String kind, Integer turnId, String gate,
                                              int atMinute, Map<String, Object> numbers) {
        Map<String, Object> moment = new LinkedHashMap<>();
        moment.put("kind", kind);
        moment.put("titleKey", MOMENT_TITLES.get(kind));
        if (turnId != null) {
            moment.put("turnId", turnId);
        }
        if (gate != null) {
            moment.put("gate", gate);
        }
        moment.put("atMinute", atMinute);
        moment.put("numbers", numbers);
        return moment;
    }
}
