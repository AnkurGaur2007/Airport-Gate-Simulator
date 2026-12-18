package com.gateexpectations.sim;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import com.gateexpectations.model.AircraftType;
import com.gateexpectations.model.SizeClass;
import com.gateexpectations.scenario.AircraftSwap;
import com.gateexpectations.scenario.Cancellation;
import com.gateexpectations.scenario.EtaUpdate;
import com.gateexpectations.scenario.GateOutage;
import com.gateexpectations.scenario.GeneratedScenario;
import com.gateexpectations.scenario.Link;
import com.gateexpectations.scenario.Scenario;
import com.gateexpectations.scenario.ScenarioTruth;
import com.gateexpectations.scenario.Turn;
import com.gateexpectations.score.HassleComponents;
import com.gateexpectations.score.ScoringConfig;
import com.gateexpectations.strategy.Assignment;
import com.gateexpectations.strategy.CompletedView;
import com.gateexpectations.strategy.DiagnosticStrategy;
import com.gateexpectations.strategy.DockedView;
import com.gateexpectations.strategy.LinkView;
import com.gateexpectations.strategy.PlanDiagnostics;
import com.gateexpectations.strategy.Strategy;
import com.gateexpectations.strategy.StrategyView;
import com.gateexpectations.strategy.TurnView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Deterministic minute simulator (minutes 0..1800) for one scenario and one strategy. */
public final class Simulator {
    private static final int LAST_MINUTE = 1800;

    private Simulator() {
    }

    public static RunResult run(GeneratedScenario generated, Strategy strategy) {
        return run(generated.scenario(), generated.truth(), Airport.standard(), strategy);
    }

    public static RunResult run(Scenario scenario, ScenarioTruth truth, Airport airport, Strategy strategy) {
        Objects.requireNonNull(scenario, "scenario");
        Objects.requireNonNull(truth, "truth");
        Objects.requireNonNull(airport, "airport");
        Objects.requireNonNull(strategy, "strategy");
        long startNanos = System.nanoTime();
        ScoringConfig config = ScoringConfig.v1();

        Map<Integer, TurnState> states = new LinkedHashMap<>();
        for (Turn turn : scenario.turns()) {
            states.put(turn.id(), new TurnState(turn));
        }
        Map<Integer, AircraftSwap> swapsByTurn = new HashMap<>();
        for (AircraftSwap swap : scenario.aircraftSwaps()) {
            swapsByTurn.put(swap.turnId(), swap);
        }
        List<EtaUpdate> etaUpdates = new ArrayList<>(scenario.etaUpdates());
        etaUpdates.sort(Comparator.comparingInt(EtaUpdate::knownAt)
                .thenComparingInt(EtaUpdate::turnId).thenComparingInt(EtaUpdate::sequence));
        List<AircraftSwap> swaps = new ArrayList<>(scenario.aircraftSwaps());
        swaps.sort(Comparator.comparingInt(AircraftSwap::announcedAt).thenComparingInt(AircraftSwap::turnId));
        List<Cancellation> cancellations = new ArrayList<>(scenario.cancellations());
        cancellations.sort(Comparator.comparingInt(Cancellation::announcedAt).thenComparingInt(Cancellation::turnId));
        List<GateOutage> outages = new ArrayList<>(scenario.gateOutages());
        outages.sort(Comparator.comparing(GateOutage::gateId).thenComparingInt(GateOutage::start)
                .thenComparingInt(GateOutage::end));

        Map<Integer, String> assignments = new LinkedHashMap<>();
        Map<Integer, Integer> knownEta = new HashMap<>();
        Map<String, Integer> gateBusyUntil = new LinkedHashMap<>();
        for (Gate gate : airport.gates()) {
            gateBusyUntil.put(gate.id(), 0);
        }
        Map<String, Integer> dockedByGate = new LinkedHashMap<>();
        List<TurnState> waiting = new ArrayList<>();
        List<TurnState> docked = new ArrayList<>();
        List<RunResult.ReplanEntry> replans = new ArrayList<>();
        List<String> dirtyReasons = new ArrayList<>();
        dirtyReasons.add("initial");
        List<RunResult.AssignmentChange> pendingCancellationChanges = new ArrayList<>();

        for (int now = 0; now <= LAST_MINUTE; now++) {
            // 1. Reveal information due now.
            for (EtaUpdate update : etaUpdates) {
                if (update.knownAt() == now) {
                    TurnState state = states.get(update.turnId());
                    if (state != null && state.isUnlockedActive()) {
                        knownEta.put(update.turnId(), update.eta());
                        addReason(dirtyReasons, "eta:" + update.turnId());
                    }
                }
            }
            for (AircraftSwap swap : swaps) {
                if (swap.announcedAt() == now) {
                    TurnState state = states.get(swap.turnId());
                    if (state != null && state.isUnlockedActive()) {
                        addReason(dirtyReasons, "swap:" + swap.turnId());
                    }
                }
            }
            for (Cancellation cancellation : cancellations) {
                if (cancellation.announcedAt() == now) {
                    TurnState state = states.get(cancellation.turnId());
                    if (state != null && state.isActive()) {
                        String oldGate = assignments.get(state.turn.id());
                        boolean announced = oldGate != null
                                && plannedReady(state.turn, knownEta) <= now + config.gateChangeAnnouncedMinutes();
                        if ("LOCKED".equals(state.status)) {
                            docked.remove(state);
                            if (state.gate != null && !state.remote) {
                                dockedByGate.remove(state.gate, state.turn.id());
                                gateBusyUntil.put(state.gate, now);
                            }
                        }
                        waiting.remove(state);
                        state.status = "CANCELLED";
                        state.gate = null;
                        state.remote = false;
                        state.forcedRemote = false;
                        state.dockAt = -1;
                        state.pushAt = -1;
                        state.waitMin = 0;
                        assignments.remove(state.turn.id());
                        if (oldGate != null) {
                            pendingCancellationChanges.add(
                                    new RunResult.AssignmentChange(state.turn.id(), oldGate, null, announced));
                        }
                        addReason(dirtyReasons, "cancel:" + state.turn.id());
                    }
                }
            }
            for (GateOutage outage : outages) {
                if (outage.announcedAt() == now && anyUnlockedAssignedTo(states, assignments, outage.gateId())) {
                    addReason(dirtyReasons, "outage:" + outage.gateId());
                }
                if (outage.start() == now && anyUnlockedAssignedTo(states, assignments, outage.gateId())) {
                    addReason(dirtyReasons, "outage-start:" + outage.gateId());
                }
                if (outage.end() == now && anyUnlockedActive(states)) {
                    addReason(dirtyReasons, "outage-end:" + outage.gateId());
                }
            }

            // 2. Turns ready for a gate become WAITING.
            for (TurnState state : states.values()) {
                if ("ACTIVE".equals(state.status) && truth.readyForGate(state.turn) <= now) {
                    state.status = "WAITING";
                    waiting.add(state);
                }
            }

            // 3. Re-plan once when dirty or a waiting turn has no usable assignment.
            Set<String> closedNow = closedOrAnnouncedClosed(scenario, now);
            List<Integer> unassignedWaiting = new ArrayList<>();
            for (TurnState state : waiting) {
                if (!hasUsableAssignment(state, assignments, airport, closedNow)) {
                    unassignedWaiting.add(state.turn.id());
                }
            }
            if (!dirtyReasons.isEmpty() || !unassignedWaiting.isEmpty()) {
                for (int id : unassignedWaiting) {
                    addReason(dirtyReasons, "waiting:" + id);
                }
                StrategyView view = buildView(scenario, airport, config, now, states, assignments,
                        knownEta, swapsByTurn, waiting, docked, closedNow);
                Map<Integer, Assignment> planned = strategy.plan(view);
                if (planned == null) {
                    throw new IllegalStateException("strategy returned null plan");
                }
                List<RunResult.AssignmentChange> changes = new ArrayList<>();
                List<TurnState> unlocked = new ArrayList<>();
                for (TurnState state : states.values()) {
                    if (state.isUnlockedActive()) {
                        unlocked.add(state);
                    }
                }
                unlocked.sort(Comparator.comparingInt(s -> s.turn.id()));
                for (TurnState state : unlocked) {
                    Assignment assignment = planned.get(state.turn.id());
                    if (assignment == null) {
                        continue;
                    }
                    String newGate = assignment.gateId();
                    if (!Airport.REMOTE_ID.equals(newGate)) {
                        airport.gate(newGate);
                    }
                    String oldGate = assignments.get(state.turn.id());
                    if (!Objects.equals(oldGate, newGate)) {
                        boolean announced = oldGate != null
                                && plannedReady(state.turn, knownEta) <= now + config.gateChangeAnnouncedMinutes();
                        changes.add(new RunResult.AssignmentChange(state.turn.id(), oldGate, newGate, announced));
                        assignments.put(state.turn.id(), newGate);
                    }
                }
                changes.addAll(pendingCancellationChanges);
                replans.add(new RunResult.ReplanEntry(now, List.copyOf(dirtyReasons), List.copyOf(changes)));
                dirtyReasons.clear();
                pendingCancellationChanges.clear();
            }

            // 4. Dock waiting turns ordered by (readyForGate, id).
            List<TurnState> waitingOrder = new ArrayList<>(waiting);
            waitingOrder.sort(Comparator.comparingInt((TurnState s) -> truth.readyForGate(s.turn))
                    .thenComparingInt(s -> s.turn.id()));
            for (TurnState state : waitingOrder) {
                if (!"WAITING".equals(state.status)) {
                    continue;
                }
                int readyAt = truth.readyForGate(state.turn);
                int waited = now - readyAt;
                String assigned = assignments.get(state.turn.id());
                if (Airport.REMOTE_ID.equals(assigned)) {
                    dockRemote(state, now, readyAt, truth, scenario, docked);
                    waiting.remove(state);
                    continue;
                }
                boolean usable = assigned != null && isUsableGate(assigned, state.turn, airport, closedNow);
                if (usable) {
                    int busyUntil = gateBusyUntil.getOrDefault(assigned, 0);
                    boolean free = !dockedByGate.containsKey(assigned) && now >= busyUntil;
                    if (free) {
                        dockContact(state, assigned, now, readyAt, truth, scenario, gateBusyUntil, dockedByGate, docked);
                        waiting.remove(state);
                        continue;
                    }
                }
                if (waited >= config.maxHoldMinutes()) {
                    dockRemote(state, now, readyAt, truth, scenario, docked);
                    state.forcedRemote = true;
                    waiting.remove(state);
                }
            }

            // 5. Pushback for docked turns at pushAt.
            List<TurnState> pushing = new ArrayList<>();
            for (TurnState state : docked) {
                if (state.pushAt <= now) {
                    pushing.add(state);
                }
            }
            pushing.sort(Comparator.comparingInt(s -> s.turn.id()));
            for (TurnState state : pushing) {
                state.status = "COMPLETED";
                docked.remove(state);
                if (!state.remote && state.gate != null) {
                    dockedByGate.remove(state.gate, state.turn.id());
                }
            }

            // 6. Bookkeeping: stop when nobody is left.
            if (!anyActive(states)) {
                break;
            }
        }
        for (TurnState state : states.values()) {
            if (state.isActive()) {
                throw new IllegalStateException("turn " + state.turn.id() + " unfinished after " + LAST_MINUTE);
            }
        }

        List<RunResult.TurnResult> turnResults = new ArrayList<>();
        List<TurnState> orderedStates = new ArrayList<>(states.values());
        orderedStates.sort(Comparator.comparingInt(s -> s.turn.id()));
        for (TurnState state : orderedStates) {
            Turn turn = state.turn;
            int trueReady = truth.readyForGate(turn);
            int trueTurn = truth.trueTurn(turn);
            int clearance = turn.type().clearanceMinutes();
            if ("CANCELLED".equals(state.status)) {
                turnResults.add(new RunResult.TurnResult(turn.id(), turn.type(), turn.sizeClass(),
                        turn.international(), turn.homeHall(), turn.scheduledArr(), turn.scheduledDep(),
                        trueReady, -1, -1, 0, null, false, false, RunResult.CANCELLED,
                        turn.arrivingPax(), turn.departingPax(), trueTurn, clearance));
            } else {
                turnResults.add(new RunResult.TurnResult(turn.id(), turn.type(), turn.sizeClass(),
                        turn.international(), turn.homeHall(), turn.scheduledArr(), turn.scheduledDep(),
                        trueReady, state.dockAt, state.pushAt, state.waitMin, state.gate,
                        state.remote, state.forcedRemote, RunResult.COMPLETED,
                        turn.arrivingPax(), turn.departingPax(), trueTurn, clearance));
            }
        }
        Map<Integer, RunResult.TurnResult> byId = new HashMap<>();
        for (RunResult.TurnResult result : turnResults) {
            byId.put(result.turnId(), result);
        }

        List<RunResult.LinkOutcome> linkOutcomes = new ArrayList<>();
        for (Link link : scenario.links()) {
            RunResult.TurnResult from = byId.get(link.fromTurn());
            RunResult.TurnResult to = byId.get(link.toTurn());
            if (from == null || to == null
                    || !RunResult.COMPLETED.equals(from.status())
                    || !RunResult.COMPLETED.equals(to.status())) {
                continue;
            }
            double distance = (from.remote() || to.remote())
                    ? Airport.REMOTE_WALK_METERS
                    : airport.gateToGate(airport.gate(from.gate()), airport.gate(to.gate()));
            double walkMinutes = distance / Airport.WALK_METERS_PER_MINUTE;
            int available = to.pushAt() - from.dockAt() - config.deplaneMinutes();
            double required = walkMinutes + config.minConnectionBufferMinutes();
            boolean missed = available < required;
            linkOutcomes.add(new RunResult.LinkOutcome(link.fromTurn(), link.toTurn(), link.pax(),
                    missed, walkMinutes, distance));
        }

        Map<String, Integer> occupancy = new LinkedHashMap<>();
        for (Gate gate : airport.gates()) {
            occupancy.put(gate.id(), 0);
        }
        occupancy.put(Airport.REMOTE_ID, 0);
        for (RunResult.TurnResult result : turnResults) {
            if (RunResult.COMPLETED.equals(result.status())) {
                occupancy.merge(result.gate(), result.pushAt() - result.dockAt(), Integer::sum);
            }
        }

        Metrics metrics = computeMetrics(turnResults, linkOutcomes, replans, config, airport);
        PlanDiagnostics diagnostics = strategy instanceof DiagnosticStrategy ds
                ? ds.diagnostics() : PlanDiagnostics.ZERO;
        long runMs = (System.nanoTime() - startNanos) / 1_000_000L;
        return new RunResult(scenario.presetId(), scenario.presetName(), scenario.seed(), strategy.id(),
                config.version(), turnResults, linkOutcomes, replans, occupancy, metrics,
                new RunResult.Timings(runMs, diagnostics.windowsExact(), diagnostics.windowsShrunk(),
                        diagnostics.statesExplored()));
    }

    private static StrategyView buildView(Scenario scenario, Airport airport, ScoringConfig config, int now,
                                          Map<Integer, TurnState> states, Map<Integer, String> assignments,
                                          Map<Integer, Integer> knownEta, Map<Integer, AircraftSwap> swapsByTurn,
                                          List<TurnState> waiting, List<TurnState> docked, Set<String> closedNow) {
        List<TurnView> unlockedTurns = new ArrayList<>();
        List<DockedView> dockedViews = new ArrayList<>();
        List<CompletedView> completedViews = new ArrayList<>();
        Map<Integer, String> currentAssignments = new LinkedHashMap<>();
        Set<Integer> announced = new LinkedHashSet<>();
        for (TurnState state : states.values()) {
            Turn turn = state.turn;
            if (state.isUnlockedActive()) {
                Known known = knownAttributes(turn, swapsByTurn, now);
                int plannedReady = knownEta.getOrDefault(turn.id(), turn.scheduledArr());
                unlockedTurns.add(new TurnView(turn.id(), known.type, known.sizeClass, turn.international(),
                        turn.scheduledArr(), known.scheduledDep, plannedReady, known.arrivingPax,
                        known.departingPax, turn.homeHall(), "WAITING".equals(state.status)));
                String assigned = assignments.get(turn.id());
                if (assigned != null) {
                    currentAssignments.put(turn.id(), assigned);
                }
                if (plannedReady <= now + config.gateChangeAnnouncedMinutes()) {
                    announced.add(turn.id());
                }
            } else if ("LOCKED".equals(state.status)) {
                Known known = knownAttributes(turn, swapsByTurn, now);
                int estimatedPushback = Math.max(known.scheduledDep, state.dockAt + known.type.minTurnMinutes());
                if (estimatedPushback < now) {
                    estimatedPushback = now + 5;
                }
                dockedViews.add(new DockedView(turn.id(), state.gate, state.remote, state.dockAt,
                        estimatedPushback, known.type));
            } else if ("COMPLETED".equals(state.status)) {
                completedViews.add(new CompletedView(turn.id(), state.gate, state.remote, state.dockAt,
                        state.pushAt, state.pushAt + turn.type().clearanceMinutes(), turn.type()));
            }
        }
        unlockedTurns.sort(Comparator.comparingInt(TurnView::plannedReady).thenComparingInt(TurnView::turnId));
        dockedViews.sort(Comparator.comparingInt(DockedView::turnId));
        completedViews.sort(Comparator.comparingInt(CompletedView::turnId));
        List<LinkView> links = new ArrayList<>();
        for (Link link : scenario.links()) {
            links.add(new LinkView(link.fromTurn(), link.toTurn(), link.pax()));
        }
        return new StrategyView(now, airport, config, config.replanHorizonMinutes(), unlockedTurns,
                dockedViews, completedViews, links, currentAssignments, announced, closedNow);
    }

    private static Known knownAttributes(Turn turn, Map<Integer, AircraftSwap> swapsByTurn, int now) {
        AircraftSwap swap = swapsByTurn.get(turn.id());
        if (swap != null && swap.announcedAt() > now) {
            return new Known(swap.oldType(), swap.oldSizeClass(), swap.oldScheduledDep(),
                    swap.oldArrivingPax(), swap.oldDepartingPax());
        }
        return new Known(turn.type(), turn.sizeClass(), turn.scheduledDep(), turn.arrivingPax(), turn.departingPax());
    }

    private static int plannedReady(Turn turn, Map<Integer, Integer> knownEta) {
        return knownEta.getOrDefault(turn.id(), turn.scheduledArr());
    }

    private static void dockContact(TurnState state, String gate, int now, int readyAt, ScenarioTruth truth,
                                    Scenario scenario, Map<String, Integer> gateBusyUntil,
                                    Map<String, Integer> dockedByGate, List<TurnState> docked) {
        state.gate = gate;
        state.remote = false;
        state.forcedRemote = false;
        state.dockAt = now;
        state.waitMin = now - readyAt;
        state.pushAt = computePushback(state.turn, now, truth, scenario);
        state.status = "LOCKED";
        gateBusyUntil.put(gate, state.pushAt + state.turn.type().clearanceMinutes());
        dockedByGate.put(gate, state.turn.id());
        docked.add(state);
    }

    private static void dockRemote(TurnState state, int now, int readyAt, ScenarioTruth truth, Scenario scenario,
                                   List<TurnState> docked) {
        state.gate = Airport.REMOTE_ID;
        state.remote = true;
        state.dockAt = now;
        state.waitMin = 0;
        state.pushAt = computePushback(state.turn, now, truth, scenario);
        state.status = "LOCKED";
        docked.add(state);
    }

    private static int computePushback(Turn turn, int dockAt, ScenarioTruth truth, Scenario scenario) {
        int push = Math.max(turn.scheduledDep(), dockAt + truth.trueTurn(turn));
        if (scenario.inWeatherWindow(push)) {
            push += truth.holdMinutes(turn);
        }
        return push;
    }

    private static Set<String> closedOrAnnouncedClosed(Scenario scenario, int now) {
        Set<String> closed = new LinkedHashSet<>();
        for (GateOutage outage : scenario.gateOutages()) {
            if (outage.announcedAt() <= now && outage.end() > now) {
                closed.add(outage.gateId());
            }
        }
        return closed;
    }

    private static boolean isUsableGate(String gate, Turn turn, Airport airport, Set<String> closed) {
        if (Airport.REMOTE_ID.equals(gate)) {
            return true;
        }
        if (closed.contains(gate)) {
            return false;
        }
        try {
            return airport.canUse(airport.gate(gate), turn.sizeClass(), turn.international());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean hasUsableAssignment(TurnState state, Map<Integer, String> assignments,
                                               Airport airport, Set<String> closed) {
        String gate = assignments.get(state.turn.id());
        return gate != null && isUsableGate(gate, state.turn, airport, closed);
    }

    private static boolean anyUnlockedAssignedTo(Map<Integer, TurnState> states, Map<Integer, String> assignments,
                                                 String gateId) {
        for (TurnState state : states.values()) {
            if (state.isUnlockedActive() && gateId.equals(assignments.get(state.turn.id()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyUnlockedActive(Map<Integer, TurnState> states) {
        for (TurnState state : states.values()) {
            if (state.isUnlockedActive()) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyActive(Map<Integer, TurnState> states) {
        for (TurnState state : states.values()) {
            if (state.isActive()) {
                return true;
            }
        }
        return false;
    }

    private static void addReason(List<String> reasons, String reason) {
        if (!reasons.contains(reason)) {
            reasons.add(reason);
        }
    }

    private static Metrics computeMetrics(List<RunResult.TurnResult> turns,
                                          List<RunResult.LinkOutcome> links,
                                          List<RunResult.ReplanEntry> replans,
                                          ScoringConfig config, Airport airport) {
        double terminalPaxMeters = 0.0;
        double transferPaxMeters = 0.0;
        double delayPaxMin = 0.0;
        int missedPax = 0;
        int bussedPax = 0;
        for (RunResult.TurnResult turn : turns) {
            if (!RunResult.COMPLETED.equals(turn.status())) {
                continue;
            }
            double baseMeters = turn.remote()
                    ? Airport.REMOTE_WALK_METERS
                    : airport.gateToHome(airport.gate(turn.gate()), turn.homeHall());
            double arriveMeters = baseMeters + (turn.international() ? config.borderHallMeters() : 0);
            double departMeters = baseMeters;
            terminalPaxMeters += turn.arrivingPax() * arriveMeters + turn.departingPax() * departMeters;
            delayPaxMin += turn.waitMin() * (turn.arrivingPax() + turn.departingPax());
            if (turn.remote()) {
                bussedPax += turn.arrivingPax() + turn.departingPax();
            }
        }
        for (RunResult.LinkOutcome link : links) {
            if (link.missed()) {
                missedPax += link.pax();
            } else {
                transferPaxMeters += link.pax() * link.distanceMeters();
            }
        }
        Map<Integer, RunResult.TurnResult> byId = new HashMap<>();
        for (RunResult.TurnResult turn : turns) {
            byId.put(turn.turnId(), turn);
        }
        int gateChanges = 0;
        int affected = 0;
        double changeCost = 0.0;
        for (RunResult.ReplanEntry entry : replans) {
            for (RunResult.AssignmentChange change : entry.changes()) {
                if (change.from() != null && change.to() != null
                        && !change.from().equals(change.to()) && change.announced()) {
                    gateChanges++;
                    RunResult.TurnResult turn = byId.get(change.turnId());
                    int pax = turn == null ? 0 : turn.arrivingPax();
                    affected += pax;
                    changeCost += pax * config.gateChangePenalty();
                }
            }
        }
        List<int[]> events = new ArrayList<>();
        for (RunResult.TurnResult turn : turns) {
            if (RunResult.COMPLETED.equals(turn.status()) && turn.dockAt() > turn.trueReadyAt()) {
                events.add(new int[]{turn.trueReadyAt(), 1});
                events.add(new int[]{turn.dockAt(), -1});
            }
        }
        events.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        int current = 0;
        int waitingMax = 0;
        for (int[] event : events) {
            current += event[1];
            waitingMax = Math.max(waitingMax, current);
        }
        double walkMinutes = (terminalPaxMeters + transferPaxMeters) / Airport.WALK_METERS_PER_MINUTE;
        double walkKm = (terminalPaxMeters + transferPaxMeters) / 1000.0;
        double walkCost = terminalPaxMeters / Airport.WALK_METERS_PER_MINUTE * config.walkWeight();
        double transferCost = transferPaxMeters / Airport.WALK_METERS_PER_MINUTE * config.walkWeight();
        double waitCost = delayPaxMin * config.delayWeight();
        double missedCost = missedPax * config.missedConnectionPenalty();
        double busCost = bussedPax * config.busPenalty();
        double total = walkCost + transferCost + waitCost + missedCost + busCost + changeCost;
        HassleComponents hassle = new HassleComponents(walkCost, transferCost, waitCost, missedCost,
                busCost, changeCost, total, total / 1440.0);
        return new Metrics(walkKm, walkMinutes, delayPaxMin, waitingMax, missedPax, bussedPax,
                gateChanges, affected, hassle);
    }

    private record Known(AircraftType type, SizeClass sizeClass, int scheduledDep,
                         int arrivingPax, int departingPax) {
    }

    private static final class TurnState {
        final Turn turn;
        String status = "ACTIVE";
        String gate;
        boolean remote;
        boolean forcedRemote;
        int dockAt = -1;
        int pushAt = -1;
        int waitMin = 0;

        TurnState(Turn turn) {
            this.turn = turn;
        }

        boolean isActive() {
            return "ACTIVE".equals(status) || "WAITING".equals(status) || "LOCKED".equals(status);
        }

        boolean isUnlockedActive() {
            return "ACTIVE".equals(status) || "WAITING".equals(status);
        }
    }
}
