package com.aitesting.shared.ai;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.aitesting.shared.config.BaseConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * GenerationMetricsTest — per-call run metrics and run-metrics.json.
 * The model is a FakeLlmClient and the clock is fake, so there is no
 * network call, no API key, and latencies are exact.
 */
@DisplayName("Generation run metrics")
class GenerationMetricsTest {

    private static final String PROJECT = "petstore";
    private static final String PACKAGE = "com.aitesting.api.aigenerated.petstore";

    /** Three tags, so the generator makes three calls. */
    private static final String TAGGED_SPEC = """
        {
          "swagger": "2.0",
          "info": {"title": "Metrics"},
          "paths": {
            "/pet": {"post": {"tags": ["pet"]}},
            "/store/order": {"post": {"tags": ["store"]}},
            "/user": {"post": {"tags": ["user"]}}
          }
        }
        """;

    private static final Map<String, String> PRICES = Map.of(
            LlmPrices.INPUT_ENV, "3",
            LlmPrices.OUTPUT_ENV, "15");

    @TempDir
    Path tempDir;

    private final Logger runnerLog = (Logger) LoggerFactory.getLogger(TestGeneratorRunner.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        runnerLog.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        runnerLog.detachAppender(logs);
    }

    private static String fenced(String pkg, String className, String body) {
        return "```java\npackage " + pkg + ";\n\nimport org.testng.annotations.Test;\n\npublic class "
                + className + " {\n    @Test\n    public void works() {" + body + "}\n}\n```\n";
    }

    /** pet: accepted. store: wrong package. user: cut off at max_tokens. */
    private static LlmResponse scriptedReply(LlmRequest request) {
        String prompt = request.user();
        if (prompt.contains("named PetApiGeneratedTests")) {
            return new LlmResponse(fenced(PACKAGE, "PetApiGeneratedTests", ""), "end_turn", 1000, 400);
        }
        if (prompt.contains("named StoreApiGeneratedTests")) {
            return new LlmResponse(fenced("com.wrong", "StoreApiGeneratedTests", ""), "end_turn", 2000, 500);
        }
        return new LlmResponse("```java\npackage x;", "max_tokens", 3000, 8192);
    }

    /** A generator whose clock moves 250 ms, 500 ms, 750 ms ... between start and end of each call. */
    private TestGenerator generator(LlmClient client) {
        TestGenerator generator = new TestGenerator(client, tempDir.resolve("out"));
        AtomicLong now = new AtomicLong();
        AtomicLong reads = new AtomicLong();
        generator.nanoClock = () -> {
            long n = reads.incrementAndGet();
            // odd reads start a call, even reads end it: call k takes k * 250 ms
            if (n % 2 == 0) now.addAndGet(TimeUnit.MILLISECONDS.toNanos(250 * (n / 2)));
            return now.get();
        };
        return generator;
    }

    private Path specFile() throws IOException {
        Path spec = tempDir.resolve("spec.json");
        Files.writeString(spec, TAGGED_SPEC);
        return spec;
    }

    private JsonNode runAndReadJson(Map<String, String> env) throws IOException {
        Path metricsFile = tempDir.resolve("target/ai-generation/run-metrics.json");
        TestGenerator generator = generator(new TestGeneratorTest.FakeLlmClient(GenerationMetricsTest::scriptedReply));
        int code = TestGeneratorRunner.run(new String[] {specFile().toString(), PROJECT},
                () -> generator, metricsFile, env::get);
        assertEquals(0, code, "pet class should be accepted");
        assertTrue(Files.exists(metricsFile), "run-metrics.json not written");
        return new ObjectMapper().readTree(metricsFile.toFile());
    }

    private boolean logged(String text) {
        return logs.list.stream().anyMatch(e -> e.getFormattedMessage().contains(text));
    }

    @Test
    @DisplayName("totals are the sums of the per-call rows")
    void totalsAddUp() throws IOException {
        TestGenerator generator = generator(new TestGeneratorTest.FakeLlmClient(GenerationMetricsTest::scriptedReply));
        GenerationResult result = generator.generateFromSpecString(TAGGED_SPEC, PROJECT);
        GenerationMetrics m = generator.metrics();

        assertEquals(3, m.totalCalls());
        assertEquals(1000 + 2000 + 3000, m.totalInputTokens());
        assertEquals(400 + 500 + 8192, m.totalOutputTokens());
        assertEquals(250 + 500 + 750, m.totalLatencyMs());
        assertEquals(1, m.totalAccepted());
        assertEquals(2, m.totalRejected());
        assertEquals(Map.of(GenerationMetrics.MAX_TOKENS, 1, GenerationMetrics.WRONG_PACKAGE, 1),
                m.rejectionsByReason());
        assertEquals(new GenerationResult(m.totalAccepted(), m.totalRejected()), result,
                "metrics must agree with GenerationResult");

        GenerationMetrics.Call pet = m.calls().get(0);
        assertEquals("pet", pet.tag());
        assertEquals(BaseConfig.LLM_MODEL, pet.model());
        assertEquals(1000, pet.inputTokens());
        assertEquals(400, pet.outputTokens());
        assertEquals(250, pet.latencyMs());
        assertEquals("end_turn", pet.stopReason());
        assertEquals(1, pet.accepted());
        assertEquals(0, pet.rejected());
        assertEquals("max_tokens", m.calls().get(2).stopReason());
    }

    @Test
    @DisplayName("a rejected reply is counted with its reason")
    void rejectedReply_countedWithReason() throws IOException {
        String bad = fenced(PACKAGE, "PetTests", "long id = TestDataFactory.nonExistentId();");
        TestGenerator generator = generator(new TestGeneratorTest.FakeLlmClient(new LlmResponse(bad, "end_turn", 10, 20)));
        generator.generateFromSpecString("{\"openapi\":\"3.0.0\"}", PROJECT);

        GenerationMetrics.Call call = generator.metrics().calls().get(0);
        assertNull(call.tag(), "whole-spec call has no tag");
        assertEquals(0, call.accepted());
        assertEquals(1, call.rejected());
        assertEquals(1, call.rejections().size());
        assertEquals(GenerationMetrics.FORBIDDEN_PATTERN, call.rejections().get(0).reason());
        assertTrue(call.rejections().get(0).detail().contains("nonExistentId()"), call.rejections().get(0).detail());
        assertEquals(Map.of(GenerationMetrics.FORBIDDEN_PATTERN, 1), generator.metrics().rejectionsByReason());
    }

    @Test
    @DisplayName("cost is null and 'cost unknown' is logged when prices are unset")
    void costNull_whenPricesUnset() throws IOException {
        JsonNode json = runAndReadJson(Map.of());

        assertTrue(json.get("total_cost_usd").isNull(), json.toPrettyString());
        json.get("calls").forEach(c -> assertTrue(c.get("cost_usd").isNull(), c.toPrettyString()));
        assertTrue(json.get("pricing").get("input_usd_per_mtok").isNull());
        assertTrue(logged("cost unknown: set LLM_*_PRICE_PER_MTOK"), "missing cost-unknown log line");
    }

    @Test
    @DisplayName("cost is input*price + output*price per million tokens when prices are set")
    void costCorrect_whenPricesSet() throws IOException {
        JsonNode json = runAndReadJson(PRICES);

        // (6000 * 3 + 9092 * 15) / 1,000,000 = (18000 + 136380) / 1e6 = 0.15438
        assertEquals("0.15438", json.get("total_cost_usd").asText());
        // pet call: (1000 * 3 + 400 * 15) / 1e6 = 0.009
        assertEquals("0.009", json.get("calls").get(0).get("cost_usd").asText());
        assertEquals("3", json.get("pricing").get("input_usd_per_mtok").asText());
        assertTrue(logged("Cost: $0.15438 USD"), "missing cost log line");
    }

    @Test
    @DisplayName("run-metrics.json holds per-call rows and totals")
    void runMetricsJson_hasRowsAndTotals() throws IOException {
        JsonNode json = runAndReadJson(Map.of());

        assertEquals(PROJECT, json.get("project").asText());
        assertEquals(3, json.get("total_calls").asInt());
        assertEquals(6000, json.get("total_input_tokens").asLong());
        assertEquals(9092, json.get("total_output_tokens").asLong());
        assertEquals(1500, json.get("total_latency_ms").asLong());
        assertEquals(1, json.get("total_accepted").asInt());
        assertEquals(2, json.get("total_rejected").asInt());
        assertEquals(1, json.get("rejections_by_reason").get("wrong_package").asInt());
        assertEquals(3, json.get("calls").size());
        JsonNode store = json.get("calls").get(1);
        assertEquals("store", store.get("tag").asText());
        assertEquals("wrong_package", store.get("rejections").get(0).get("reason").asText());
        assertTrue(logged("Run metrics: 3 LLM call(s)"), "missing summary log line");
    }

    @Test
    @DisplayName("prices: unset, one missing, or invalid gives null; set gives exact cost")
    void prices_fromEnv() {
        assertNull(LlmPrices.fromEnv(Map.<String, String>of()::get));
        assertNull(LlmPrices.fromEnv(Map.of(LlmPrices.INPUT_ENV, "3")::get));
        assertNull(LlmPrices.fromEnv(Map.of(LlmPrices.INPUT_ENV, "abc", LlmPrices.OUTPUT_ENV, "15")::get));
        assertNull(LlmPrices.fromEnv(Map.of(LlmPrices.INPUT_ENV, "-1", LlmPrices.OUTPUT_ENV, "15")::get));

        LlmPrices prices = LlmPrices.fromEnv(Map.of(LlmPrices.INPUT_ENV, " 0.80 ", LlmPrices.OUTPUT_ENV, "4")::get);
        assertNotNull(prices);
        assertEquals(0, new BigDecimal("0.0048").compareTo(prices.cost(1000, 1000)));
    }
}
