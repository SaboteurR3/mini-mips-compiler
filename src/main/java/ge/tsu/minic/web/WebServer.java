package ge.tsu.minic.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import ge.tsu.minic.CompileError;
import ge.tsu.minic.Compiler;
import ge.tsu.minic.runner.MipsError;
import ge.tsu.minic.runner.MipsRunner;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * The playground in the browser: write Mini on the left, see the MIPS on the right, run it.
 * Uses the JDK's own HTTP server and listens on localhost only.
 *
 * <pre>
 * GET  /               the page
 * GET  /api/examples   the example programs
 * POST /api/compile    source           → assembly, or the compile error
 * POST /api/run        source, input    → output, trace, variables, or the error
 * </pre>
 */
public final class WebServer {

    private static final List<String> EXAMPLES =
            List.of("hello", "sum", "factorial", "gcd", "fizzbuzz", "primes", "errors");
    /** Enough for every example; an endless loop stops here instead of hanging the page. */
    private static final long MAX_STEPS = 2_000_000;
    /** The browser would choke on millions of trace rows. */
    private static final int MAX_TRACE_ROWS = 5_000;

    private final HttpServer server;

    public WebServer(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.createContext("/", this::page);
        server.createContext("/api/examples", exchange -> send(exchange, 200, "application/json", examples()));
        server.createContext("/api/compile", exchange -> post(exchange, form -> compile(form.get("source"))));
        server.createContext("/api/run", exchange -> post(exchange,
                form -> run(form.get("source"), form.getOrDefault("input", ""))));
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    // ---- endpoints ----

    private void page(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestURI().getPath().equals("/")) {
            send(exchange, 404, "text/plain; charset=utf-8", "Not found");
            return;
        }
        try (InputStream in = WebServer.class.getResourceAsStream("/web/index.html")) {
            send(exchange, 200, "text/html; charset=utf-8", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    static String compile(String source) {
        if (source == null) {
            return Json.object("ok", false, "error", Json.raw(Json.object("message", "no source")));
        }
        try {
            return Json.object("ok", true, "asm", Compiler.compile(source));
        } catch (CompileError e) {
            return Json.object("ok", false, "error", compileError(e, source));
        }
    }

    static String run(String source, String input) {
        if (source == null) {
            return Json.object("ok", false, "error", Json.raw(Json.object("message", "no source")));
        }
        String asm;
        try {
            asm = Compiler.compile(source);
        } catch (CompileError e) {
            return Json.object("ok", false, "error", compileError(e, source));
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        List<String> trace = new ArrayList<>();
        int[] hidden = {0};
        MipsRunner runner = new MipsRunner(asm, new BufferedReader(new StringReader(input)), out)
                .withMaxSteps(MAX_STEPS)
                .tracingTo((line, instruction, effect) -> {
                    if (trace.size() < MAX_TRACE_ROWS) {
                        trace.add(Json.object("line", line, "instruction", instruction, "effect", effect));
                    } else {
                        hidden[0]++;
                    }
                });
        String error = null;
        try {
            runner.run();
        } catch (MipsError e) {
            error = Json.object("kind", "runtime", "line", e.sourceLine(), "message", e.getMessage());
        }
        return Json.object(
                "ok", error == null,
                "asm", asm,
                "output", bytes.toString(StandardCharsets.UTF_8),
                "steps", runner.steps(),
                "trace", Json.raw("[" + String.join(",", trace) + "]"),
                "traceHidden", hidden[0],
                "variables", Json.map(runner.variables()),
                "registers", Json.map(runner.nonZeroRegisters()),
                "error", error == null ? null : Json.raw(error));
    }

    private static Object compileError(CompileError e, String source) {
        return Json.raw(Json.object("kind", "compile", "line", e.line(), "column", e.column(),
                "message", e.getMessage(), "formatted", e.format(source)));
    }

    private static String examples() {
        List<String> items = new ArrayList<>();
        for (String name : EXAMPLES) {
            try (InputStream in = WebServer.class.getResourceAsStream("/examples/" + name + ".mini")) {
                if (in != null) {
                    items.add(Json.object("name", name, "source", new String(in.readAllBytes(), StandardCharsets.UTF_8)));
                }
            } catch (IOException e) {
                // skip an unreadable example
            }
        }
        return "[" + String.join(",", items) + "]";
    }

    // ---- HTTP helpers ----

    private interface FormHandler {
        String handle(Map<String, String> form);
    }

    private static void post(HttpExchange exchange, FormHandler handler) throws IOException {
        if (!exchange.getRequestMethod().equals("POST")) {
            exchange.getResponseHeaders().set("Allow", "POST");
            send(exchange, 405, "text/plain; charset=utf-8", "Use POST");
            return;
        }
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        send(exchange, 200, "application/json", handler.handle(parseForm(body)));
    }

    /** {@code application/x-www-form-urlencoded}, as the browser's URLSearchParams sends it. */
    static Map<String, String> parseForm(String body) {
        Map<String, String> form = new HashMap<>();
        for (String pair : body.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            form.put(key, value);
        }
        return form;
    }

    private static void send(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
