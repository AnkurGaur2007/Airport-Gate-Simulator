package com.gateexpectations.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gateexpectations.scenario.Presets;
import com.gateexpectations.sim.RunResult;
import io.javalin.Javalin;
import io.javalin.http.Context;
import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.UriCompliance;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.server.handler.ErrorHandler;
import org.eclipse.jetty.util.Callback;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** HTTP server: JSON API under /api and static files from the classpath public/ folder. */
public final class GateServer {
    public static final int MAX_BODY_BYTES = 2048;
    public static final String CSP = "default-src 'self'; img-src 'self' data:; style-src 'self'; "
            + "script-src 'self'; font-src 'self'; connect-src 'self'; object-src 'none'; "
            + "base-uri 'none'; frame-ancestors 'none'";
    public static final List<String> ROUTES = List.of(
            "GET /api/meta",
            "GET /api/airport",
            "GET /api/scenarios/{preset}",
            "GET /api/runs/{preset}/{seed}/{strategy}",
            "GET /api/compare/{preset}/{seed}",
            "GET /",
            "GET /<staticPath>");

    static {
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "warn");
    }

    private static final Logger LOG = LoggerFactory.getLogger(GateServer.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String API_PREFIX = "/api";

    private GateServer() {
    }

    public interface Handle {
        int port();

        void stop();

        int cacheSize();

        List<String> routes();
    }

    public static Handle start(int port, String host) {
        ApiService service = new ApiService();
        RunService runs = new RunService();
        Javalin app = Javalin.create(config -> {
            config.jetty.host = host;
            config.jetty.port = port;
            config.http.prefer405over404 = true;
            config.http.maxRequestSize = 16L * 1024L * 1024L;
            config.jetty.modifyHttpConfiguration(http -> http.setUriCompliance(UriCompliance.UNSAFE));
            config.jetty.modifyServer(server -> server.setErrorHandler(new ErrorHandler() {
                @Override
                public boolean handle(Request request, Response response, Callback callback) {
                    byte[] body = ("{\"ok\":false,\"error\":{\"code\":\"NOT_FOUND\","
                            + "\"message\":\"Route not found\"}}").getBytes(StandardCharsets.UTF_8);
                    response.setStatus(404);
                    HttpFields.Mutable headers = response.getHeaders();
                    headers.put(HttpHeader.CONTENT_TYPE, "application/json");
                    headers.put("Content-Security-Policy", CSP);
                    headers.put("X-Content-Type-Options", "nosniff");
                    headers.put("Referrer-Policy", "no-referrer");
                    headers.put("Cache-Control", "no-store");
                    headers.put(HttpHeader.CONTENT_LENGTH, Integer.toString(body.length));
                    response.write(true, ByteBuffer.wrap(body), callback);
                    return true;
                }
            }));
            config.routes.before(GateServer::before);
            config.routes.get("/api/meta", ctx -> sendJson(ctx, 200, ApiService.ok(service.meta())));
            config.routes.get("/api/airport", ctx -> sendJson(ctx, 200, ApiService.ok(service.airport())));
            config.routes.get("/api/scenarios/{preset}", ctx -> {
                String presetId = requirePreset(ctx.pathParam("preset"));
                int seed = parseSeed(ctx.queryParam("seed"), requirePresetObject(presetId).defaultSeed());
                sendJson(ctx, 200, ApiService.ok(service.scenarioData(presetId, seed)));
            });
            config.routes.get("/api/runs/{preset}/{seed}/{strategy}", ctx -> {
                String presetId = requirePreset(ctx.pathParam("preset"));
                int seed = parseSeed(ctx.pathParam("seed"), null);
                String strategyId = requireStrategy(ctx.pathParam("strategy"));
                RunResult result = runs.run(presetId, seed, strategyId);
                sendJson(ctx, 200, ApiService.ok(service.runData(result)));
            });
            config.routes.get("/api/compare/{preset}/{seed}", ctx -> {
                String presetId = requirePreset(ctx.pathParam("preset"));
                int seed = parseSeed(ctx.pathParam("seed"), null);
                RunService.CompareRuns compareRuns = runs.compare(presetId, seed);
                sendJson(ctx, 200, ApiService.ok(service.compareData(presetId, seed, compareRuns)));
            });
            config.routes.get("/", ctx -> serveStatic(ctx, "index.html"));
            config.routes.get("/<path>", ctx -> {
                String path = ctx.pathParam("path");
                if (path.equals("api") || path.startsWith("api/")) {
                    throw ApiException.notFound("NOT_FOUND", "Route not found");
                }
                serveStatic(ctx, path);
            });
            for (String method : List.of("post", "put", "delete", "patch")) {
                switch (method) {
                    case "post" -> {
                        config.routes.post("/", GateServer::methodNotAllowedOnRoot);
                        config.routes.post("/<path>", GateServer::methodNotAllowed);
                    }
                    case "put" -> {
                        config.routes.put("/", GateServer::methodNotAllowedOnRoot);
                        config.routes.put("/<path>", GateServer::methodNotAllowed);
                    }
                    case "delete" -> {
                        config.routes.delete("/", GateServer::methodNotAllowedOnRoot);
                        config.routes.delete("/<path>", GateServer::methodNotAllowed);
                    }
                    default -> {
                        config.routes.patch("/", GateServer::methodNotAllowedOnRoot);
                        config.routes.patch("/<path>", GateServer::methodNotAllowed);
                    }
                }
            }
            config.routes.exception(ApiException.class, (e, ctx) -> {
                applySecurityHeaders(ctx);
                sendJson(ctx, e.status(), ApiService.error(e.code(), e.getMessage(), e.details()));
            });
            config.routes.exception(Exception.class, (e, ctx) -> {
                LOG.error("{}: {}", e.getClass().getName(), e.getMessage());
                applySecurityHeaders(ctx);
                sendJson(ctx, 500, ApiService.error("INTERNAL_ERROR", "Internal server error", null));
            });
            config.routes.error(500, ctx -> {
                applySecurityHeaders(ctx);
                sendJson(ctx, 500, ApiService.error("INTERNAL_ERROR", "Internal server error", null));
            });
        });
        app.start();
        int boundPort = app.port();
        return new Handle() {
            @Override
            public int port() {
                return boundPort;
            }

            @Override
            public void stop() {
                app.stop();
            }

            @Override
            public int cacheSize() {
                return runs.cacheSize();
            }

            @Override
            public List<String> routes() {
                return ROUTES;
            }
        };
    }

    private static void before(Context ctx) {
        applySecurityHeaders(ctx);
        String raw = rawPath(ctx);
        if (isTraversal(raw)) {
            throw ApiException.notFound("NOT_FOUND", "Route not found");
        }
        long declared = ctx.req().getContentLengthLong();
        if (declared > MAX_BODY_BYTES) {
            throw payloadTooLarge();
        }
        byte[] body = ctx.bodyAsBytes();
        if (body != null) {
            if (body.length > MAX_BODY_BYTES) {
                throw payloadTooLarge();
            }
            if (body.length > 0) {
                try {
                    MAPPER.readTree(body);
                } catch (IOException | RuntimeException e) {
                    throw new ApiException(400, "MALFORMED_JSON", "Request body is not valid JSON");
                }
            }
        }
    }

    private static ApiException payloadTooLarge() {
        return new ApiException(413, "PAYLOAD_TOO_LARGE",
                "Request body is larger than " + MAX_BODY_BYTES + " bytes");
    }

    private static boolean isTraversal(String rawPath) {
        String lower = rawPath.toLowerCase(Locale.ROOT);
        return rawPath.contains("..") || rawPath.contains("\\")
                || lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c")
                || lower.contains("%25") || lower.contains("%00");
    }

    private static String rawPath(Context ctx) {
        String uri = ctx.req().getRequestURI();
        if (uri == null) {
            return ctx.path();
        }
        int query = uri.indexOf('?');
        return query >= 0 ? uri.substring(0, query) : uri;
    }

    private static void applySecurityHeaders(Context ctx) {
        ctx.header("Content-Security-Policy", CSP);
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.header("Referrer-Policy", "no-referrer");
        String path = rawPath(ctx);
        if (path.equals(API_PREFIX) || path.startsWith(API_PREFIX + "/")) {
            ctx.header("Cache-Control", "no-store");
        }
    }

    private static void sendJson(Context ctx, int status, Map<String, Object> payload) {
        byte[] bytes = ApiService.json(payload);
        ctx.status(status);
        ctx.contentType("application/json");
        ctx.result(bytes);
    }

    private static void methodNotAllowedOnRoot(Context ctx) {
        throw new ApiException(405, "METHOD_NOT_ALLOWED", "Method not allowed for this route");
    }

    private static void methodNotAllowed(Context ctx) {
        String path = "/" + ctx.pathParam("path");
        if (matchesKnownApiPath(path)) {
            throw new ApiException(405, "METHOD_NOT_ALLOWED", "Method not allowed for this route");
        }
        throw ApiException.notFound("NOT_FOUND", "Route not found");
    }

    private static boolean matchesKnownApiPath(String path) {
        return path.matches("/api/meta")
                || path.matches("/api/airport")
                || path.matches("/api/scenarios/[^/]+")
                || path.matches("/api/runs/[^/]+/[^/]+/[^/]+")
                || path.matches("/api/compare/[^/]+/[^/]+");
    }

    private static String requirePreset(String raw) {
        if (raw == null || !raw.matches("[a-z-]{3,30}") || !Presets.ids().contains(raw)) {
            throw ApiException.notFound("SCENARIO_NOT_FOUND", "Unknown scenario preset");
        }
        return raw;
    }

    private static com.gateexpectations.scenario.Preset requirePresetObject(String id) {
        return Presets.require(id);
    }

    private static int parseSeed(String raw, Integer defaultSeed) {
        if (raw == null) {
            if (defaultSeed != null) {
                return defaultSeed;
            }
            throw ApiException.validation("seed must be an integer in 0..999999");
        }
        if (!raw.matches("-?[0-9]+")) {
            throw ApiException.validation("seed must be an integer in 0..999999");
        }
        long value;
        try {
            value = Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ApiException.validation("seed must be an integer in 0..999999");
        }
        if (value < 0 || value > 999999) {
            throw ApiException.validation("seed must be an integer in 0..999999");
        }
        return (int) value;
    }

    private static String requireStrategy(String raw) {
        if (raw == null || !ApiService.STRATEGIES.contains(raw)) {
            throw ApiException.validation("strategy must be one of static, greedy, dp");
        }
        return raw;
    }

    private static void serveStatic(Context ctx, String requested) {
        String path = requested == null ? "" : requested;
        if (path.isEmpty() || path.equals("/")) {
            path = "index.html";
        }
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.isEmpty() || path.contains("..") || path.contains("\\") || path.contains("\0")
                || path.contains("//")) {
            throw ApiException.notFound("NOT_FOUND", "Route not found");
        }
        byte[] data;
        try (InputStream in = GateServer.class.getResourceAsStream("/public/" + path)) {
            if (in == null) {
                throw ApiException.notFound("NOT_FOUND", "Route not found");
            }
            data = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("static resource read failed");
        }
        ctx.header("Cache-Control", "no-cache");
        ctx.status(200);
        ctx.contentType(contentType(path));
        ctx.result(data);
    }

    private static String contentType(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html")) {
            return "text/html; charset=utf-8";
        }
        if (lower.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (lower.endsWith(".js")) {
            return "text/javascript; charset=utf-8";
        }
        if (lower.endsWith(".json")) {
            return "application/json";
        }
        if (lower.endsWith(".woff2")) {
            return "font/woff2";
        }
        if (lower.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (lower.endsWith(".txt")) {
            return "text/plain; charset=utf-8";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".ico")) {
            return "image/x-icon";
        }
        return "application/octet-stream";
    }
}
