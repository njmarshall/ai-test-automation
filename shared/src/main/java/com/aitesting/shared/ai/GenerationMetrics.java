package com.aitesting.shared.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Run metrics for {@link TestGenerator}: one row per LLM call, plus totals.
 *
 * {@link TestGeneratorRunner} writes them to {@value #DEFAULT_FILE} at the end
 * of a run. JSON field names follow the Python repo's
 * {@code shared/observability/llm_cost.py} where they mean the same thing
 * ({@code input_tokens}, {@code output_tokens}, {@code cost_usd} as a decimal
 * string, {@code total_calls}, {@code total_input_tokens},
 * {@code total_output_tokens}, {@code total_cost_usd}, {@code generated_at},
 * {@code calls}).
 */
public final class GenerationMetrics {

    /** Default output file, relative to the working directory (the repo root in CI). */
    public static final String DEFAULT_FILE = "target/ai-generation/run-metrics.json";

    /** Short reason codes, used as keys in {@code rejections_by_reason}. */
    public static final String MAX_TOKENS = "max_tokens";
    public static final String NO_CODE_BLOCKS = "no_code_blocks";
    public static final String NO_CLOSING_FENCE = "no_closing_fence";
    public static final String WRONG_PACKAGE = "wrong_package";
    public static final String NO_TEST_ANNOTATION = "no_test_annotation";
    public static final String NO_CLASS_NAME = "no_class_name";
    public static final String FORBIDDEN_PATTERN = "forbidden_pattern";
    public static final String UNFILLED_PATH_PARAM = "unfilled_path_param";
    public static final String DOES_NOT_COMPILE = "does_not_compile";

    /** Why a code block (or a whole reply) was rejected. */
    public record Rejection(String reason, String detail) {
    }

    /**
     * One LLM call.
     *
     * @param tag        OpenAPI tag the call was for, or null when the whole spec was sent
     * @param model      model id sent in the request
     * @param latencyMs  wall time of the call
     * @param stopReason reported stop reason; may be null
     * @param accepted   code blocks written from this reply
     * @param rejected   code blocks (or the whole reply) rejected
     * @param rejections one entry per rejection, same count as {@code rejected}
     */
    public record Call(String tag, String model, int inputTokens, int outputTokens, long latencyMs,
                       String stopReason, int accepted, int rejected, List<Rejection> rejections) {
        public Call {
            rejections = List.copyOf(rejections);
        }
    }

    private final List<Call> calls = new ArrayList<>();

    void record(Call call) {
        calls.add(call);
    }

    public List<Call> calls() {
        return Collections.unmodifiableList(calls);
    }

    public int totalCalls() {
        return calls.size();
    }

    public long totalInputTokens() {
        return calls.stream().mapToLong(Call::inputTokens).sum();
    }

    public long totalOutputTokens() {
        return calls.stream().mapToLong(Call::outputTokens).sum();
    }

    public long totalLatencyMs() {
        return calls.stream().mapToLong(Call::latencyMs).sum();
    }

    public int totalAccepted() {
        return calls.stream().mapToInt(Call::accepted).sum();
    }

    public int totalRejected() {
        return calls.stream().mapToInt(Call::rejected).sum();
    }

    /** Rejection count per reason code, sorted by code. */
    public Map<String, Integer> rejectionsByReason() {
        Map<String, Integer> byReason = new TreeMap<>();
        calls.forEach(c -> c.rejections().forEach(r -> byReason.merge(r.reason(), 1, Integer::sum)));
        return byReason;
    }

    /** Total cost in USD, or null when prices are unknown. */
    public BigDecimal totalCostUsd(LlmPrices prices) {
        return prices == null ? null : prices.cost(totalInputTokens(), totalOutputTokens());
    }

    /** The report as an ordered map, ready for JSON. */
    public Map<String, Object> report(String project, LlmPrices prices) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generated_at", Instant.now().toString());
        report.put("project", project);
        report.put("total_calls", totalCalls());
        report.put("total_input_tokens", totalInputTokens());
        report.put("total_output_tokens", totalOutputTokens());
        report.put("total_latency_ms", totalLatencyMs());
        report.put("total_accepted", totalAccepted());
        report.put("total_rejected", totalRejected());
        report.put("rejections_by_reason", rejectionsByReason());
        BigDecimal total = totalCostUsd(prices);
        report.put("total_cost_usd", total == null ? null : LlmPrices.format(total));
        Map<String, Object> pricing = new LinkedHashMap<>();
        pricing.put("input_usd_per_mtok", prices == null ? null : prices.inputPerMtok().toPlainString());
        pricing.put("output_usd_per_mtok", prices == null ? null : prices.outputPerMtok().toPlainString());
        pricing.put("source", prices == null
                ? "unset: " + LlmPrices.INPUT_ENV + " / " + LlmPrices.OUTPUT_ENV
                : LlmPrices.INPUT_ENV + " / " + LlmPrices.OUTPUT_ENV);
        report.put("pricing", pricing);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Call c : calls) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tag", c.tag());
            row.put("model", c.model());
            row.put("input_tokens", c.inputTokens());
            row.put("output_tokens", c.outputTokens());
            row.put("latency_ms", c.latencyMs());
            row.put("stop_reason", c.stopReason());
            row.put("accepted", c.accepted());
            row.put("rejected", c.rejected());
            List<Map<String, Object>> rejections = new ArrayList<>();
            for (Rejection r : c.rejections()) {
                Map<String, Object> rej = new LinkedHashMap<>();
                rej.put("reason", r.reason());
                rej.put("detail", r.detail());
                rejections.add(rej);
            }
            row.put("rejections", rejections);
            row.put("cost_usd", prices == null ? null
                    : LlmPrices.format(prices.cost(c.inputTokens(), c.outputTokens())));
            rows.add(row);
        }
        report.put("calls", rows);
        return report;
    }

    /** Writes the report as pretty JSON, creating parent folders. */
    public Path write(Path file, String project, LlmPrices prices) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
                .writeValue(file.toFile(), report(project, prices));
        return file;
    }

    /** One-paragraph summary for the log. */
    public String summary(LlmPrices prices) {
        StringBuilder sb = new StringBuilder()
                .append("Run metrics: ").append(totalCalls()).append(" LLM call(s), ")
                .append(totalInputTokens()).append(" input and ").append(totalOutputTokens())
                .append(" output tokens, ").append(totalLatencyMs()).append(" ms total latency; ")
                .append(totalAccepted()).append(" class(es) accepted, ")
                .append(totalRejected()).append(" rejected");
        Map<String, Integer> byReason = rejectionsByReason();
        if (!byReason.isEmpty()) sb.append(' ').append(byReason);
        sb.append(". ");
        BigDecimal cost = totalCostUsd(prices);
        if (cost == null) {
            sb.append("cost unknown: set LLM_*_PRICE_PER_MTOK.");
        } else {
            sb.append("Cost: $").append(LlmPrices.format(cost)).append(" USD (input $")
                    .append(prices.inputPerMtok().toPlainString()).append("/MTok, output $")
                    .append(prices.outputPerMtok().toPlainString()).append("/MTok).");
        }
        return sb.toString();
    }
}
