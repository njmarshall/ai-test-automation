package com.aitesting.util.api;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.github.tomakehurst.wiremock.client.WireMock.*;

/**
 * WireMockHelper — one WireMock server per test class, on a free port.
 *
 * ═══════════════════════════════════════════════════════════════════════
 * LOCATION: api/src/test/java — NOT shared/
 * ═══════════════════════════════════════════════════════════════════════
 *
 * WireMock is a test-scoped dependency used only by industry capstones
 * (insurance, Healthcare, Payment) that don't have public APIs.
 * It belongs in api/ not shared/ because:
 *   → shared/ compiles to a jar used by all projects
 *   → WireMock is test-only — no place in production shared library
 *   → api/pom.xml holds the WireMock dependency (test scope)
 *
 * ═══════════════════════════════════════════════════════════════════════
 * WHY ONE INSTANCE PER CLASS (safe for parallel classes)
 * ═══════════════════════════════════════════════════════════════════════
 *
 * This used to be one static server on fixed port 8089, shared by all five
 * WireMock test classes. Each class called reset() in @BeforeMethod and
 * stop() in @AfterClass, so two classes running at the same time could
 * wipe or stop each other's stubs. Stubs also went through the static
 * WireMock client (WireMock.stubFor / configureFor), which is one global
 * client for the whole JVM.
 *
 * Now each test class owns its own instance:
 *   → its own WireMockServer on a dynamic free port (no fixed port, no
 *     "Failed to bind" when classes overlap)
 *   → stubs go through that server (server.stubFor), never the static client
 *   → reset() and stop() only touch that class's server
 *
 * ═══════════════════════════════════════════════════════════════════════
 * USAGE
 * ═══════════════════════════════════════════════════════════════════════
 *
 *   private WireMockHelper wireMock;
 *   private ApiClient api;
 *
 *   @BeforeClass
 *   public void setUp() {
 *       wireMock = WireMockHelper.startFor(getClass());
 *       api = ApiClientFactory.forWireMock(wireMock.port());
 *   }
 *
 *   @BeforeMethod
 *   public void resetStubs() { wireMock.reset(); }
 *
 *   @AfterClass
 *   public void tearDown() { if (wireMock != null) wireMock.stop(); }
 *
 *   // In a test:
 *   wireMock.stubPost("/quotes", 200, responseBody);
 *   wireMock.stubGet("/quotes/MISSING", 404, errorJson);
 */
public final class WireMockHelper {

    private static final Logger log =
        LoggerFactory.getLogger(WireMockHelper.class);

    private final WireMockServer server;
    private final String owner;

    private WireMockHelper(String owner) {
        this.owner = owner;
        this.server = new WireMockServer(
            WireMockConfiguration.wireMockConfig()
                .dynamicPort()
                .notifier(new WireMockSlf4jNotifier())
        );
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    /**
     * Creates and starts a new WireMock server on a free port for one test
     * class. Call from @BeforeClass and keep the returned instance in the
     * test class.
     *
     * @param testClass the owning test class (used in log lines only)
     */
    public static WireMockHelper startFor(Class<?> testClass) {
        WireMockHelper helper = new WireMockHelper(testClass.getSimpleName());
        helper.server.start();
        log.info("WireMock server started on port {} for {}",
            helper.port(), helper.owner);
        return helper;
    }

    /** Stops this server. Call from @AfterClass. */
    public void stop() {
        if (server.isRunning()) {
            int port = server.port();
            server.stop();
            log.info("WireMock server on port {} for {} stopped", port, owner);
        }
    }

    /**
     * Resets all stubs, scenarios and request history on this server only.
     * Call from @BeforeMethod to ensure clean state per test.
     */
    public void reset() {
        if (server.isRunning()) {
            server.resetAll();
            log.debug("WireMock stubs reset for {}", owner);
        }
    }

    /** The port this server listens on (chosen by the OS at start). */
    public int port() {
        return server.port();
    }

    /** Base URL of this server, e.g. http://localhost:54321 */
    public String baseUrl() {
        return server.baseUrl();
    }

    /** Returns true if this server is running. */
    public boolean isRunning() {
        return server.isRunning();
    }

    // ── Stubbing helpers (all go through this instance's server) ──────────────

    /** Stub a POST endpoint. */
    public void stubPost(String path, int statusCode, String responseBody) {
        server.stubFor(post(urlEqualTo(path))
            .willReturn(jsonResponseOf(statusCode, responseBody)));
        log.debug("Stubbed POST {} → {} ({})", path, statusCode, owner);
    }

    /** Stub a GET endpoint. */
    public void stubGet(String path, int statusCode, String responseBody) {
        server.stubFor(get(urlEqualTo(path))
            .willReturn(jsonResponseOf(statusCode, responseBody)));
        log.debug("Stubbed GET {} → {} ({})", path, statusCode, owner);
    }

    /** Stub a PATCH endpoint. */
    public void stubPatch(String path, int statusCode, String responseBody) {
        server.stubFor(patch(urlEqualTo(path))
            .willReturn(jsonResponseOf(statusCode, responseBody)));
        log.debug("Stubbed PATCH {} → {} ({})", path, statusCode, owner);
    }

    /** Stub a DELETE endpoint. */
    public void stubDelete(String path, int statusCode, String responseBody) {
        server.stubFor(delete(urlEqualTo(path))
            .willReturn(jsonResponseOf(statusCode, responseBody)));
        log.debug("Stubbed DELETE {} → {} ({})", path, statusCode, owner);
    }

    /**
     * Stub async polling — first N calls return processing body,
     * then final call returns complete body.
     *
     * @param path            polling endpoint path
     * @param processingBody  JSON body while processing
     * @param finalBody       JSON body when complete
     * @param processingCount number of processing responses before final
     */
    public void stubPolling(
            String path,
            String processingBody,
            String finalBody,
            int processingCount) {

        for (int i = 0; i < processingCount; i++) {
            server.stubFor(get(urlEqualTo(path))
                .inScenario("polling-" + path)
                .whenScenarioStateIs(i == 0 ? "Started" : "poll-" + i)
                .willReturn(jsonResponseOf(200, processingBody))
                .willSetStateTo(i == processingCount - 1
                    ? "complete" : "poll-" + (i + 1)));
        }

        server.stubFor(get(urlEqualTo(path))
            .inScenario("polling-" + path)
            .whenScenarioStateIs("complete")
            .willReturn(jsonResponseOf(200, finalBody)));

        log.debug("Stubbed polling for {} ({} steps, {})",
            path, processingCount, owner);
    }

    /** Stub a slow GET response to test timeout handling. */
    public void stubWithDelay(
            String path, int statusCode,
            String responseBody, int delayMs) {
        server.stubFor(get(urlEqualTo(path))
            .willReturn(jsonResponseOf(statusCode, responseBody)
                .withFixedDelay(delayMs)));
        log.debug("Stubbed slow GET {} → {}ms delay ({})", path, delayMs, owner);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder
            jsonResponseOf(int statusCode, String body) {
        return aResponse()
            .withStatus(statusCode)
            .withHeader("Content-Type", "application/json")
            .withBody(body);
    }

    // ── SLF4J notifier ────────────────────────────────────────────────────────

    /**
     * Routes WireMock internal logging through SLF4J
     * so it respects logback-test.xml configuration.
     */
    private static class WireMockSlf4jNotifier
            implements com.github.tomakehurst.wiremock.common.Notifier {

        private static final Logger wmLog =
            LoggerFactory.getLogger("WireMock");

        @Override public void info(String message)  { wmLog.debug(message); }
        @Override public void error(String message) { wmLog.error(message); }
        @Override public void error(String message, Throwable t) {
            wmLog.error(message, t);
        }
    }
}
