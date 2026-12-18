package com.gateexpectations.cli;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import com.gateexpectations.layout.Hall;
import com.gateexpectations.scenario.GeneratedScenario;
import com.gateexpectations.scenario.Preset;
import com.gateexpectations.scenario.Presets;
import com.gateexpectations.scenario.Scenario;
import com.gateexpectations.scenario.ScenarioGenerator;
import com.gateexpectations.scenario.ScenarioStats;
import com.gateexpectations.sim.Metrics;
import com.gateexpectations.sim.ReplayLog;
import com.gateexpectations.sim.RunResult;
import com.gateexpectations.sim.Simulator;
import com.gateexpectations.strategy.DpStrategy;
import com.gateexpectations.strategy.GreedyStrategy;
import com.gateexpectations.strategy.StaticStrategy;
import com.gateexpectations.strategy.Strategy;
import com.gateexpectations.web.GateServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

/** Command-line entry point: show-airport, scenario-info and selfcheck. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        int exitCode;
        try {
            exitCode = run(args);
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            System.err.println("error: " + message.replace('\n', ' ').replace('\r', ' '));
            exitCode = 1;
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args) {
        if (args.length == 0) {
            throw new IllegalArgumentException("missing command (use: show-airport | scenario-info | run | compare | replay | selfcheck | serve)");
        }
        switch (args[0]) {
            case "show-airport":
                if (args.length != 1) {
                    throw new IllegalArgumentException("show-airport takes no arguments");
                }
                showAirport();
                return 0;
            case "scenario-info":
                scenarioInfo(args);
                return 0;
            case "run":
                runCommand(args);
                return 0;
            case "compare":
                compareCommand(args);
                return 0;
            case "replay":
                replayCommand(args);
                return 0;
            case "selfcheck":
                return selfcheck(args);
            case "serve":
                serve(args);
                return 0;
            default:
                throw new IllegalArgumentException("unknown command: " + args[0]
                        + " (use: show-airport | scenario-info | run | compare | replay | selfcheck | serve)");
        }
    }

    private static void showAirport() {
        Airport airport = Airport.standard();
        System.out.println("Gates (" + airport.gates().size() + "):");
        System.out.printf(Locale.ROOT, "%-4s %-7s %-5s %4s %-8s %-6s %7s %7s%n",
                "id", "hall", "pier", "pos", "size", "intl", "x", "y");
        for (Gate gate : airport.gates()) {
            System.out.printf(Locale.ROOT, "%-4s %-7s %-5s %4d %-8s %-6s %7.1f %7.1f%n",
                    gate.id(), gate.hall(), gate.pier(), gate.pos(), gate.sizeClass(),
                    gate.internationalCapable() ? "yes" : "no", airport.x(gate), airport.y(gate));
        }
        Gate a1 = airport.gate("A1");
        Gate a2 = airport.gate("A2");
        Gate a5 = airport.gate("A5");
        Gate b1 = airport.gate("B1");
        Gate b2 = airport.gate("B2");
        Gate c1 = airport.gate("C1");
        System.out.println("Hand-vector distances:");
        printDistance("A1->A2", airport.gateToGate(a1, a2));
        printDistance("A1->A5", airport.gateToGate(a1, a5));
        printDistance("A1->B1", airport.gateToGate(a1, b1));
        printDistance("B1->C1", airport.gateToGate(b1, c1));
        printDistance("gateToHome(C1, HALL_A)", airport.gateToHome(c1, Hall.HALL_A));
        printDistance("gateToHome(B2, HALL_A)", airport.gateToHome(b2, Hall.HALL_A));
        printDistance("gateToHome(A1, HALL_A)", airport.gateToHome(a1, Hall.HALL_A));
        System.out.printf(Locale.ROOT,
                "REMOTE: walk %d m (%.2f min) + bus %d min = %.2f min%n",
                Airport.REMOTE_WALK_METERS, Airport.walkMinutes(Airport.REMOTE_WALK_METERS),
                Airport.REMOTE_BUS_MINUTES, Airport.walkMinutes(Airport.REMOTE_WALK_METERS) + Airport.REMOTE_BUS_MINUTES);
    }

    private static void printDistance(String label, int meters) {
        System.out.printf(Locale.ROOT, "%-28s %4d m  (%.2f min walking)%n", label + ":", meters, Airport.walkMinutes(meters));
    }

    private static void scenarioInfo(String[] args) {
        String presetId = null;
        Integer seed = null;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if ("--preset".equals(arg)) {
                if (presetId != null) {
                    throw new IllegalArgumentException("duplicate option: --preset");
                }
                presetId = optionValue(args, i);
                i++;
            } else if ("--seed".equals(arg)) {
                if (seed != null) {
                    throw new IllegalArgumentException("duplicate option: --seed");
                }
                seed = parseSeed(optionValue(args, i));
                i++;
            } else {
                throw new IllegalArgumentException("unknown option for scenario-info: " + arg);
            }
        }
        if (presetId == null) {
            throw new IllegalArgumentException("scenario-info requires --preset P [--seed S]");
        }
        Preset preset = Presets.require(presetId);
        int chosenSeed = seed == null ? preset.defaultSeed() : seed;
        GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), chosenSeed);
        printScenarioInfo(generated);
    }

    private static String optionValue(String[] args, int index) {
        if (index + 1 >= args.length || args[index + 1].startsWith("--")) {
            throw new IllegalArgumentException("missing value for " + args[index]);
        }
        return args[index + 1];
    }

    private static int parseSeed(String value) {
        int seed;
        try {
            seed = Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--seed must be an integer in 0..999999");
        }
        if (seed < ScenarioGenerator.MIN_SEED || seed > ScenarioGenerator.MAX_SEED) {
            throw new IllegalArgumentException("--seed must be an integer in 0..999999");
        }
        return seed;
    }

    private static void printScenarioInfo(GeneratedScenario generated) {
        Scenario scenario = generated.scenario();
        ScenarioStats stats = ScenarioStats.of(scenario, generated.truth());
        System.out.printf(Locale.ROOT, "Scenario: %s (%s), seed %d%n",
                scenario.presetId(), scenario.presetName(), scenario.seed());
        row("turns", String.valueOf(stats.turns()));
        row("international share", String.format(Locale.ROOT, "%.1f%%", stats.internationalShare() * 100.0));
        row("passengers", String.format(Locale.ROOT, "%,d total (arriving %,d, departing %,d)",
                stats.arrivingPassengers() + stats.departingPassengers(),
                stats.arrivingPassengers(), stats.departingPassengers()));
        row("mean load factor", String.format(Locale.ROOT, "%.2f", stats.meanLoadFactor()));
        row("transfer links", String.valueOf(stats.transferLinks()));
        row("transfer passengers", String.format(Locale.ROOT, "%,d", stats.transferPassengers()));
        row("mean lateness (min)", String.format(Locale.ROOT, "%.1f", stats.meanLateness()));
        row("median lateness (min)", String.format(Locale.ROOT, "%.1f", stats.medianLateness()));
        row("95th percentile lateness (min)", String.format(Locale.ROOT, "%.1f", stats.p95Lateness()));
        row("flights later than 15 min", String.valueOf(stats.laterThan15()));
        row("storm/fog affected flights", String.valueOf(stats.weatherAffected()));
        row("gate outages", String.valueOf(stats.outages()));
        row("aircraft swaps", String.valueOf(stats.swaps()));
        row("cancellations", String.valueOf(stats.cancellations()));
        row("peak aircraft on ground (scheduled)", String.valueOf(stats.scheduledPeak()));
        row("peak aircraft on ground (true ready->pushback)", String.valueOf(stats.truePeak()));
        row("overlapping pairs if nobody re-plans", String.valueOf(stats.scheduledOverlapPairs()));
    }

    private static void row(String label, String value) {
        System.out.printf(Locale.ROOT, "%-46s %s%n", label, value);
    }

    private static void runCommand(String[] args) {
        String presetId = null;
        String strategyId = null;
        Integer seed = null;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if ("--preset".equals(arg)) {
                if (presetId != null) {
                    throw new IllegalArgumentException("duplicate option: --preset");
                }
                presetId = optionValue(args, i);
                i++;
            } else if ("--seed".equals(arg)) {
                if (seed != null) {
                    throw new IllegalArgumentException("duplicate option: --seed");
                }
                seed = parseSeed(optionValue(args, i));
                i++;
            } else if ("--strategy".equals(arg)) {
                if (strategyId != null) {
                    throw new IllegalArgumentException("duplicate option: --strategy");
                }
                strategyId = optionValue(args, i);
                i++;
            } else {
                throw new IllegalArgumentException("unknown option for run: " + arg);
            }
        }
        if (presetId == null || strategyId == null) {
            throw new IllegalArgumentException("run requires --preset P --strategy static|greedy|dp|all [--seed S]");
        }
        if (!"all".equals(strategyId) && !isStrategy(strategyId)) {
            throw new IllegalArgumentException("unknown strategy: " + strategyId + " (use static|greedy|dp|all)");
        }
        Preset preset = Presets.require(presetId);
        int chosenSeed = seed == null ? preset.defaultSeed() : seed;
        GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), chosenSeed);
        List<String> ids = "all".equals(strategyId)
                ? List.of(StaticStrategy.ID, GreedyStrategy.ID, DpStrategy.ID)
                : List.of(strategyId);
        System.out.printf(Locale.ROOT, "Scenario: %s (%s), seed %d%n",
                generated.scenario().presetId(), generated.scenario().presetName(), chosenSeed);
        System.out.printf(Locale.ROOT, "%-8s %9s %9s %8s %8s %8s %14s %11s %8s%n",
                "strategy", "walk_km", "delay_h", "missed", "bussed", "changes", "hassle_total", "person_days", "run_ms");
        for (String id : ids) {
            RunResult result = Simulator.run(generated, strategy(id));
            Metrics m = result.metrics();
            System.out.printf(Locale.ROOT, "%-8s %9.2f %9.2f %8d %8d %8d %14.2f %11.4f %8d%n",
                    id, m.walkKm(), m.delayPassengerMinutes() / 60.0, m.missedPassengers(),
                    m.bussedPassengers(), m.gateChanges(), m.hassle().total(),
                    m.hassle().personDays(), result.timings().runMs());
        }
    }

    private static void compareCommand(String[] args) {
        String presetId = null;
        Integer seed = null;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if ("--preset".equals(arg)) {
                if (presetId != null) {
                    throw new IllegalArgumentException("duplicate option: --preset");
                }
                presetId = optionValue(args, i);
                i++;
            } else if ("--seed".equals(arg)) {
                if (seed != null) {
                    throw new IllegalArgumentException("duplicate option: --seed");
                }
                seed = parseSeed(optionValue(args, i));
                i++;
            } else {
                throw new IllegalArgumentException("unknown option for compare: " + arg);
            }
        }
        if (presetId == null) {
            throw new IllegalArgumentException("compare requires --preset P [--seed S]");
        }
        Preset preset = Presets.require(presetId);
        int chosenSeed = seed == null ? preset.defaultSeed() : seed;
        GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), chosenSeed);
        RunResult staticResult = Simulator.run(generated, strategy(StaticStrategy.ID));
        RunResult greedyResult = Simulator.run(generated, strategy(GreedyStrategy.ID));
        RunResult dpResult = Simulator.run(generated, strategy(DpStrategy.ID));
        System.out.printf(Locale.ROOT, "Scenario: %s (%s), seed %d%n",
                generated.scenario().presetId(), generated.scenario().presetName(), chosenSeed);
        System.out.printf(Locale.ROOT, "%-16s %12s %12s %12s %14s %14s%n",
                "component", "static", "greedy", "dp", "greedy-static", "dp-greedy");
        var s = staticResult.metrics().hassle();
        var g = greedyResult.metrics().hassle();
        var d = dpResult.metrics().hassle();
        printCompareRow("walk", s.walk(), g.walk(), d.walk());
        printCompareRow("transferWalk", s.transferWalk(), g.transferWalk(), d.transferWalk());
        printCompareRow("wait", s.waitCost(), g.waitCost(), d.waitCost());
        printCompareRow("missedConnection", s.missedConnection(), g.missedConnection(), d.missedConnection());
        printCompareRow("bus", s.bus(), g.bus(), d.bus());
        printCompareRow("gateChange", s.gateChange(), g.gateChange(), d.gateChange());
        printCompareRow("total", s.total(), g.total(), d.total());
        System.out.printf(Locale.ROOT, "%-16s %12.4f %12.4f %12.4f %14.4f %14.4f%n",
                "personDays", s.personDays(), g.personDays(), d.personDays(),
                g.personDays() - s.personDays(), d.personDays() - g.personDays());
    }

    private static void printCompareRow(String label, double s, double g, double d) {
        System.out.printf(Locale.ROOT, "%-16s %12.2f %12.2f %12.2f %14.2f %14.2f%n",
                label, s, g, d, g - s, d - g);
    }

    private static void replayCommand(String[] args) {
        String presetId = null;
        String strategyId = null;
        Integer seed = null;
        int lines = 40;
        boolean linesSet = false;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if ("--preset".equals(arg)) {
                if (presetId != null) {
                    throw new IllegalArgumentException("duplicate option: --preset");
                }
                presetId = optionValue(args, i);
                i++;
            } else if ("--seed".equals(arg)) {
                if (seed != null) {
                    throw new IllegalArgumentException("duplicate option: --seed");
                }
                seed = parseSeed(optionValue(args, i));
                i++;
            } else if ("--strategy".equals(arg)) {
                if (strategyId != null) {
                    throw new IllegalArgumentException("duplicate option: --strategy");
                }
                strategyId = optionValue(args, i);
                i++;
            } else if ("--lines".equals(arg)) {
                if (linesSet) {
                    throw new IllegalArgumentException("duplicate option: --lines");
                }
                String value = optionValue(args, i);
                try {
                    lines = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("--lines must be a positive integer");
                }
                if (lines <= 0) {
                    throw new IllegalArgumentException("--lines must be a positive integer");
                }
                linesSet = true;
                i++;
            } else {
                throw new IllegalArgumentException("unknown option for replay: " + arg);
            }
        }
        if (presetId == null || strategyId == null) {
            throw new IllegalArgumentException("replay requires --preset P --strategy static|greedy|dp [--seed S] [--lines N]");
        }
        if (!isStrategy(strategyId)) {
            throw new IllegalArgumentException("unknown strategy: " + strategyId + " (use static|greedy|dp)");
        }
        Preset preset = Presets.require(presetId);
        int chosenSeed = seed == null ? preset.defaultSeed() : seed;
        GeneratedScenario generated = ScenarioGenerator.generate(preset.id(), chosenSeed);
        RunResult result = Simulator.run(generated, strategy(strategyId));
        List<String> all = ReplayLog.lines(result, generated.scenario());
        int shown = Math.min(lines, all.size());
        for (int i = 0; i < shown; i++) {
            System.out.println(all.get(i));
        }
        if (all.size() > shown) {
            System.out.printf(Locale.ROOT, "... (%d of %d lines shown; use --lines to see more)%n", shown, all.size());
        }
    }

    private static boolean isStrategy(String id) {
        return StaticStrategy.ID.equals(id) || GreedyStrategy.ID.equals(id) || DpStrategy.ID.equals(id);
    }

    private static Strategy strategy(String id) {
        return switch (id) {
            case StaticStrategy.ID -> new StaticStrategy();
            case GreedyStrategy.ID -> new GreedyStrategy();
            case DpStrategy.ID -> new DpStrategy();
            default -> throw new IllegalArgumentException("unknown strategy: " + id);
        };
    }

    private static int selfcheck(String[] args) {
        boolean quick = false;
        boolean http = false;
        for (int i = 1; i < args.length; i++) {
            if ("--quick".equals(args[i])) {
                quick = true;
            } else if ("--http".equals(args[i])) {
                http = true;
            } else {
                throw new IllegalArgumentException("unknown option for selfcheck: " + args[i]);
            }
        }
        if (http) {
            return HttpSelfcheck.run() == 0 ? 0 : 1;
        }
        return Selfcheck.run(quick) == 0 ? 0 : 1;
    }

    private static void serve(String[] args) {
        int port = 8080;
        String host = "127.0.0.1";
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if ("--port".equals(arg)) {
                String value = optionValue(args, i++);
                try {
                    port = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("--port must be an integer in 0..65535");
                }
                if (port < 0 || port > 65535) {
                    throw new IllegalArgumentException("--port must be an integer in 0..65535");
                }
            } else if ("--host".equals(arg)) {
                host = optionValue(args, i++);
                if (host.isBlank()) {
                    throw new IllegalArgumentException("--host must not be blank");
                }
            } else {
                throw new IllegalArgumentException("unknown option for serve: " + arg);
            }
        }
        GateServer.Handle handle = GateServer.start(port, host);
        System.out.println("Gate Expectations server: http://" + host + ":" + handle.port() + "/");
        System.out.flush();
        CountDownLatch latch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            handle.stop();
            latch.countDown();
        }));
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
