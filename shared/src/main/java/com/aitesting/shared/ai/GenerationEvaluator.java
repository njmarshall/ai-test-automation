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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * Each failing test also gets a {@code failure_kind} from the Surefire
 * {@code type} attribute and the message ({@link #classify}): {@value #CRASH}
 * (the exception is not {@code java.lang.AssertionError}), {@value #STATUS_MISMATCH}
 * (an AssertionError whose message has "Expected HTTP status") or
 * {@value #VALUE_MISMATCH} (any other AssertionError). TestNG reports crashes
 * as {@code <failure>} too, so the element name is not used for this.
 * The message keeps up to {@value #MAX_MESSAGE_LINES} lines; {@code expected}
 * and {@code actual} are read from it when present ({@link #expectedActual}).
 * Which status mismatch is a spec deviation of the server, and not a bad test,
 * is left to a person: there is no adjusted pass rate.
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

    /** Failure kinds, used as {@code failure_kind} and in {@code total_<kind>}. */
    public static final String CRASH = "crash";
    public static final String STATUS_MISMATCH = "status_mismatch";
    public static final String VALUE_MISMATCH = "value_mismatch";
    public static final List<String> FAILURE_KINDS = List.of(CRASH, STATUS_MISMATCH, VALUE_MISMATCH);

    /** Most lines of a failure message that are kept. */
    public static final int MAX_MESSAGE_LINES = 5;

    private static final String ASSERTION_ERROR = "java.lang.AssertionError";
    private static final String STATUS_MARKER = "Expected HTTP status";

    /** Hamcrest: "Expected: <400>" and "but: was <200>", each on its own line. */
    private static final Pattern HAMCREST_EXPECTED = Pattern.compile("(?m)^\\s*Expected: (.+?)\\s*$");
    private static final Pattern HAMCREST_ACTUAL = Pattern.compile("(?m)^\\s*but: was (.+?)\\s*$");
    /** ResponseValidator's status line: "Expected HTTP status 400". */
    private static final Pattern STATUS_EXPECTED = Pattern.compile("Expected HTTP status (\\d{3})\\b");
    /** TestNG Assert: "expected [200] but found [404]". */
    private static final Pattern TESTNG_EXPECTED_ACTUAL =
            Pattern.compile("expected \\[(.*?)] but found \\[(.*?)]", Pattern.DOTALL);
    /** First line of a stack trace text: "java.lang.IllegalArgumentException: ..." or the bare class name. */
    private static final Pattern EXCEPTION_TYPE = Pattern.compile("^([\\w$]+(?:\\.[\\w$]+)+)(?::|$)");

    /**
     * One failing test.
     *
     * @param kind        "failure" or "error", the Surefire element (TestNG writes crashes as failure too)
     * @param type        exception class from the type attribute (or the first line of the text); may be null
     * @param failureKind {@value #CRASH}, {@value #STATUS_MISMATCH} or {@value #VALUE_MISMATCH}
     * @param message     up to {@value #MAX_MESSAGE_LINES} non-blank lines, joined with a newline; may be null
     * @param expected    expected value read from the message, or null
     * @param actual      actual value read from the message, or null
     */
    public record Failure(String method, String kind, String type, String failureKind, String message,
                          String expected, String actual) {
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

        /** Failing tests of one kind ({@link #FAILURE_KINDS}). */
        public int failuresOfKind(String failureKind) {
            return (int) classes.stream().flatMap(c -> c.failures().stream())
                    .filter(f -> failureKind.equals(f.failureKind())).count();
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
            for (String k : FAILURE_KINDS) m.put("total_" + k, failuresOfKind(k));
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
                    fm.put("type", f.type());
                    fm.put("failure_kind", f.failureKind());
                    fm.put("message", f.message());
                    fm.put("expected", f.expected());
                    fm.put("actual", f.actual());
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
                    + (rate == null ? "n/a (nothing ran)" : rate.toPlainString()) + "; failing by kind: "
                    + failuresOfKind(CRASH) + " " + CRASH + ", " + failuresOfKind(STATUS_MISMATCH) + " "
                    + STATUS_MISMATCH + ", " + failuresOfKind(VALUE_MISMATCH) + " " + VALUE_MISMATCH + ".";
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

    /**
     * The message attribute, else the element text, as up to {@value #MAX_MESSAGE_LINES} non-blank stripped
     * lines joined with a newline. Stops at the first stack frame ("at ..."). Null if there is no text.
     */
    static String message(Element problem) {
        String text = problem.getAttribute("message");
        if (text.isBlank()) text = problem.getTextContent();
        if (text == null) return null;
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String l = line.strip();
            if (l.isEmpty()) continue;
            if (l.startsWith("at ") || lines.size() == MAX_MESSAGE_LINES) break;
            lines.add(l);
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    /** The type attribute, else the exception class on the first non-blank line of the text; null if none. */
    static String exceptionType(Element problem) {
        String type = problem.getAttribute("type").strip();
        if (!type.isEmpty()) return type;
        String text = problem.getTextContent();
        if (text == null) return null;
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            Matcher m = EXCEPTION_TYPE.matcher(line.strip());
            return m.find() ? m.group(1) : null;
        }
        return null;
    }

    /**
     * {@value #CRASH} when the exception is not java.lang.AssertionError (or is unknown),
     * {@value #STATUS_MISMATCH} for an AssertionError whose message has "Expected HTTP status",
     * else {@value #VALUE_MISMATCH}.
     */
    static String classify(String type, String message) {
        if (!ASSERTION_ERROR.equals(type)) return CRASH;
        if (message != null && message.contains(STATUS_MARKER)) return STATUS_MISMATCH;
        return VALUE_MISMATCH;
    }

    /**
     * Expected and actual values from a message: Hamcrest's "Expected: x" and "but: was y" lines,
     * else TestNG's "expected [x] but found [y]". "Expected HTTP status N" gives the expected value
     * when there is no "Expected:" line. A value in &lt;...&gt; loses the brackets; quotes are kept.
     * Either entry may be null.
     */
    static String[] expectedActual(String message) {
        if (message == null) return new String[] {null, null};
        String expected = group(HAMCREST_EXPECTED, message);
        String actual = group(HAMCREST_ACTUAL, message);
        if (expected == null && actual == null) {
            Matcher t = TESTNG_EXPECTED_ACTUAL.matcher(message);
            if (t.find()) return new String[] {t.group(1), t.group(2)};
        }
        if (expected == null) expected = group(STATUS_EXPECTED, message);
        return new String[] {unwrap(expected), unwrap(actual)};
    }

    private static String group(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String unwrap(String value) {
        if (value != null && value.length() >= 2 && value.startsWith("<") && value.endsWith(">")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static Failure failure(String method, String kind, Element problem) {
        String message = message(problem);
        String type = exceptionType(problem);
        String[] ea = expectedActual(message);
        return new Failure(method, kind, type, classify(type, message), message, ea[0], ea[1]);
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
                failures.add(GenerationEvaluator.failure(method, "failure", failure));
            } else if (error != null) {
                errors++;
                failures.add(GenerationEvaluator.failure(method, "error", error));
            } else if (child(tc, "skipped") != null) {
                skipped++;
            } else {
                passed++;
            }
        }
    }
}
