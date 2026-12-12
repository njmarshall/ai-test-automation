package com.aitesting.shared.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * GenerationEvaluatorTest — evaluation by execution, from Surefire XML
 * fixtures in src/test/resources/surefire-fixtures. No network, no API key.
 */
@DisplayName("Generated test evaluation")
class GenerationEvaluatorTest {

    private static final String PROJECT = "petstore";
    private static final String PET = "com.aitesting.api.aigenerated.petstore.PetApiGeneratedTests";
    private static final String LOCAL = "http://localhost:8080/v2";
    private static final Instant AT = Instant.parse("2026-12-11T12:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper();

    @TempDir
    Path tempDir;

    private static Path fixture(String name) {
        try {
            return Path.of(GenerationEvaluatorTest.class.getResource("/surefire-fixtures/" + name).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static GenerationEvaluator.Evaluation evaluate(String fixture, String project) throws IOException {
        return GenerationEvaluator.evaluate(fixture(fixture), project, LOCAL, AT);
    }

    // ── Counting ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("all pass: run 3, passed 3, pass_rate 1.0000, one row per class")
    void allPass() throws IOException {
        GenerationEvaluator.Evaluation e = evaluate("all-pass", PROJECT);

        assertEquals(3, e.run());
        assertEquals(3, e.passed());
        assertEquals(0, e.failed() + e.errors() + e.skipped());
        assertEquals(new BigDecimal("1.0000"), e.passRate());
        assertEquals(List.of(PET, "com.aitesting.api.aigenerated.petstore.StoreApiGeneratedTests"),
                e.classes().stream().map(GenerationEvaluator.ClassResult::className).toList());
        assertEquals(2, e.classes().get(0).run());
        assertTrue(e.classes().get(0).failures().isEmpty());
    }

    @Test
    @DisplayName("mixed: failure, error and skipped are told apart; pass_rate = passed / run")
    void mixed() throws IOException {
        GenerationEvaluator.Evaluation e = evaluate("mixed", PROJECT);

        // createPet_returns200 is also in TEST-TestSuite.xml: counted once.
        // StoreTests in TEST-TestSuite.xml is not generated: ignored.
        assertEquals(1, e.classes().size());
        GenerationEvaluator.ClassResult pet = e.classes().get(0);
        assertEquals(PET, pet.className());
        assertEquals(5, pet.run());
        assertEquals(2, pet.passed());
        assertEquals(1, pet.failed());
        assertEquals(1, pet.errors());
        assertEquals(1, pet.skipped());
        assertEquals(new BigDecimal("0.4000"), e.passRate());

        assertEquals(List.of(
                new GenerationEvaluator.Failure("getPet_unknownId_returns200", "failure",
                        "expected [200] but found [404]"),
                // no message attribute: first non-blank line of the element text
                new GenerationEvaluator.Failure("updatePet_crashes", "error",
                        "java.lang.NullPointerException: Cannot invoke \"String.length()\" because \"name\" is null")),
                pet.failures());
    }

    @Test
    @DisplayName("no matching classes: run 0 and pass_rate null")
    void noMatchingClasses() throws IOException {
        GenerationEvaluator.Evaluation e = evaluate("other-packages", PROJECT);

        assertEquals(0, e.run());
        assertTrue(e.classes().isEmpty());
        assertNull(e.passRate());
        Map<String, Object> map = e.toMap();
        assertTrue(map.containsKey("pass_rate"));
        assertNull(map.get("pass_rate"));
    }

    @Test
    @DisplayName("other packages are ignored: hand-written tests, other projects, look-alike project names")
    void otherPackagesIgnored() throws IOException {
        // other-packages holds com.aitesting.petstore.api.PetTests (gate), aigenerated.fhir
        // and aigenerated.petstore2. Only fhir counts when the project is fhir.
        GenerationEvaluator.Evaluation e = evaluate("other-packages", "fhir");

        assertEquals(1, e.run());
        assertEquals(1, e.passed());
        assertEquals(List.of("com.aitesting.api.aigenerated.fhir.PatientGeneratedTests"),
                e.classes().stream().map(GenerationEvaluator.ClassResult::className).toList());
    }

    @Test
    @DisplayName("missing reports folder: run 0, no exception")
    void missingReportsFolder() throws IOException {
        GenerationEvaluator.Evaluation e =
                GenerationEvaluator.evaluate(tempDir.resolve("absent"), PROJECT, LOCAL, AT);
        assertEquals(0, e.run());
        assertNull(e.passRate());
    }

    @Test
    @DisplayName("pass rate: 4 decimals, half-up; null when nothing ran")
    void passRateMath() {
        assertEquals("0.6667", GenerationEvaluator.passRate(2, 3).toPlainString());
        assertEquals("0.3333", GenerationEvaluator.passRate(1, 3).toPlainString());
        assertEquals("0.0000", GenerationEvaluator.passRate(0, 4).toPlainString());
        assertEquals("1.0000", GenerationEvaluator.passRate(7, 7).toPlainString());
        assertNull(GenerationEvaluator.passRate(0, 0));
    }

    // ── run-metrics.json ─────────────────────────────────────────────────────

    @Test
    @DisplayName("merge keeps the existing generation data and adds \"evaluation\"")
    void mergeKeepsGenerationData() throws IOException {
        Path file = tempDir.resolve("run-metrics.json");
        Files.writeString(file, """
            {
              "generated_at": "2026-12-11T11:00:00Z",
              "project": "petstore",
              "total_calls": 3,
              "total_accepted": 2,
              "rejections_by_reason": {"does_not_compile": 1},
              "total_cost_usd": null,
              "calls": [{"tag": "pet", "input_tokens": 1200, "accepted": 1}]
            }
            """);
        JsonNode before = mapper.readTree(file.toFile());

        assertTrue(GenerationEvaluator.merge(file, evaluate("mixed", PROJECT)));

        JsonNode after = mapper.readTree(file.toFile());
        List<String> keys = new ArrayList<>();
        after.fieldNames().forEachRemaining(keys::add);
        assertEquals(List.of("generated_at", "project", "total_calls", "total_accepted",
                "rejections_by_reason", "total_cost_usd", "calls", "evaluation"), keys);
        before.fields().forEachRemaining(f -> assertEquals(f.getValue(), after.get(f.getKey()), f.getKey()));

        JsonNode ev = after.get("evaluation");
        assertEquals(LOCAL, ev.get("evaluated_against").asText());
        assertEquals("2026-12-11T12:00:00Z", ev.get("evaluated_at").asText());
        assertEquals(5, ev.get("total_run").asInt());
        assertEquals(2, ev.get("total_passed").asInt());
        assertEquals(1, ev.get("total_failed").asInt());
        assertEquals(1, ev.get("total_errors").asInt());
        assertEquals(1, ev.get("total_skipped").asInt());
        assertEquals("0.4000", ev.get("pass_rate").asText());
        JsonNode cls = ev.get("classes").get(0);
        assertEquals(PET, cls.get("class").asText());
        assertEquals("failure", cls.get("failures").get(0).get("kind").asText());
        assertEquals("getPet_unknownId_returns200", cls.get("failures").get(0).get("method").asText());
    }

    @Test
    @DisplayName("merge twice replaces the evaluation, never duplicates it")
    void mergeReplacesEvaluation() throws IOException {
        Path file = tempDir.resolve("run-metrics.json");
        Files.writeString(file, "{\"project\": \"petstore\"}");

        GenerationEvaluator.merge(file, evaluate("mixed", PROJECT));
        GenerationEvaluator.merge(file, evaluate("all-pass", PROJECT));

        JsonNode after = mapper.readTree(file.toFile());
        assertEquals(2, after.size());
        assertEquals("1.0000", after.get("evaluation").get("pass_rate").asText());
    }

    @Test
    @DisplayName("missing run-metrics.json: writes an evaluation-only file and returns false")
    void mergeMissingFile() throws IOException {
        Path file = tempDir.resolve("target/ai-generation/run-metrics.json");

        assertFalse(GenerationEvaluator.merge(file, evaluate("other-packages", PROJECT)));

        JsonNode after = mapper.readTree(file.toFile());
        assertEquals(1, after.size());
        assertEquals(0, after.get("evaluation").get("total_run").asInt());
        assertTrue(after.get("evaluation").get("pass_rate").isNull());
    }

    @Test
    @DisplayName("run-metrics.json that is not a JSON object is not overwritten")
    void mergeRefusesNonObject() throws IOException {
        Path file = tempDir.resolve("run-metrics.json");
        Files.writeString(file, "[1, 2]");

        assertThrows(IOException.class, () -> GenerationEvaluator.merge(file, evaluate("all-pass", PROJECT)));
        assertEquals("[1, 2]", Files.readString(file));
    }

    // ── Runner ───────────────────────────────────────────────────────────────

    private int runRunner(String fixture, Path metrics, Map<String, String> env) {
        String[] args = {PROJECT, fixture(fixture).toString(), metrics.toString()};
        return GenerationEvaluationRunner.run(args, env::get, () -> AT);
    }

    @Test
    @DisplayName("runner: exit 0 and evaluated_against is BASE_URL")
    void runnerRecords() throws IOException {
        Path metrics = tempDir.resolve("run-metrics.json");
        assertEquals(0, runRunner("mixed", metrics, Map.of("BASE_URL", LOCAL)));
        assertEquals(LOCAL, mapper.readTree(metrics.toFile()).get("evaluation").get("evaluated_against").asText());
    }

    @Test
    @DisplayName("runner: EVAL_MIN_PASS_RATE above the pass rate gives exit 4, evaluation still written")
    void runnerBelowThreshold() {
        Path metrics = tempDir.resolve("run-metrics.json");
        assertEquals(GenerationEvaluationRunner.EXIT_BELOW_THRESHOLD,
                runRunner("mixed", metrics, Map.of("BASE_URL", LOCAL, "EVAL_MIN_PASS_RATE", "0.5")));
        assertTrue(Files.exists(metrics));
    }

    @Test
    @DisplayName("runner: pass rate at or above EVAL_MIN_PASS_RATE gives exit 0")
    void runnerMeetsThreshold() {
        Path metrics = tempDir.resolve("run-metrics.json");
        assertEquals(0, runRunner("mixed", metrics, Map.of("BASE_URL", LOCAL, "EVAL_MIN_PASS_RATE", "0.4")));
    }

    @Test
    @DisplayName("runner: nothing ran with a threshold set gives exit 4")
    void runnerNothingRanWithThreshold() {
        Path metrics = tempDir.resolve("run-metrics.json");
        assertEquals(GenerationEvaluationRunner.EXIT_BELOW_THRESHOLD,
                runRunner("other-packages", metrics, Map.of("BASE_URL", LOCAL, "EVAL_MIN_PASS_RATE", "0")));
    }

    @Test
    @DisplayName("runner: EVAL_MIN_PASS_RATE that is not a number from 0 to 1 gives exit 2")
    void runnerBadThreshold() {
        Path metrics = tempDir.resolve("run-metrics.json");
        assertEquals(2, runRunner("mixed", metrics, Map.of("BASE_URL", LOCAL, "EVAL_MIN_PASS_RATE", "abc")));
        assertEquals(2, runRunner("mixed", metrics, Map.of("BASE_URL", LOCAL, "EVAL_MIN_PASS_RATE", "80")));
        assertFalse(Files.exists(metrics));
    }

    @Test
    @DisplayName("runner: unreadable run-metrics.json gives exit 1")
    void runnerIoError() throws IOException {
        Path metrics = tempDir.resolve("run-metrics.json");
        Files.writeString(metrics, "not json");
        assertEquals(1, runRunner("mixed", metrics, Map.of("BASE_URL", LOCAL)));
    }
}
