package com.gateexpectations.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gateexpectations.layout.Airport;
import com.gateexpectations.scenario.Cancellation;
import com.gateexpectations.scenario.GateOutage;
import com.gateexpectations.scenario.GeneratedScenario;
import com.gateexpectations.scenario.Preset;
import com.gateexpectations.scenario.Presets;
import com.gateexpectations.scenario.Scenario;
import com.gateexpectations.scenario.ScenarioGenerator;
import com.gateexpectations.scenario.Turn;
import com.gateexpectations.score.ScoreAuditor;
import com.gateexpectations.sim.RunResult;
import com.gateexpectations.sim.RunValidator;
import com.gateexpectations.sim.Simulator;
import com.gateexpectations.strategy.DpStrategy;
import com.gateexpectations.strategy.GreedyStrategy;
import com.gateexpectations.strategy.StaticStrategy;
import com.gateexpectations.web.ApiService;
import com.gateexpectations.web.GateServer;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** In-process HTTP self-check (no test framework). Prints PASS/FAIL per assertion and a summary. */
final class HttpSelfcheck {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Airport AIRPORT = Airport.standard();
    private static final String PRESET = "thunderstorm-thursday";
    private static final int SEED = 202;
    private static final String HIDDEN_FIELDS = "delayMinutes taxiInMinutes overrunMinutes holdMinutes "
            + "weatherExtraMinutes trueReadyAt trueTurn trueTurnMinutes readyForGate truth";
    private static final Set<String> TRUTH_FIELDS = new HashSet<>(List.of(HIDDEN_FIELDS.split(" ")));

    private static final List<Outcome> OUTCOMES = new ArrayList<>();
    private static final List<String> ALL_BODIES = Collections.synchronizedList(new ArrayList<>());
    private static HttpClient client;
    private static String baseUrl;
    private static GateServer.Handle handle;

    private HttpSelfcheck() {
    }

    static int run() {
        OUTCOMES.clear();
        ALL_BODIES.clear();
        handle = GateServer.start(0, "127.0.0.1");
        client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5)).build();
        baseUrl = "http://127.0.0.1:" + handle.port();
        try {
            // contract and meta
            check("http:contract-routes-sync", HttpSelfcheck::checkContract);
            check("http:meta-fields", HttpSelfcheck::checkMeta);
            check("http:meta-preset-counts", HttpSelfcheck::checkMetaPresetCounts);
            // airport
            check("http:airport-fields", HttpSelfcheck::checkAirport);
            // scenario
            check("http:scenario-happy", HttpSelfcheck::checkScenario);
            check("http:scenario-default-seed", HttpSelfcheck::checkScenarioDefaultSeed);
            check("http:scenario-no-hidden-truth", HttpSelfcheck::checkNoHiddenTruth);
            check("http:scenario-plan-conflicts", HttpSelfcheck::checkPlanConflicts);
            // runs
            check("http:run-fields", HttpSelfcheck::checkRunFields);
            check("http:run-validator", HttpSelfcheck::checkRunValidator);
            check("http:run-auditor", HttpSelfcheck::checkRunAuditor);
            check("http:run-matches-in-process", HttpSelfcheck::checkRunMatchesInProcess);
            // compare
            check("http:compare-fields", HttpSelfcheck::checkCompareFields);
            check("http:compare-winner-consistent", HttpSelfcheck::checkCompareWinner);
            check("http:compare-margins-consistent", HttpSelfcheck::checkCompareMargins);
            check("http:compare-moments-shape", HttpSelfcheck::checkMomentsShape);
            check("http:compare-moments-numbers", HttpSelfcheck::checkMomentsNumbers);
            // determinism
            check("http:determinism-run", HttpSelfcheck::checkDeterminismRun);
            check("http:determinism-compare", HttpSelfcheck::checkDeterminismCompare);
            // errors
            check("http:bad-preset-404", HttpSelfcheck::checkBadPreset);
            check("http:seed-negative-422", () -> checkSeedStatus("calm-tuesday", "-1"));
            check("http:seed-too-large-422", () -> checkSeedStatus("calm-tuesday", "1000000"));
            check("http:seed-not-number-422", () -> checkSeedStatus("calm-tuesday", "abc"));
            check("http:bad-strategy-422", HttpSelfcheck::checkBadStrategy);
            check("http:traversal-ids-404", HttpSelfcheck::checkTraversalIds);
            check("http:traversal-literal-404", HttpSelfcheck::checkTraversalLiteral);
            check("http:oversized-body-413", HttpSelfcheck::checkOversizedBody);
            check("http:malformed-json-400", HttpSelfcheck::checkMalformedJson);
            check("http:wrong-method-405", HttpSelfcheck::checkWrongMethod);
            check("http:unknown-route-404", HttpSelfcheck::checkUnknownRoute);
            // headers and static
            check("http:headers-api-ok", HttpSelfcheck::checkHeadersApiOk);
            check("http:headers-api-error", HttpSelfcheck::checkHeadersApiError);
            check("http:headers-static", HttpSelfcheck::checkHeadersStatic);
            check("http:static-index-html", HttpSelfcheck::checkStaticIndex);
            check("http:static-missing-404", HttpSelfcheck::checkStaticMissing);
            check("http:static-traversal-404", HttpSelfcheck::checkStaticTraversal);
            check("http:no-forbidden-body-text", HttpSelfcheck::checkForbiddenText);
            // operations
            check("http:concurrency-6-parallel", HttpSelfcheck::checkConcurrency);
            check("http:cache-hit-faster", HttpSelfcheck::checkCacheTiming);
            check("http:lru-max-60", HttpSelfcheck::checkLru);
        } finally {
            if (handle != null) {
                handle.stop();
            }
        }
        int passed = 0;
        int failed = 0;
        for (Outcome outcome : OUTCOMES) {
            if (outcome.passed()) {
                passed++;
                System.out.println("PASS " + outcome.name());
            } else {
                failed++;
                System.out.println("FAIL " + outcome.name() + ": " + outcome.reason());
            }
        }
        System.out.println("selfcheck: " + passed + " passed, " + failed + " failed");
        return failed;
    }

    // ---- assertion harness ----

    private interface Body {
        void run() throws Exception;
    }

    private record Outcome(String name, boolean passed, String reason) {
    }

    private static void check(String name, Body body) {
        try {
            body.run();
            OUTCOMES.add(new Outcome(name, true, ""));
        } catch (Throwable error) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            OUTCOMES.add(new Outcome(name, false, message.replace('\n', ' ').replace('\r', ' ')));
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void requireEquals(Object expected, Object actual, String label) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(label + " expected " + expected + " got " + actual);
        }
    }

    private static void requireClose(double expected, double actual, double tolerance, String label) {
        if (Math.abs(expected - actual) > tolerance) {
            throw new AssertionError(label + " expected " + expected + " got " + actual);
        }
    }

    private static JsonNode field(JsonNode node, String name, String context) {
        JsonNode value = node.get(name);
        if (value == null || value.isNull()) {
            throw new AssertionError(context + " missing field " + name);
        }
        return value;
    }

    private static void requireNumber(JsonNode node, String name, String context) {
        JsonNode value = field(node, name, context);
        require(value.isNumber(), context + "." + name + " must be a number");
    }

    private static void requireText(JsonNode node, String name, String context) {
        JsonNode value = field(node, name, context);
        require(value.isTextual(), context + "." + name + " must be a string");
    }

    private static void requireBoolean(JsonNode node, String name, String context) {
        JsonNode value = field(node, name, context);
        require(value.isBoolean(), context + "." + name + " must be a boolean");
    }

    private static JsonNode dataOf(Response response) {
        requireEquals(200, response.status, "status for " + response.path);
        requireEquals(true, response.json.get("ok").asBoolean(), "ok for " + response.path);
        return response.json.get("data");
    }

    // ---- HTTP helpers ----

    private record Response(String path, int status, byte[] bytes, String text, JsonNode json,
                            String contentType, Map<String, List<String>> headers) {
        String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                    return entry.getValue().isEmpty() ? null : entry.getValue().get(0);
                }
            }
            return null;
        }
    }

    private static Response send(String method, String path, String body, String contentType) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(45));
        if (body != null) {
            builder.header("Content-Type", contentType == null ? "application/json" : contentType);
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else if (method.equals("GET")) {
            builder.GET();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        return wrap(path, response);
    }

    private static Response get(String path) throws Exception {
        return send("GET", path, null, null);
    }

    private static Response wrap(String path, HttpResponse<byte[]> response) {
        byte[] bytes = response.body();
        String text = new String(bytes, StandardCharsets.UTF_8);
        ALL_BODIES.add(text);
        JsonNode json = null;
        try {
            if (bytes.length > 0) {
                json = MAPPER.readTree(bytes);
            }
        } catch (Exception ignored) {
            json = null;
        }
        String contentType = response.headers().firstValue("Content-Type").orElse(null);
        return new Response(path, response.statusCode(), bytes, text, json, contentType, response.headers().map());
    }

    private static JsonNode errorCode(Response response, int status, String code) {
        requireEquals(status, response.status, "status for " + response.path);
        require(response.json != null, "JSON body expected for " + response.path);
        requireEquals(false, response.json.get("ok").asBoolean(), "ok flag for " + response.path);
        JsonNode error = field(response.json, "error", "envelope");
        requireEquals(code, field(error, "code", "error").asText(), "error code for " + response.path);
        requireText(error, "message", "error");
        return error;
    }

    // ---- checks ----

    private static void checkContract() throws Exception {
        Path contract = null;
        for (String candidate : List.of("docs/PROJECT_CONTRACT.md", "../docs/PROJECT_CONTRACT.md")) {
            Path path = Path.of(candidate);
            if (Files.isRegularFile(path)) {
                contract = path;
                break;
            }
        }
        require(contract != null, "docs/PROJECT_CONTRACT.md not found");
        String text = Files.readString(contract, StandardCharsets.UTF_8);
        Set<String> documented = new LinkedHashSet<>();
        Pattern row = Pattern.compile("^\\|\\s*(GET|POST|PUT|DELETE|PATCH)\\s*\\|\\s*([^|\\s]+)\\s*\\|");
        for (String line : text.split("\\R")) {
            Matcher matcher = row.matcher(line);
            if (matcher.find()) {
                documented.add(matcher.group(1) + " " + matcher.group(2));
            }
        }
        Set<String> registered = new LinkedHashSet<>(handle.routes());
        requireEquals(registered, documented, "contract routes vs registered routes");
        for (String kind : ApiService.MOMENT_KINDS) {
            require(text.contains(kind), "contract missing moment kind " + kind);
            require(text.contains(ApiService.MOMENT_TITLES.get(kind)), "contract missing titleKey for " + kind);
        }
        requireEquals(6, ApiService.MOMENT_KINDS.size(), "moment kind count");
    }

    private static void checkMeta() throws Exception {
        Response response = get("/api/meta");
        JsonNode data = dataOf(response);
        require(response.contentType != null && response.contentType.startsWith("application/json"),
                "meta content type");
        requireEquals("Gate Expectations", field(data, "name", "meta").asText(), "name");
        requireText(data, "version", "meta");
        JsonNode strategies = field(data, "strategies", "meta");
        requireEquals(3, strategies.size(), "strategies size");
        requireEquals("static", strategies.get(0).asText(), "strategy 0");
        requireEquals("greedy", strategies.get(1).asText(), "strategy 1");
        requireEquals("dp", strategies.get(2).asText(), "strategy 2");
        JsonNode presets = field(data, "presets", "meta");
        requireEquals(5, presets.size(), "presets size");
        for (JsonNode preset : presets) {
            requireText(preset, "id", "preset");
            requireNumber(preset, "seed", "preset");
            requireNumber(preset, "turns", "preset");
            requireNumber(preset, "gates", "preset");
            requireBoolean(preset, "hasStorm", "preset");
            requireBoolean(preset, "hasFog", "preset");
            requireNumber(preset, "outages", "preset");
            requireNumber(preset, "swaps", "preset");
            requireNumber(preset, "cancellations", "preset");
            requireEquals(18, preset.get("gates").asInt(), "gates");
        }
        JsonNode limits = field(data, "limits", "meta");
        requireEquals(2048, field(limits, "bodyBytesMax", "limits").asInt(), "bodyBytesMax");
        requireEquals(2, field(limits, "solverThreads", "limits").asInt(), "solverThreads");
        requireEquals(30, field(limits, "timeoutSeconds", "limits").asInt(), "timeoutSeconds");
        requireEquals(60, field(limits, "cacheEntries", "limits").asInt(), "cacheEntries");
        requireEquals(12, field(limits, "maxOutstandingTasks", "limits").asInt(), "maxOutstandingTasks");
        JsonNode weights = field(data, "weights", "meta");
        requireEquals("v1", field(weights, "version", "weights").asText(), "weights.version");
        requireNumber(weights, "walkWeight", "weights");
        requireNumber(weights, "delayWeight", "weights");
        requireNumber(weights, "missedConnectionPenalty", "weights");
        requireNumber(weights, "busPenalty", "weights");
        requireNumber(weights, "gateChangePenalty", "weights");
        requireNumber(weights, "maxHoldMinutes", "weights");
        requireNumber(weights, "replanHorizonMinutes", "weights");
    }

    private static void checkMetaPresetCounts() throws Exception {
        JsonNode data = dataOf(get("/api/meta"));
        for (JsonNode preset : data.get("presets")) {
            String id = preset.get("id").asText();
            Preset definition = Presets.require(id);
            GeneratedScenario generated = ScenarioGenerator.generate(id, definition.defaultSeed());
            Scenario scenario = generated.scenario();
            requireEquals(definition.defaultSeed(), preset.get("seed").asInt(), id + " default seed");
            requireEquals(scenario.turns().size(), preset.get("turns").asInt(), id + " turns");
            requireEquals(scenario.gateOutages().size(), preset.get("outages").asInt(), id + " outages");
            requireEquals(scenario.aircraftSwaps().size(), preset.get("swaps").asInt(), id + " swaps");
            requireEquals(scenario.cancellations().size(), preset.get("cancellations").asInt(), id + " cancellations");
            boolean storm = scenario.weatherWindows().stream().anyMatch(w -> w.kind().name().equals("STORM"));
            boolean fog = scenario.weatherWindows().stream().anyMatch(w -> w.kind().name().equals("FOG"));
            requireEquals(storm, preset.get("hasStorm").asBoolean(), id + " hasStorm");
            requireEquals(fog, preset.get("hasFog").asBoolean(), id + " hasFog");
        }
    }

    private static void checkAirport() throws Exception {
        JsonNode data = dataOf(get("/api/airport"));
        JsonNode halls = field(data, "halls", "airport");
        JsonNode piers = field(data, "piers", "airport");
        JsonNode gates = field(data, "gates", "airport");
        requireEquals(3, halls.size(), "halls");
        requireEquals(4, piers.size(), "piers");
        requireEquals(18, gates.size(), "gates");
        for (JsonNode hall : halls) {
            requireText(hall, "id", "hall");
            requireText(hall, "name", "hall");
            requireNumber(hall, "x", "hall");
            requireNumber(hall, "y", "hall");
        }
        for (JsonNode pier : piers) {
            requireText(pier, "id", "pier");
            requireText(pier, "hall", "pier");
            requireNumber(pier, "x1", "pier");
            requireNumber(pier, "y1", "pier");
            requireNumber(pier, "x2", "pier");
            requireNumber(pier, "y2", "pier");
        }
        Map<String, JsonNode> gatesById = new HashMap<>();
        for (JsonNode gate : gates) {
            requireText(gate, "id", "gate");
            requireText(gate, "hall", "gate");
            requireText(gate, "pier", "gate");
            requireText(gate, "size", "gate");
            requireBoolean(gate, "international", "gate");
            requireNumber(gate, "x", "gate");
            requireNumber(gate, "y", "gate");
            requireNumber(gate, "toHallM", "gate");
            gatesById.put(gate.get("id").asText(), gate);
        }
        requireEquals(210, gatesById.get("A1").get("toHallM").asInt(), "A1 toHallM");
        requireEquals(false, gatesById.get("A1").get("international").asBoolean(), "A1 international");
        requireEquals(true, gatesById.get("B1").get("international").asBoolean(), "B1 international");
        requireEquals(120, field(data, "pierLinkM", "airport").asInt(), "pierLinkM");
        requireClose(75.0, field(data, "walkMetersPerMinute", "airport").asDouble(), 1e-9, "walk speed");
        JsonNode remote = field(data, "remote", "airport");
        requireEquals(150, field(remote, "walkM", "remote").asInt(), "remote walkM");
        requireEquals(12, field(remote, "busMinutes", "remote").asInt(), "remote busMinutes");
        requireEquals(3, field(data, "hallLinks", "airport").size(), "hallLinks");
        JsonNode gateToGate = field(data, "gateToGateM", "airport");
        requireEquals(18, field(gateToGate, "gateIds", "gateToGateM").size(), "gateIds");
        JsonNode matrix = field(gateToGate, "matrix", "gateToGateM");
        requireEquals(18, matrix.size(), "matrix rows");
        requireEquals(18, matrix.get(0).size(), "matrix cols");
        requireEquals(0, matrix.get(0).get(0).asInt(), "A1->A1");
        requireEquals(45, matrix.get(0).get(1).asInt(), "A1->A2");
        requireEquals(3, field(data, "sizeRules", "airport").size(), "sizeRules");
    }

    private static void checkScenario() throws Exception {
        GeneratedScenario generated = ScenarioGenerator.generate(PRESET, SEED);
        Scenario scenario = generated.scenario();
        JsonNode data = dataOf(get("/api/scenarios/" + PRESET + "?seed=" + SEED));
        requireEquals(PRESET, field(data, "preset", "scenario").asText(), "preset");
        requireEquals(SEED, field(data, "seed", "scenario").asInt(), "seed");
        requireEquals("05:00", field(data, "startClock", "scenario").asText(), "startClock");
        JsonNode turns = field(data, "turns", "scenario");
        requireEquals(scenario.turns().size(), turns.size(), "turns size");
        JsonNode first = turns.get(0);
        for (String name : List.of("id", "airline", "airlineName", "type", "sizeClass", "international",
                "inboundNo", "outboundNo", "origin", "destination", "scheduledArr", "scheduledDep",
                "arrivingPax", "departingPax", "homeHall")) {
            require(first.has(name), "scenario turn missing " + name);
        }
        JsonNode links = field(data, "links", "scenario");
        requireEquals(scenario.links().size(), links.size(), "links size");
        require(links.size() > 0, "expected links");
        requireNumber(links.get(0), "fromTurn", "link");
        requireNumber(links.get(0), "toTurn", "link");
        requireNumber(links.get(0), "pax", "link");
        JsonNode disruptions = field(data, "disruptions", "scenario");
        JsonNode weather = field(disruptions, "weather", "disruptions");
        JsonNode outages = field(disruptions, "outages", "disruptions");
        JsonNode swaps = field(disruptions, "swaps", "disruptions");
        JsonNode cancellations = field(disruptions, "cancellations", "disruptions");
        requireEquals(scenario.weatherWindows().size(), weather.size(), "weather count");
        requireEquals(scenario.gateOutages().size(), outages.size(), "outages count");
        requireEquals(scenario.aircraftSwaps().size(), swaps.size(), "swaps count");
        requireEquals(scenario.cancellations().size(), cancellations.size(), "cancellations count");
        for (JsonNode w : weather) {
            requireText(w, "kind", "weather");
            requireNumber(w, "start", "weather");
            requireNumber(w, "end", "weather");
            require(!w.has("announcedAt"), "weather must only expose kind/start/end");
        }
        for (JsonNode o : outages) {
            requireText(o, "gate", "outage");
            requireNumber(o, "start", "outage");
            requireNumber(o, "end", "outage");
            requireNumber(o, "announcedAt", "outage");
        }
        for (JsonNode s : swaps) {
            requireNumber(s, "turn", "swap");
            requireText(s, "newClass", "swap");
            requireNumber(s, "announcedAt", "swap");
        }
        for (JsonNode c : cancellations) {
            requireNumber(c, "turn", "cancellation");
            requireNumber(c, "announcedAt", "cancellation");
        }
        JsonNode conflicts = field(data, "planConflicts", "scenario");
        require(conflicts.isInt() && conflicts.asInt() >= 0, "planConflicts must be a non-negative int");
    }

    private static void checkScenarioDefaultSeed() throws Exception {
        JsonNode data = dataOf(get("/api/scenarios/calm-tuesday"));
        requireEquals(101, field(data, "seed", "scenario").asInt(), "default seed");
        GeneratedScenario generated = ScenarioGenerator.generate("calm-tuesday", 101);
        requireEquals(generated.scenario().turns().size(), data.get("turns").size(), "default turns");
    }

    private static void collectFieldNames(JsonNode node, Set<String> names) {
        if (node.isObject()) {
            node.fieldNames().forEachRemaining(name -> {
                names.add(name);
                collectFieldNames(node.get(name), names);
            });
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collectFieldNames(child, names);
            }
        }
    }

    private static void checkNoHiddenTruth() throws Exception {
        for (Preset preset : Presets.all()) {
            JsonNode data = dataOf(get("/api/scenarios/" + preset.id()));
            Set<String> names = new HashSet<>();
            collectFieldNames(data, names);
            for (String name : names) {
                require(!TRUTH_FIELDS.contains(name), preset.id() + " exposes hidden field " + name);
            }
        }
    }

    private static void checkPlanConflicts() throws Exception {
        for (String[] item : new String[][]{{PRESET, String.valueOf(SEED)}, {"calm-tuesday", "101"}}) {
            String preset = item[0];
            int seed = Integer.parseInt(item[1]);
            JsonNode scenarioData = dataOf(get("/api/scenarios/" + preset + "?seed=" + seed));
            JsonNode staticData = dataOf(get("/api/runs/" + preset + "/" + seed + "/static"));
            Map<Integer, String> initialPlan = new HashMap<>();
            for (JsonNode replan : staticData.get("replans")) {
                if (replan.get("t").asInt() != 0) {
                    continue;
                }
                for (JsonNode change : replan.get("changes")) {
                    if (!change.get("to").isNull()) {
                        initialPlan.put(change.get("turnId").asInt(), change.get("to").asText());
                    }
                }
                break;
            }
            GeneratedScenario generated = ScenarioGenerator.generate(preset, seed);
            Scenario scenario = generated.scenario();
            Set<Integer> cancelled = new HashSet<>();
            for (Cancellation cancellation : scenario.cancellations()) {
                cancelled.add(cancellation.turnId());
            }
            Map<String, List<int[]>> windows = new LinkedHashMap<>();
            for (Turn turn : scenario.turns()) {
                if (cancelled.contains(turn.id())) {
                    continue;
                }
                String gate = initialPlan.get(turn.id());
                if (gate == null || gate.equals("REMOTE")) {
                    continue;
                }
                int ready = generated.truth().readyForGate(turn);
                int push = Math.max(turn.scheduledDep(), ready + generated.truth().trueTurn(turn));
                if (scenario.inWeatherWindow(push)) {
                    push += generated.truth().holdMinutes(turn);
                }
                windows.computeIfAbsent(gate, k -> new ArrayList<>()).add(new int[]{ready, push});
            }
            int expected = 0;
            for (List<int[]> list : windows.values()) {
                for (int i = 0; i < list.size(); i++) {
                    for (int j = i + 1; j < list.size(); j++) {
                        if (list.get(i)[0] < list.get(j)[1] && list.get(j)[0] < list.get(i)[1]) {
                            expected++;
                        }
                    }
                }
            }
            requireEquals(expected, scenarioData.get("planConflicts").asInt(), preset + " planConflicts");
        }
    }

    private static void checkRunFields() throws Exception {
        JsonNode data = dataOf(get("/api/runs/" + PRESET + "/" + SEED + "/dp"));
        requireEquals(PRESET, field(data, "presetId", "run").asText(), "presetId");
        requireText(data, "presetName", "run");
        requireEquals(SEED, field(data, "seed", "run").asInt(), "seed");
        requireEquals("dp", field(data, "strategyId", "run").asText(), "strategyId");
        requireEquals("v1", field(data, "scoringVersion", "run").asText(), "scoringVersion");
        JsonNode turns = field(data, "turns", "run");
        require(turns.size() > 0, "turns must not be empty");
        JsonNode turn = turns.get(0);
        for (String name : List.of("turnId", "type", "sizeClass", "international", "homeHall",
                "scheduledArr", "scheduledDep", "arrivingPax", "departingPax", "readyAt", "dockAt",
                "pushAt", "waitMin", "gate", "remote", "forcedRemote", "status", "trueTurnMinutes",
                "clearanceMinutes")) {
            require(turn.has(name), "run turn missing " + name);
        }
        JsonNode hassle = field(turn, "hassle", "turn");
        for (String name : List.of("walk", "transferWalk", "waitCost", "missedConnection", "bus",
                "gateChange", "total")) {
            requireNumber(hassle, name, "turn.hassle");
        }
        JsonNode links = field(data, "links", "run");
        require(links.size() > 0, "run links must not be empty");
        requireNumber(links.get(0), "walkM", "link");
        requireNumber(links.get(0), "walkMinutes", "link");
        requireBoolean(links.get(0), "missed", "link");
        JsonNode replans = field(data, "replans", "run");
        require(replans.size() > 0, "replans must not be empty");
        JsonNode replan = replans.get(0);
        requireNumber(replan, "t", "replan");
        require(field(replan, "reasons", "replan").isArray(), "replan reasons");
        JsonNode changes = field(replan, "changes", "replan");
        require(changes.isArray(), "replan changes");
        if (changes.size() > 0) {
            requireNumber(changes.get(0), "turnId", "change");
            require(changes.get(0).has("from"), "change from");
            require(changes.get(0).has("to"), "change to");
            requireBoolean(changes.get(0), "announced", "change");
        }
        JsonNode occupancy = field(data, "occupancy", "run");
        requireEquals(19, occupancy.size(), "occupancy gate keys");
        for (String gateId : occupancy.fieldNames().hasNext() ? List.of("A1", "REMOTE") : List.<String>of()) {
            JsonNode intervals = field(occupancy, gateId, "occupancy");
            require(intervals.isArray(), "occupancy " + gateId + " must be an array");
            if (intervals.size() > 0) {
                requireNumber(intervals.get(0), "turnId", "occupancy interval");
                requireNumber(intervals.get(0), "start", "occupancy interval");
                requireNumber(intervals.get(0), "end", "occupancy interval");
            }
        }
        JsonNode metrics = field(data, "metrics", "run");
        for (String name : List.of("walkKm", "walkPassengerMinutes", "delayPassengerMinutes",
                "waitingPlanesMax", "missedPassengers", "bussedPassengers", "gateChanges",
                "affectedPassengers")) {
            requireNumber(metrics, name, "metrics");
        }
        JsonNode mh = field(metrics, "hassle", "metrics");
        requireNumber(mh, "total", "metrics.hassle");
        requireNumber(mh, "personDays", "metrics.hassle");
        JsonNode timings = field(data, "timings", "run");
        for (String name : List.of("runMs", "windowsExact", "windowsShrunk", "dpStates")) {
            requireNumber(timings, name, "timings");
        }
    }

    private static GeneratedScenario generated() {
        return ScenarioGenerator.generate(PRESET, SEED);
    }

    private static void checkRunValidator() {
        GeneratedScenario gen = generated();
        RunResult result = Simulator.run(gen, new DpStrategy());
        RunValidator.ValidationResult validation = RunValidator.validate(gen.scenario(), gen.truth(), AIRPORT, result);
        require(validation.passed(), "RunValidator failed: " + validation.reason());
    }

    private static void checkRunAuditor() {
        GeneratedScenario gen = generated();
        RunResult result = Simulator.run(gen, new DpStrategy());
        ScoreAuditor.AuditResult audit = ScoreAuditor.audit(result, AIRPORT);
        require(audit.passed(), "ScoreAuditor failed: " + audit.reason());
    }

    private static void checkRunMatchesInProcess() throws Exception {
        GeneratedScenario gen = generated();
        RunResult expected = Simulator.run(gen, new DpStrategy());
        JsonNode data = dataOf(get("/api/runs/" + PRESET + "/" + SEED + "/dp"));
        JsonNode metrics = data.get("metrics");
        requireClose(expected.metrics().hassle().total(), metrics.get("hassle").get("total").asDouble(),
                1e-6, "hassle total");
        requireEquals(expected.metrics().missedPassengers(), metrics.get("missedPassengers").asInt(), "missed");
        requireEquals(expected.metrics().gateChanges(), metrics.get("gateChanges").asInt(), "gateChanges");
        requireEquals(expected.turns().size(), data.get("turns").size(), "turn count");
        requireEquals(expected.replans().size(), data.get("replans").size(), "replan count");
        requireEquals(expected.links().size(), data.get("links").size(), "link count");
        RunResult.TurnResult first = expected.turns().get(0);
        JsonNode firstJson = data.get("turns").get(0);
        requireEquals(first.trueReadyAt(), firstJson.get("readyAt").asInt(), "first readyAt");
        requireEquals(first.dockAt(), firstJson.get("dockAt").asInt(), "first dockAt");
        requireEquals(first.pushAt(), firstJson.get("pushAt").asInt(), "first pushAt");
        requireEquals(String.valueOf(first.gate()), String.valueOf(firstJson.get("gate").isNull()
                ? null : firstJson.get("gate").asText()), "first gate");
    }

    private static void checkCompareFields() throws Exception {
        JsonNode data = dataOf(get("/api/compare/" + PRESET + "/" + SEED));
        JsonNode summaries = field(data, "summaries", "compare");
        for (String strategy : List.of("static", "greedy", "dp")) {
            JsonNode summary = field(summaries, strategy, "summaries");
            requireNumber(summary, "walkKm", strategy);
            requireNumber(summary, "delayPassengerMinutes", strategy);
            requireNumber(summary, "missedPassengers", strategy);
            requireNumber(summary, "gateChanges", strategy);
            requireNumber(summary, "personDays", strategy);
            requireNumber(summary, "runMs", strategy);
            requireNumber(field(summary, "hassle", strategy), "total", strategy + ".hassle");
        }
        String winner = field(data, "winner", "compare").asText();
        require(List.of("static", "greedy", "dp", "tie").contains(winner), "bad winner " + winner);
        JsonNode margins = field(data, "margins", "compare");
        requireNumber(margins, "dpVsGreedyPct", "margins");
        requireNumber(margins, "dpVsStaticPct", "margins");
        requireNumber(margins, "greedyVsStaticPct", "margins");
        require(field(data, "moments", "compare").isArray(), "moments array");
    }

    private static double totalOf(JsonNode summaries, String strategy) {
        return summaries.get(strategy).get("hassle").get("total").asDouble();
    }

    private static String expectedWinner(double s, double g, double d) {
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
        return second - best <= Math.abs(best) * 0.005 ? "tie" : bestKey;
    }

    private static void checkCompareWinner() throws Exception {
        JsonNode data = dataOf(get("/api/compare/" + PRESET + "/" + SEED));
        JsonNode summaries = data.get("summaries");
        double s = totalOf(summaries, "static");
        double g = totalOf(summaries, "greedy");
        double d = totalOf(summaries, "dp");
        requireEquals(expectedWinner(s, g, d), data.get("winner").asText(), "winner");
    }

    private static void checkCompareMargins() throws Exception {
        JsonNode data = dataOf(get("/api/compare/" + PRESET + "/" + SEED));
        JsonNode summaries = data.get("summaries");
        double s = totalOf(summaries, "static");
        double g = totalOf(summaries, "greedy");
        double d = totalOf(summaries, "dp");
        JsonNode margins = data.get("margins");
        requireClose((d - g) / g * 100.0, margins.get("dpVsGreedyPct").asDouble(), 1e-6, "dpVsGreedyPct");
        requireClose((d - s) / s * 100.0, margins.get("dpVsStaticPct").asDouble(), 1e-6, "dpVsStaticPct");
        requireClose((g - s) / s * 100.0, margins.get("greedyVsStaticPct").asDouble(), 1e-6, "greedyVsStaticPct");
    }

    private static void checkMomentsShape() throws Exception {
        JsonNode data = dataOf(get("/api/compare/" + PRESET + "/" + SEED));
        JsonNode moments = data.get("moments");
        require(moments.size() > 0, "expected at least one moment");
        Set<Integer> turnIds = new HashSet<>();
        for (String strategy : List.of("static", "greedy", "dp")) {
            JsonNode run = dataOf(get("/api/runs/" + PRESET + "/" + SEED + "/" + strategy));
            for (JsonNode turn : run.get("turns")) {
                turnIds.add(turn.get("turnId").asInt());
            }
        }
        for (JsonNode moment : moments) {
            String kind = field(moment, "kind", "moment").asText();
            require(ApiService.MOMENT_TITLES.containsKey(kind), "unknown moment kind " + kind);
            requireEquals(ApiService.MOMENT_TITLES.get(kind), field(moment, "titleKey", "moment").asText(),
                    kind + " titleKey");
            requireNumber(moment, "atMinute", "moment " + kind);
            require(field(moment, "numbers", "moment " + kind).isObject(), kind + " numbers");
            if (moment.has("turnId")) {
                require(turnIds.contains(moment.get("turnId").asInt()), kind + " turnId exists");
            }
        }
    }

    private static void checkMomentsNumbers() throws Exception {
        JsonNode compare = dataOf(get("/api/compare/" + PRESET + "/" + SEED));
        Map<String, Map<Integer, JsonNode>> runs = new HashMap<>();
        for (String strategy : List.of("static", "greedy", "dp")) {
            JsonNode data = dataOf(get("/api/runs/" + PRESET + "/" + SEED + "/" + strategy));
            Map<Integer, JsonNode> turns = new HashMap<>();
            for (JsonNode turn : data.get("turns")) {
                turns.put(turn.get("turnId").asInt(), turn);
            }
            runs.put(strategy, turns);
        }
        JsonNode scenario = dataOf(get("/api/scenarios/" + PRESET + "?seed=" + SEED));
        for (JsonNode moment : compare.get("moments")) {
            String kind = moment.get("kind").asText();
            JsonNode numbers = moment.get("numbers");
            if (kind.equals("STORM_HIT")) {
                for (String name : List.of("delayMinutes", "scheduledArr", "readyAt")) {
                    requireNumber(numbers, name, "STORM_HIT");
                }
                int turnId = moment.get("turnId").asInt();
                JsonNode turn = runs.get("dp").get(turnId);
                requireEquals(turn.get("readyAt").asInt(), numbers.get("readyAt").asInt(), "STORM_HIT readyAt");
                requireEquals(turn.get("scheduledArr").asInt(), numbers.get("scheduledArr").asInt(),
                        "STORM_HIT scheduledArr");
                requireEquals(turn.get("readyAt").asInt() - turn.get("scheduledArr").asInt(),
                        numbers.get("delayMinutes").asInt(), "STORM_HIT delayMinutes");
                require(numbers.get("delayMinutes").asInt() >= 30, "STORM_HIT delay < 30");
            } else if (kind.equals("BIGGEST_WAIT")) {
                int turnId = moment.get("turnId").asInt();
                for (String strategy : List.of("static", "greedy", "dp")) {
                    requireNumber(numbers, strategy, "BIGGEST_WAIT");
                    JsonNode turn = runs.get(strategy).get(turnId);
                    int wait = turn == null || !"COMPLETED".equals(turn.get("status").asText())
                            ? 0 : turn.get("waitMin").asInt();
                    requireEquals(wait, numbers.get(strategy).asInt(), "BIGGEST_WAIT " + strategy);
                }
                require(numbers.get("static").asInt() > 0, "BIGGEST_WAIT static wait must be > 0");
            } else if (kind.equals("MOST_CHANGES")) {
                requireText(numbers, "strategy", "MOST_CHANGES");
                requireNumber(numbers, "changes", "MOST_CHANGES");
                String strategy = numbers.get("strategy").asText();
                require(List.of("greedy", "dp").contains(strategy), "MOST_CHANGES strategy");
                int turnId = moment.get("turnId").asInt();
                JsonNode run = dataOf(get("/api/runs/" + PRESET + "/" + SEED + "/" + strategy));
                int count = 0;
                for (JsonNode replan : run.get("replans")) {
                    for (JsonNode change : replan.get("changes")) {
                        if (change.get("turnId").asInt() == turnId
                                && !change.get("from").isNull() && !change.get("to").isNull()
                                && !change.get("from").asText().equals(change.get("to").asText())
                                && change.get("announced").asBoolean()) {
                            count++;
                        }
                    }
                }
                requireEquals(count, numbers.get("changes").asInt(), "MOST_CHANGES count");
                require(count > 0, "MOST_CHANGES count must be > 0");
            } else if (kind.equals("BEST_SAVE")) {
                requireText(numbers, "greedyGate", "BEST_SAVE");
                requireText(numbers, "dpGate", "BEST_SAVE");
                for (String name : List.of("greedyHassle", "dpHassle", "savingPassengerMinutes")) {
                    requireNumber(numbers, name, "BEST_SAVE");
                }
                requireClose(numbers.get("greedyHassle").asDouble() - numbers.get("dpHassle").asDouble(),
                        numbers.get("savingPassengerMinutes").asDouble(), 1e-6, "BEST_SAVE saving");
                require(numbers.get("savingPassengerMinutes").asDouble() > 0, "BEST_SAVE saving must be > 0");
                int turnId = moment.get("turnId").asInt();
                requireEquals(runs.get("greedy").get(turnId).get("gate").asText(),
                        numbers.get("greedyGate").asText(), "BEST_SAVE greedyGate");
                requireEquals(runs.get("dp").get(turnId).get("gate").asText(),
                        numbers.get("dpGate").asText(), "BEST_SAVE dpGate");
            } else if (kind.equals("CHAIN_REACTION")) {
                for (String name : List.of("fromTurn", "toTurn", "pax")) {
                    requireNumber(numbers, name, "CHAIN_REACTION");
                }
                requireText(numbers, "strategy", "CHAIN_REACTION");
                requireNumber(numbers, "walkM", "CHAIN_REACTION");
                String strategy = numbers.get("strategy").asText();
                JsonNode run = dataOf(get("/api/runs/" + PRESET + "/" + SEED + "/" + strategy));
                boolean found = false;
                for (JsonNode link : run.get("links")) {
                    if (link.get("fromTurn").asInt() == numbers.get("fromTurn").asInt()
                            && link.get("toTurn").asInt() == numbers.get("toTurn").asInt()) {
                        require(link.get("missed").asBoolean(), "CHAIN_REACTION link must be missed");
                        requireEquals(link.get("pax").asInt(), numbers.get("pax").asInt(), "CHAIN_REACTION pax");
                        requireClose(link.get("walkM").asDouble(), numbers.get("walkM").asDouble(), 1e-9,
                                "CHAIN_REACTION walkM");
                        found = true;
                    }
                }
                require(found, "CHAIN_REACTION link not found in run");
            } else if (kind.equals("OUTAGE")) {
                int start = numbers.get("start").asInt();
                int end = numbers.get("end").asInt();
                int announced = numbers.get("announcedAt").asInt();
                requireNumber(numbers, "movedCount", "OUTAGE");
                JsonNode moved = field(numbers, "movedTurnIds", "OUTAGE");
                require(moved.isArray() && moved.size() > 0, "OUTAGE movedTurnIds");
                requireEquals(moved.size(), numbers.get("movedCount").asInt(), "OUTAGE movedCount");
                String gate = moment.get("gate").asText();
                boolean outageFound = false;
                for (JsonNode outage : scenario.get("disruptions").get("outages")) {
                    if (outage.get("gate").asText().equals(gate) && outage.get("start").asInt() == start
                            && outage.get("end").asInt() == end
                            && outage.get("announcedAt").asInt() == announced) {
                        outageFound = true;
                    }
                }
                require(outageFound, "OUTAGE not found in scenario disruptions");
                for (JsonNode id : moved) {
                    require(!runs.get("dp").isEmpty(), "OUTAGE moved ids");
                    require(id.isInt(), "OUTAGE moved id must be int");
                }
            } else {
                throw new AssertionError("unexpected moment kind " + kind);
            }
        }
    }

    private static void checkDeterminismRun() throws Exception {
        Response first = get("/api/runs/calm-tuesday/101/greedy");
        requireEquals(200, first.status, "first run status");
        Response second = get("/api/runs/calm-tuesday/101/greedy");
        requireEquals(first.status, second.status, "second run status");
        require(java.util.Arrays.equals(first.bytes, second.bytes), "run bytes differ between requests");
    }

    private static void checkDeterminismCompare() throws Exception {
        Response first = get("/api/compare/calm-tuesday/101");
        requireEquals(200, first.status, "first compare status");
        Response second = get("/api/compare/calm-tuesday/101");
        requireEquals(first.status, second.status, "second compare status");
        require(java.util.Arrays.equals(first.bytes, second.bytes), "compare bytes differ between requests");
    }

    private static void checkBadPreset() throws Exception {
        errorCode(get("/api/scenarios/does-not-exist?seed=1"), 404, "SCENARIO_NOT_FOUND");
        errorCode(get("/api/runs/no-such-preset/0/dp"), 404, "SCENARIO_NOT_FOUND");
        errorCode(get("/api/compare/no-such-preset/0"), 404, "SCENARIO_NOT_FOUND");
        errorCode(get("/api/scenarios/AB"), 404, "SCENARIO_NOT_FOUND");
    }

    private static void checkSeedStatus(String preset, String seed) throws Exception {
        errorCode(get("/api/scenarios/" + preset + "?seed=" + seed), 422, "VALIDATION_FAILED");
        errorCode(get("/api/runs/" + preset + "/" + seed + "/dp"), 422, "VALIDATION_FAILED");
        errorCode(get("/api/compare/" + preset + "/" + seed), 422, "VALIDATION_FAILED");
    }

    private static void checkBadStrategy() throws Exception {
        errorCode(get("/api/runs/calm-tuesday/0/super"), 422, "VALIDATION_FAILED");
    }

    private static void checkTraversalIds() throws Exception {
        for (String path : List.of(
                "/api/scenarios/%2e%2e",
                "/api/scenarios/..%2fmeta",
                "/api/runs/calm-tuesday/0/%2e%2e",
                "/api/compare/..%2f..%2fetc/passwd/0")) {
            Response response = get(path);
            requireEquals(404, response.status, "status for traversal " + path);
        }
    }

    private static void checkTraversalLiteral() throws Exception {
        String request = "GET /../api/meta HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n";
        String responseText;
        String statusLine;
        try (Socket socket = new Socket("127.0.0.1", handle.port())) {
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            statusLine = reader.readLine();
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            responseText = sb.toString();
        }
        require(statusLine != null && statusLine.contains(" 404"), "literal traversal status: " + statusLine);
        ALL_BODIES.add(responseText);
    }

    private static void checkOversizedBody() throws Exception {
        String big = "{\"x\":\"" + "a".repeat(3000) + "\"}";
        Response response = send("POST", "/api/meta", big, "application/json");
        errorCode(response, 413, "PAYLOAD_TOO_LARGE");
    }

    private static void checkMalformedJson() throws Exception {
        errorCode(send("POST", "/api/meta", "{bad json", "application/json"), 400, "MALFORMED_JSON");
    }

    private static void checkWrongMethod() throws Exception {
        errorCode(send("POST", "/api/meta", "{}", "application/json"), 405, "METHOD_NOT_ALLOWED");
        errorCode(send("PUT", "/api/airport", "{}", "application/json"), 405, "METHOD_NOT_ALLOWED");
        errorCode(send("DELETE", "/api/scenarios/calm-tuesday", null, null), 405, "METHOD_NOT_ALLOWED");
        errorCode(send("POST", "/", "{}", "application/json"), 405, "METHOD_NOT_ALLOWED");
    }

    private static void checkUnknownRoute() throws Exception {
        errorCode(get("/api/nope"), 404, "NOT_FOUND");
        errorCode(get("/totally-unknown.txt"), 404, "NOT_FOUND");
    }

    private static void checkSecurity(Response response, String label, boolean api, boolean noCache) {
        requireEquals(GateServer.CSP, response.header("Content-Security-Policy"), label + " CSP");
        requireEquals("nosniff", response.header("X-Content-Type-Options"), label + " nosniff");
        requireEquals("no-referrer", response.header("Referrer-Policy"), label + " referrer");
        if (api) {
            requireEquals("no-store", response.header("Cache-Control"), label + " no-store");
        }
        if (noCache) {
            requireEquals("no-cache", response.header("Cache-Control"), label + " no-cache");
        }
    }

    private static void checkHeadersApiOk() throws Exception {
        Response response = get("/api/meta");
        requireEquals(200, response.status, "meta status");
        checkSecurity(response, "api ok", true, false);
    }

    private static void checkHeadersApiError() throws Exception {
        Response response = get("/api/nope");
        requireEquals(404, response.status, "api error status");
        checkSecurity(response, "api error", true, false);
        Response malformed = send("POST", "/api/meta", "{bad", "application/json");
        checkSecurity(malformed, "api malformed", true, false);
    }

    private static void checkHeadersStatic() throws Exception {
        Response response = get("/");
        requireEquals(200, response.status, "static status");
        checkSecurity(response, "static", false, true);
    }

    private static void checkStaticIndex() throws Exception {
        Response response = get("/");
        requireEquals(200, response.status, "index status");
        require(response.contentType != null && response.contentType.startsWith("text/html"),
                "index content type " + response.contentType);
        require(response.text.contains("Gate Expectations"), "index body");
    }

    private static void checkStaticMissing() throws Exception {
        errorCode(get("/missing-page.html"), 404, "NOT_FOUND");
    }

    private static void checkStaticTraversal() throws Exception {
        for (String path : List.of("/%2e%2e/%2e%2e/etc/passwd", "/..%2f..%2fetc/passwd", "/public/../index.html")) {
            Response response = get(path);
            requireEquals(404, response.status, "static traversal status for " + path);
        }
    }

    private static void checkForbiddenText() {
        List<String> forbidden = List.of("Exception", "at com.", "src/main/java", "target/gate-expectations",
                ".java", "C:\\", "PROJECT_CONTRACT");
        synchronized (ALL_BODIES) {
            for (String body : ALL_BODIES) {
                for (String token : forbidden) {
                    require(!body.contains(token), "response body contains forbidden text: " + token);
                }
            }
        }
        require(ALL_BODIES.size() > 20, "expected many collected responses");
    }

    private static void checkConcurrency() throws Exception {
        List<CompletableFuture<HttpResponse<byte[]>>> futures = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String path = "/api/compare/calm-tuesday/" + (601 + i);
            paths.add(path);
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(45)).GET().build();
            futures.add(client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()));
        }
        List<Integer> statuses = new ArrayList<>();
        int busy = 0;
        int ok = 0;
        for (int i = 0; i < futures.size(); i++) {
            Response response = wrap(paths.get(i), futures.get(i).get(45, TimeUnit.SECONDS));
            statuses.add(response.status);
            if (response.status == 200) {
                ok++;
                require(response.json != null && response.json.get("ok").asBoolean(), "parallel compare ok flag");
            } else if (response.status == 429) {
                busy++;
                errorCode(response, 429, "BUSY");
            } else {
                throw new AssertionError("parallel compare status " + response.status + " for " + paths.get(i));
            }
        }
        require(ok >= 1, "at least one parallel compare must succeed");
        System.out.println("http: concurrency statuses=" + statuses + " ok=" + ok + " busy=" + busy);
    }

    private static void checkCacheTiming() throws Exception {
        String path = "/api/runs/calm-tuesday/909/dp";
        long start = System.nanoTime();
        Response cold = get(path);
        long coldMs = (System.nanoTime() - start) / 1_000_000L;
        requireEquals(200, cold.status, "cold status");
        long startWarm = System.nanoTime();
        Response warm = get(path);
        long warmMs = (System.nanoTime() - startWarm) / 1_000_000L;
        requireEquals(200, warm.status, "warm status");
        require(java.util.Arrays.equals(cold.bytes, warm.bytes), "cached bytes differ");
        System.out.println("http: cache cold=" + coldMs + " ms cached=" + warmMs + " ms");
        require(warmMs < coldMs, "cache hit (" + warmMs + " ms) was not faster than cold (" + coldMs + " ms)");
    }

    private static void checkLru() throws Exception {
        require(handle.cacheSize() <= 60, "initial cache size " + handle.cacheSize());
        int maxSeen = 0;
        for (int seed = 1000; seed < 1065; seed++) {
            Response response = get("/api/runs/calm-tuesday/" + seed + "/static");
            requireEquals(200, response.status, "lru run status seed " + seed);
            int size = handle.cacheSize();
            maxSeen = Math.max(maxSeen, size);
            require(size <= 60, "cache size exceeded 60: " + size);
        }
        requireEquals(60, handle.cacheSize(), "final cache size");
        require(maxSeen <= 60, "max cache size " + maxSeen);
        System.out.println("http: cache entries final=" + handle.cacheSize() + " maxSeen=" + maxSeen);
    }
}
