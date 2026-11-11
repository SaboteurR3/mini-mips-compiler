package ge.tsu.minic;

import ge.tsu.minic.web.WebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The playground's server, over real HTTP on a free port. */
class WebServerTest {

    private WebServer server;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws IOException {
        server = new WebServer(0); // any free port
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private String post(String path, String... keysAndValues) throws Exception {
        StringBuilder form = new StringBuilder();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            if (form.length() > 0) {
                form.append('&');
            }
            form.append(keysAndValues[i]).append('=').append(URLEncoder.encode(keysAndValues[i + 1], StandardCharsets.UTF_8));
        }
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form.toString())).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElse(""));
        return response.body();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.port() + path);
    }

    @Test
    void servesThePage() throws Exception {
        HttpResponse<String> page = get("/");
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("minic playground"));
        assertEquals(404, get("/nope").statusCode());
    }

    @Test
    void listsTheExamplesFromTheJar() throws Exception {
        String body = get("/api/examples").body();
        assertTrue(body.startsWith("[{\"name\":\"hello\""), body);
        assertTrue(body.contains("\"name\":\"fizzbuzz\""), body);
    }

    @Test
    void compilesToAssembly() throws Exception {
        String body = post("/api/compile", "source", "x = 1 + 2");
        assertTrue(body.startsWith("{\"ok\":true,\"asm\":\""), body);
        assertTrue(body.contains("v_x:"), body);
    }

    @Test
    void returnsCompileErrorsWithTheirPlace() throws Exception {
        String body = post("/api/compile", "source", "x = 1\ny = z");
        assertTrue(body.contains("\"ok\":false"), body);
        assertTrue(body.contains("\"line\":2,\"column\":5"), body);
        assertTrue(body.contains("used before it gets a value"), body);
    }

    @Test
    void runsWithInputAndReturnsTraceAndVariables() throws Exception {
        String body = post("/api/run", "source", "read n\nsq = n * n\nprint \"square:\", sq", "input", "7\n");
        assertTrue(body.contains("\"ok\":true"), body);
        assertTrue(body.contains("\"output\":\"square: 49\\n\""), body);
        assertTrue(body.contains("\"variables\":{\"n\":7,\"sq\":49}"), body);
        assertTrue(body.contains("\"instruction\":\"mul     $t0, $t0, $t1\""), body);
    }

    @Test
    void reportsRuntimeErrorsButKeepsTheOutputSoFar() throws Exception {
        String body = post("/api/run", "source", "print \"before\"\nx = 0\nprint 1 / x");
        assertTrue(body.contains("\"ok\":false"), body);
        assertTrue(body.contains("\"output\":\"before\\n\""), body);
        assertTrue(body.contains("\"kind\":\"runtime\",\"line\":3,\"message\":\"division by zero\""), body);
    }

    @Test
    void stopsEndlessLoops() throws Exception {
        String body = post("/api/run", "source", "x = 1\nwhile x do\n x = 1\nend");
        assertTrue(body.contains("endless loop"), body);
        assertTrue(body.contains("\"traceHidden\":"), body);
    }

    @Test
    void onlyAcceptsPostForActions() throws Exception {
        assertEquals(405, get("/api/run").statusCode());
    }
}
