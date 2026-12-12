package com.aitesting.shared.ai;

import com.aitesting.shared.config.BaseConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * GenerationEvaluationRunner records how the accepted generated tests did when
 * they were run. Run it after the generated tests, from the repo root:
 *
 *   mvn test -pl api \
 *     -Dtest='com.aitesting.api.aigenerated.petstore.**' \
 *     -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.test.failure.ignore=true
 *   mvn exec:java -pl shared \
 *     -Dexec.mainClass="com.aitesting.shared.ai.GenerationEvaluationRunner" \
 *     -Dexec.args="petstore"
 *
 * Arguments (all optional): [project [reportsDir [metricsFile]]], defaults
 * petstore, {@value GenerationEvaluator#DEFAULT_REPORTS_DIR},
 * {@value GenerationMetrics#DEFAULT_FILE}.
 *
 * Environment:
 *   BASE_URL            recorded as evaluated_against (default: BaseConfig.BASE_URL)
 *   EVAL_MIN_PASS_RATE  optional, a decimal such as 0.8. Unset means no threshold.
 *
 * Exit codes: 0 evaluation recorded, 1 I/O error (unreadable report or
 * run-metrics.json), 2 EVAL_MIN_PASS_RATE is not a number from 0 to 1,
 * 4 pass rate below EVAL_MIN_PASS_RATE (also when nothing ran). With exit 4
 * the evaluation is still written.
 */
public final class GenerationEvaluationRunner {

    private static final Logger log = LoggerFactory.getLogger(GenerationEvaluationRunner.class);

    static final String DEFAULT_PROJECT = "petstore";
    static final String MIN_PASS_RATE_ENV = "EVAL_MIN_PASS_RATE";
    static final int EXIT_BELOW_THRESHOLD = 4;

    private GenerationEvaluationRunner() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System::getenv, Instant::now));
    }

    static int run(String[] args, Function<String, String> env, Supplier<Instant> clock) {
        String project = args.length >= 1 ? args[0] : DEFAULT_PROJECT;
        Path reportsDir = Paths.get(args.length >= 2 ? args[1] : GenerationEvaluator.DEFAULT_REPORTS_DIR);
        Path metricsFile = Paths.get(args.length >= 3 ? args[2] : GenerationMetrics.DEFAULT_FILE);
        String baseUrl = env.apply("BASE_URL");
        if (baseUrl == null || baseUrl.isBlank()) baseUrl = BaseConfig.BASE_URL;

        BigDecimal minPassRate = null;
        String rawMin = env.apply(MIN_PASS_RATE_ENV);
        if (rawMin != null && !rawMin.isBlank()) {
            try {
                minPassRate = new BigDecimal(rawMin.strip());
            } catch (NumberFormatException e) {
                minPassRate = BigDecimal.valueOf(-1);
            }
            if (minPassRate.signum() < 0 || minPassRate.compareTo(BigDecimal.ONE) > 0) {
                log.error("{} must be a number from 0 to 1, got '{}'", MIN_PASS_RATE_ENV, rawMin);
                return 2;
            }
        }

        log.info("=== Generated test evaluation ===");
        log.info("Project      : {} (package {})", project, GenerationEvaluator.packageFor(project));
        log.info("Reports      : {}", reportsDir.toAbsolutePath());
        log.info("Run metrics  : {}", metricsFile.toAbsolutePath());
        log.info("Against      : {}", baseUrl);
        if (!Files.isDirectory(reportsDir)) {
            log.warn("Reports folder {} does not exist: recording run 0", reportsDir.toAbsolutePath());
        }

        GenerationEvaluator.Evaluation evaluation;
        try {
            evaluation = GenerationEvaluator.evaluate(reportsDir, project, baseUrl, clock.get());
            if (!GenerationEvaluator.merge(metricsFile, evaluation)) {
                log.warn("{} did not exist (generator not run here?): wrote an evaluation-only file",
                        metricsFile.toAbsolutePath());
            }
        } catch (IOException e) {
            log.error("Evaluation not recorded: {}", e.getMessage());
            return 1;
        }
        log.info(evaluation.summary());
        log.info("Evaluation written to {} under \"{}\"", metricsFile.toAbsolutePath(), GenerationEvaluator.KEY);

        if (minPassRate != null) {
            BigDecimal rate = evaluation.passRate();
            if (rate == null || rate.compareTo(minPassRate) < 0) {
                log.error("Pass rate {} is below {}={}", rate == null ? "n/a" : rate.toPlainString(),
                        MIN_PASS_RATE_ENV, minPassRate.toPlainString());
                return EXIT_BELOW_THRESHOLD;
            }
        }
        return 0;
    }
}
