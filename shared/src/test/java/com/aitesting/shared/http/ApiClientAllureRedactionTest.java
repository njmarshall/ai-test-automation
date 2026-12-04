package com.aitesting.shared.http;

import com.sun.net.httpserver.HttpServer;
import io.qameta.allure.Allure;
import io.qameta.allure.AllureExternalKey;
import io.qameta.allure.AllureLifecycle;
import io.qameta.allure.AllureResultsWriter;
import io.qameta.allure.AllureThreadBinding;
import io.qameta.allure.model.TestResult;
import io.qameta.allure.model.TestResultContainer;
import io.restassured.RestAssured;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Allure report is published on GitHub Pages, so credentials sent by
 * {@link ApiClient} must never be written to allure-results.
 *
 * Sends a request with fake Authorization and api_key headers through
 * {@link ApiClient#allureFilter()} to a local JDK HttpServer, captures every
 * attachment Allure writes in memory, and checks that neither value is in them.
 * Removing the configureHttpExchange(...) masking makes this test fail:
 * Allure 3 does not redact api_key by default.
 */
class ApiClientAllureRedactionTest {

    private static final String FAKE_BEARER = "fake-token-abc123";
    private static final String FAKE_API_KEY = "fake-apikey-xyz789";

    private final Map<String, String> attachments = new ConcurrentHashMap<>();
    private AllureLifecycle originalLifecycle;
    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        originalLifecycle = Allure.getLifecycle();
        Allure.setLifecycle(new AllureLifecycle(new InMemoryWriter()));

        server = HttpServer.create(
            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/pet/1", exchange -> {
            byte[] body = "{\"id\":1}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        Allure.setLifecycle(originalLifecycle);
    }

    @Test
    void credentialHeadersAreRedactedInHttpExchangeAttachment() {
        AllureLifecycle lifecycle = Allure.getLifecycle();
        AllureExternalKey key = AllureExternalKey.random(getClass());
        lifecycle.scheduleTest(key, new TestResult()
            .setUuid(UUID.randomUUID().toString())
            .setName("redaction"));
        lifecycle.startTest(key);
        try (AllureThreadBinding ignored = lifecycle.bind(key)) {
            RestAssured.given()
                .filter(ApiClient.allureFilter())
                .baseUri("http://localhost:" + server.getAddress().getPort())
                .header("Authorization", "Bearer " + FAKE_BEARER)
                .header("api_key", FAKE_API_KEY)
                .get("/pet/1")
                .then().statusCode(200);
        } finally {
            lifecycle.stopTest(key);
            lifecycle.writeTest(key);
        }

        // Guard against a vacuous pass: the exchange attachment was written
        // and it does contain both header names.
        assertFalse(attachments.isEmpty(), "no Allure attachment was written");
        String all = String.join("\n", attachments.values());
        assertTrue(all.contains("Authorization") && all.contains("api_key"),
            "HTTP exchange attachment should list both headers: " + all);

        assertFalse(all.contains(FAKE_BEARER),
            "Bearer token must be masked in Allure attachments: " + all);
        assertFalse(all.contains(FAKE_API_KEY),
            "api_key must be masked in Allure attachments: " + all);
    }

    /** Keeps attachment contents in memory instead of writing files. */
    private final class InMemoryWriter implements AllureResultsWriter {
        @Override public void write(TestResult testResult) { }
        @Override public void write(TestResultContainer container) { }
        @Override public void write(String source, InputStream content) {
            try {
                attachments.put(source,
                    new String(content.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
