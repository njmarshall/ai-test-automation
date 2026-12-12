package com.aitesting.shared.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Evaluation by execution: reads the Surefire XML reports written when the
 * accepted generated tests were run, and records how many passed.
 *
 * Only test cases whose class is in {@code com.aitesting.api.aigenerated.<project>}
 * (or a sub-package) count; everything else in the reports folder is ignored.
 * {@link #merge} adds the result to run-metrics.json ({@link GenerationMetrics})
 * under {@value #KEY}, keeping what the generator already wrote there.
 *
 * Counting follows Surefire: {@code run} is every test case, skipped ones
 * included, so {@code run = passed + failed + errors + skipped}.
 * {@code failed} is an assertion failure ({@code <failure>}), {@code errors}
 * is a crash ({@code <error>}). {@code pass_rate = passed / run} as a decimal
 * string with 4 places (half-up), null when nothing ran.
 *
 * A test case that appears in more than one report file (Surefire can write
 * both TEST-TestSuite.xml and TEST-&lt;class&gt;.xml) is counted once. Run the
 * tests after {@code clean} so stale reports from an earlier run are not read.
 */
public final class GenerationEvaluator {

    /** Key added to run-metrics.json. */
    public static final String KEY = "evaluation";

    /** Default Surefire reports folder, relative to the repo root. */
    public static final String DEFAULT_REPORTS_DIR = "api/target/surefire-reports";

    /** Root package of generated tests; the project name is the next segment. */
    public static final String GENERATED_ROOT_PACKAGE = "com.aitesting.api.aigenerated";

    /** One failing test: kind is "failure" (assertion) or "error" (crash). */
    public record Failure(String method, String kind, String message) {
    }

    /** Results for one generated test class. */
    public record ClassResult(String className, int run, int passed, int failed, int errors,
                              int skipped, List<Failure> failures) {
        public ClassResult {
            failures = List.copyOf(failures);
        }
    }

    /** The whole evaluation, ready to merge into run-metrics.json. */
    public record Evaluation(String project, String evaluatedAgainst, Instant evaluatedAt,
                             String reportsDir, List<ClassResult> classes) {
        public Evaluation {
            classes = List.copyOf(classes);
        }

        public int run() {
            return classes.stream().mapToInt(ClassResult::run).sum();
        }

        public int passed() {
            return classes.stream().mapToInt(ClassResult::passed).sum();
        }

        public int failed() {
            return classes.stream().mapToInt(ClassResult::failed).sum();
        }

        public int errors() {
            return classes.stream().mapToInt(ClassResult::errors).sum();
        }

        public int skipped() {
            return classes.stream().mapToInt(ClassResult::skipped).sum();
        }

        /** passed / run, 4 decimals half-up, or null when run is 0. */
        public BigDecimal passRate() {
            return GenerationEvaluator.passRate(passed(), run());
        }

        /** The evaluation as an ordered map, ready for JSON. */
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("project", project);
            m.put("evaluated_against", evaluatedAgainst);
            m.put("evaluated_at", evaluatedAt.toString());
            m.put("reports_dir", reportsDir);
            m.put("total_run", run());
            m.put("total_passed", passed());
            m.put("total_failed", failed());
            m.put("total_errors", errors());
            m.put("total_skipped", skipped());
            BigDecimal rate = passRate();
            m.put("pass_rate", rate == null ? null : rate.toPlainString());
            List<Map<String, Object>> rows = new ArrayList<>();
            for (ClassResult c : classes) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("class", c.className());
                row.put("run", c.run());
                row.put("passed", c.passed());
                row.put("failed", c.failed());
                row.put("errors", c.errors());
                row.put("skipped", c.skipped());
                List<Map<String, Object>> failures = new ArrayList<>();
                for (Failure f : c.failures()) {
                    Map<String, Object> fm = new LinkedHashMap<>();
                    fm.put("method", f.method());
                    fm.put("kind", f.kind());
                    fm.put("message", f.message());
                    failures.add(fm);
                }
                row.put("failures", failures);
                rows.add(row);
            }
            m.put("classes", rows);
            return m;
        }

        /** One line for the log. */
        public String summary() {
            BigDecimal rate = passRate();
            return "Evaluation of " + project + " against " + evaluatedAgainst + ": "
                    + run() + " run, " + passed() + " passed, " + failed() + " failed, "
                    + errors() + " errors, " + skipped() + " skipped, pass rate "
                    + (rate == null ? "n/a (nothing ran)" : rate.toPlainString()) + ".";
        }
    }

    private GenerationEvaluator() {
    }

    /** passed / run as a BigDecimal with 4 decimals (half-up), or null when run is 0. */
    static BigDecimal passRate(int passed, int run) {
        if (run == 0) return null;
        return BigDecimal.valueOf(passed).divide(BigDecimal.valueOf(run), 4, RoundingMode.HALF_UP);
    }

    /** Package whose classes count for this project, e.g. com.aitesting.api.aigenerated.petstore. */
    public static String packageFor(String project) {
        return GENERATED_ROOT_PACKAGE + "." + project;
    }

    /**
     * Reads every TEST-*.xml in {@code reportsDir} and keeps the generated
     * test cases of {@code project}. A missing folder gives run 0.
     */
    public static Evaluation evaluate(Path reportsDir, String project, String evaluatedAgainst,
                                      Instant evaluatedAt) throws IOException {
        String prefix = packageFor(project) + ".";
        // class name -> results, sorted for a stable report
        Map<String, Counter> byClass = new TreeMap<>();
        Set<String> seen = new HashSet<>();

        if (Files.isDirectory(reportsDir)) {
            List<Path> files = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(reportsDir, "TEST-*.xml")) {
                ds.forEach(files::add);
            }
            files.sort(null);
            DocumentBuilder parser = newParser();
            for (Path file : files) {
                Document doc;
                try {
                    doc = parser.parse(file.toFile());
                } catch (Exception e) {
                    throw new IOException("Cannot parse Surefire report " + file + ": " + e.getMessage(), e);
                }
                NodeList cases = doc.getElementsByTagName("testcase");
                for (int i = 0; i < cases.getLength(); i++) {
                    Element tc = (Element) cases.item(i);
                    String className = tc.getAttribute("classname");
                    if (!className.startsWith(prefix)) continue;
                    String method = tc.getAttribute("name");
                    if (!seen.add(className + "#" + method)) continue;
                    byClass.computeIfAbsent(className, k -> new Counter()).add(method, tc);
                }
            }
        }

        List<ClassResult> classes = new ArrayList<>();
        byClass.forEach((name, c) -> classes.add(
                new ClassResult(name, c.run, c.passed, c.failed, c.errors, c.skipped, c.failures)));
        return new Evaluation(project, evaluatedAgainst, evaluatedAt, reportsDir.toString(), classes);
    }

    /**
     * Writes the evaluation into {@code metricsFile} under {@value #KEY},
     * keeping every other key. When the file does not exist, writes a file
     * holding only the evaluation and returns false.
     *
     * @return true when an existing run-metrics.json was updated
     * @throws IOException when the existing file cannot be read as a JSON object, or on write failure
     */
    public static boolean merge(Path metricsFile, Evaluation evaluation) throws IOException {
        ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        boolean existed = Files.exists(metricsFile);
        ObjectNode root;
        if (existed) {
            JsonNode node = mapper.readTree(metricsFile.toFile());
            if (!(node instanceof ObjectNode obj)) {
                throw new IOException(metricsFile + " is not a JSON object; not overwriting it");
            }
            root = obj;
        } else {
            root = mapper.createObjectNode();
            Path parent = metricsFile.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
        }
        root.set(KEY, mapper.valueToTree(evaluation.toMap()));
        mapper.writeValue(metricsFile.toFile(), root);
        return existed;
    }

    // ── XML ──────────────────────────────────────────────────────────────────

    private static DocumentBuilder newParser() throws IOException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            // Reports are local files, but never resolve external entities or DTDs
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setExpandEntityReferences(false);
            return f.newDocumentBuilder();
        } catch (Exception e) {
            throw new IOException("Cannot create XML parser: " + e.getMessage(), e);
        }
    }

    /** First direct child element with this tag, or null. */
    private static Element child(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && tag.equals(e.getTagName())) return e;
        }
        return null;
    }

    /** First non-blank line of the message attribute, else of the element text; null if none. */
    static String firstLine(Element problem) {
        String text = problem.getAttribute("message");
        if (text.isBlank()) text = problem.getTextContent();
        if (text == null) return null;
        for (String line : text.split("\\R")) {
            if (!line.isBlank()) return line.strip();
        }
        return null;
    }

    private static final class Counter {
        int run, passed, failed, errors, skipped;
        final List<Failure> failures = new ArrayList<>();

        void add(String method, Element tc) {
            run++;
            Element failure = child(tc, "failure");
            Element error = child(tc, "error");
            if (failure != null) {
                failed++;
                failures.add(new Failure(method, "failure", firstLine(failure)));
            } else if (error != null) {
                errors++;
                failures.add(new Failure(method, "error", firstLine(error)));
            } else if (child(tc, "skipped") != null) {
                skipped++;
            } else {
                passed++;
            }
        }
    }
}
