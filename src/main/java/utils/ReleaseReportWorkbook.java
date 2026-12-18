package utils;

import org.testng.ISuite;
import org.testng.ISuiteResult;
import org.testng.ITestContext;
import org.testng.ITestResult;
import utils.SimpleXlsxWriter.Cell;
import utils.SimpleXlsxWriter.Sheet;
import utils.SimpleXlsxWriter.Style;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the Excel test report attached to the execution email. It only reads TestNG's results after all
 * suites have finished, so it never changes how tests run.
 *
 * Execution report (every run): 1 Execution Summary, 3 Test Case Details, 4 Failed Test Analysis.
 * Release report (report.type=Release): all 8, adding 2 Traceability Matrix, 5 Defect Summary, 6 Automation Coverage,
 * 7 Automation Stability and 8 Release Sign-off. Custom (report.type=Custom): the sheets listed in report.sheets,
 * e.g. "1,4,8". None (report.type=None): no workbook.
 *
 * Optional inputs kept by the team (folder report.input.dir, default src/test/resources/reports):
 * requirement_mapping.csv, defects.csv, manual_test_counts.csv. A missing or empty file leaves its sheet with an
 * "input not provided" note. Run history for the stability sheet is kept in report.history.file.
 */
public final class ReleaseReportWorkbook {

    private static final String DEFAULT_INPUT_DIR = "src/test/resources/reports";
    private static final String DEFAULT_HISTORY_FILE = "report-history/run_history.csv";
    private static final String OUTPUT_DIR = "test-output";
    private static final int MAX_ERROR_LENGTH = 400;
    private static final Pattern TC_ID = Pattern.compile("^testTC(\\d+)_", Pattern.CASE_INSENSITIVE);
    private static final Set<String> CLOSED_DEFECT_STATUSES = Set.of("closed", "resolved", "done", "fixed", "verified",
            "rejected", "duplicate", "won't fix", "wont fix", "not a bug");
    private static final Set<String> BLOCKING_SEVERITIES = Set.of("blocker", "critical");
    private static final String HISTORY_HEADER = "build,timestamp,release,report_type,job,module,class,method,status,"
            + "retries,duration_ms,run_duration_sec";

    /** One test (or failed setup step) of this execution. */
    record TestRun(String module, String className, String method, String tcId, String description, String status,
            long durationMs, int retries, String error, String category) {
        String key() {
            return className + "." + method;
        }
    }

    /** One line of the run history file. */
    record HistoryRow(String build, String timestamp, String release, String reportType, String module,
            String className, String method, String status, int retries, long runDurationSec) {
        String runKey() {
            return build + "|" + timestamp;
        }

        String testKey() {
            return className + "." + method;
        }
    }

    private final List<ISuite> suites;
    private final EmailReportSender.BuildInfo build;
    private final String releaseVersion;
    private final File inputDir;
    private final List<TestRun> runs = new ArrayList<>();
    private Date start;
    private Date end;
    private final String timestamp = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ENGLISH).format(new Date());

    /** Sheet numbers and names, in workbook order. */
    public static final Map<Integer, String> SHEETS = new LinkedHashMap<>();
    static {
        SHEETS.put(1, "Execution Summary");
        SHEETS.put(2, "Requirement Traceability Matrix");
        SHEETS.put(3, "Test Case Execution Details");
        SHEETS.put(4, "Failed Test Case Analysis");
        SHEETS.put(5, "Defect Summary");
        SHEETS.put(6, "Automation Coverage");
        SHEETS.put(7, "Automation Stability");
        SHEETS.put(8, "Release Sign-off");
    }

    private final Set<Integer> selected;
    private final String reportType;

    private ReleaseReportWorkbook(List<ISuite> suites, EmailReportSender.BuildInfo build) {
        this.suites = suites;
        this.build = build;
        this.reportType = reportType();
        this.selected = selectedSheets();
        this.releaseVersion = setting("release.version", "");
        this.inputDir = new File(setting("report.input.dir", DEFAULT_INPUT_DIR));
    }

    /**
     * Builds the workbook in test-output/ with the selected sheets and records this run in the history. Never
     * throws: any problem is logged and null is returned, so the email is sent as before. Returns null too when
     * no sheet is selected (report type None).
     */
    public static File generateSafely(List<ISuite> suites, EmailReportSender.BuildInfo build) {
        try {
            ReleaseReportWorkbook report = new ReleaseReportWorkbook(suites, build);
            report.collect();
            File file = report.selected.isEmpty() ? null : report.write();
            report.recordHistory();
            System.out.println(file == null ? "[INFO] Excel test report turned off (report.type=" + report.reportType + ")"
                    : "[INFO] Excel test report written: " + file.getPath() + " - sheets " + report.selected);
            return file;
        } catch (Throwable t) {
            System.err.println("[WARN] Excel test report not created (the email is sent without it): " + t);
            return null;
        }
    }

    /** report.type: Execution (default), Release, Custom or None. */
    static String reportType() {
        String type = setting("report.type", "Execution").trim().toLowerCase(Locale.ENGLISH);
        return switch (type) {
            case "release" -> "Release";
            case "custom" -> "Custom";
            case "none", "off" -> "None";
            default -> "Execution";
        };
    }

    /**
     * Sheets to include: Execution -> 1, 3, 4; Release -> 1 to 8; None -> none; Custom -> the numbers listed in
     * report.sheets (e.g. "1,4,8"; unknown numbers are ignored).
     */
    public static Set<Integer> selectedSheets() {
        return switch (reportType()) {
            case "Release" -> new java.util.TreeSet<>(SHEETS.keySet());
            case "None" -> Set.of();
            case "Custom" -> {
                Set<Integer> chosen = new java.util.TreeSet<>();
                for (String part : setting("report.sheets", "").split("[,;\\s]+")) {
                    try {
                        int n = Integer.parseInt(part.trim());
                        if (SHEETS.containsKey(n)) {
                            chosen.add(n);
                        }
                    } catch (NumberFormatException e) {
                        // not a sheet number
                    }
                }
                yield chosen;
            }
            default -> new java.util.TreeSet<>(Set.of(1, 3, 4));
        };
    }

    /** For the email, e.g. "Release - all 8 sheets" or "Custom - 1 Execution Summary, 4 Failed Test Case Analysis". */
    public static String describeSelection() {
        Set<Integer> sheets = selectedSheets();
        String type = reportType();
        if (sheets.size() == SHEETS.size()) {
            return type + " - all 8 sheets";
        }
        return type + " - " + String.join(", ", sheets.stream().map(n -> n + " " + SHEETS.get(n)).toList());
    }

    // ------------------------------------------------------------------ results

    private void collect() {
        Map<String, Integer> retries = new HashMap<>();
        List<ITestResult> finals = new ArrayList<>();
        List<ITestResult> setupFailures = new ArrayList<>();
        for (ISuite suite : suites) {
            for (ISuiteResult sr : suite.getResults().values()) {
                ITestContext ctx = sr.getTestContext();
                if (ctx.getStartDate() != null && (start == null || ctx.getStartDate().before(start))) {
                    start = ctx.getStartDate();
                }
                if (ctx.getEndDate() != null && (end == null || ctx.getEndDate().after(end))) {
                    end = ctx.getEndDate();
                }
                finals.addAll(ctx.getPassedTests().getAllResults());
                finals.addAll(ctx.getFailedTests().getAllResults());
                finals.addAll(ctx.getFailedButWithinSuccessPercentageTests().getAllResults());
                for (ITestResult r : ctx.getSkippedTests().getAllResults()) {
                    if (r.wasRetried()) {
                        retries.merge(keyOf(r), 1, Integer::sum); // an attempt that RetryAnalyzer re-ran
                    } else {
                        finals.add(r);
                    }
                }
                setupFailures.addAll(ctx.getFailedConfigurations().getAllResults());
            }
        }
        for (ITestResult r : finals) {
            runs.add(toRun(r, statusOf(r), retries.getOrDefault(keyOf(r), 0)));
        }
        for (ITestResult r : setupFailures) {
            runs.add(toRun(r, "SETUP FAILED", 0));
        }
        runs.sort(Comparator.comparing(TestRun::module).thenComparing(TestRun::className)
                .thenComparing(TestRun::status, Comparator.comparing(s -> s.equals("SETUP FAILED") ? 0 : 1))
                .thenComparing(TestRun::method));
    }

    private static String statusOf(ITestResult r) {
        return switch (r.getStatus()) {
            case ITestResult.SUCCESS -> "PASSED";
            case ITestResult.FAILURE, ITestResult.SUCCESS_PERCENTAGE_FAILURE -> "FAILED";
            default -> "SKIPPED";
        };
    }

    private TestRun toRun(ITestResult r, String status, int retryCount) {
        Class<?> cls = r.getTestClass() != null ? r.getTestClass().getRealClass() : Object.class;
        String method = r.getMethod().getMethodName();
        Matcher m = TC_ID.matcher(method);
        String tcId = m.find() ? String.format("TC_%02d", Integer.parseInt(m.group(1))) : "";
        String description = r.getMethod().getDescription() == null ? "" : r.getMethod().getDescription();
        String error = mask(errorMessage(r.getThrowable()));
        return new TestRun(ExtentReportManager.roleOf(cls), cls.getSimpleName(), method, tcId, description, status,
                Math.max(0, r.getEndMillis() - r.getStartMillis()), retryCount, error,
                "PASSED".equals(status) ? "" : category(status, r.getThrowable(), error));
    }

    private static String keyOf(ITestResult r) {
        return (r.getTestClass() != null ? r.getTestClass().getRealClass().getSimpleName() : "") + "."
                + r.getMethod().getMethodName();
    }

    /** Suggested cause of a failure or skip, from the exception - a starting point for review. */
    static String category(String status, Throwable t, String error) {
        String type = t == null ? "" : t.getClass().getSimpleName();
        String msg = error.toLowerCase(Locale.ENGLISH);
        if ("SKIPPED".equals(status)) {
            if (msg.contains("depends on not successfully finished") || t == null) {
                return "Skipped - an earlier test it depends on did not pass";
            }
            return "Skipped - precondition or test data not available";
        }
        if ("SETUP FAILED".equals(status)) {
            return "Setup / teardown step failed (environment, login or browser)";
        }
        if (type.contains("Timeout") || msg.contains("timed out") || msg.contains("timeout")) {
            return "Timeout - page or element too slow or not shown";
        }
        if (type.contains("NoSuchElement") || type.contains("StaleElement") || type.contains("ElementNotInteractable")
                || type.contains("ElementClickIntercepted")) {
            return "Element not found / not usable - UI change or locator";
        }
        if (type.contains("NoSuchSession") || type.contains("SessionNotCreated") || msg.contains("chrome not reachable")
                || type.contains("UnreachableBrowser")) {
            return "Environment - browser or driver";
        }
        if (t instanceof AssertionError) {
            return "Application behaved differently from expected - possible defect";
        }
        return "Other - needs review";
    }

    // ------------------------------------------------------------------ workbook

    private File write() throws IOException {
        List<Sheet> sheets = new ArrayList<>();
        Map<String, String> defectsByTest = new HashMap<>();
        // Defects are also read for execution reports, to fill "Linked defect" on sheet 4
        List<Map<String, String>> defects = readInput("defects.csv");
        for (Map<String, String> d : defects) {
            String test = d.getOrDefault("linked test", "").trim();
            if (!test.isEmpty() && appliesToRelease(d)) {
                defectsByTest.merge(test.toLowerCase(Locale.ENGLISH), d.getOrDefault("defect id", ""), (a, b) -> a + ", " + b);
            }
        }
        List<HistoryRow> history = selected.contains(7) || selected.contains(8) ? stabilityWindow() : List.of();

        for (int n : selected) {
            switch (n) {
                case 1 -> sheets.add(summarySheet());
                case 2 -> sheets.add(traceabilitySheet());
                case 3 -> sheets.add(detailsSheet());
                case 4 -> sheets.add(failedSheet(defectsByTest));
                case 5 -> sheets.add(defectSheet(defects));
                case 6 -> sheets.add(coverageSheet());
                case 7 -> sheets.add(stabilitySheet(history));
                case 8 -> sheets.add(signOffSheet(defects, history));
                default -> { }
            }
        }
        String release = releaseVersion.isEmpty() ? "" : "_" + releaseVersion.replaceAll("[^A-Za-z0-9._-]", "_");
        File file = new File(OUTPUT_DIR, "Test_Report" + release + "_Build_" + build.number.replaceAll("[^A-Za-z0-9._-]", "_")
                + ("Execution".equals(reportType) ? "" : "_" + reportType) + ".xlsx");
        SimpleXlsxWriter.write(file, sheets);
        return file;
    }

    // Sheet 1
    private Sheet summarySheet() {
        int passed = count("PASSED"), failed = count("FAILED"), skipped = count("SKIPPED"), setup = count("SETUP FAILED");
        int total = passed + failed + skipped;
        Sheet s = new Sheet("1 Execution Summary").widths(30, 16, 12, 12, 12, 14, 14);
        s.row(Cell.text("Release Execution Summary", Style.TITLE)).blank();
        kv(s, "Release version", releaseVersion.isEmpty() ? "Not set" : releaseVersion);
        kv(s, "Report type", reportType);
        kv(s, "Job / build", build.jobName + " #" + build.number);
        kv(s, "Test scope", build.suite);
        kv(s, "Environment", appHost());
        kv(s, "Started", date(start));
        kv(s, "Finished", date(end));
        kv(s, "Duration", duration());
        kv(s, "Overall result", failed + setup > 0 ? "FAILED" : total == 0 ? "NO TESTS RAN" : "PASSED");
        s.blank();
        s.textRow(Style.HEADER, "Total", "Passed", "Failed", "Skipped", "Setup failures", "Pass rate");
        s.row(Cell.number(total), Cell.number(passed, Style.PASS), Cell.number(failed, failed > 0 ? Style.FAIL : Style.NORMAL),
                Cell.number(skipped, skipped > 0 ? Style.WARN : Style.NORMAL), Cell.number(setup, setup > 0 ? Style.FAIL : Style.NORMAL),
                Cell.text(rate(passed, total)));
        s.blank();
        s.row(Cell.text("Results by portal", Style.LABEL));
        s.textRow(Style.HEADER, "Portal", "Total", "Passed", "Failed", "Skipped", "Pass rate");
        group(TestRun::module).forEach((module, list) -> resultRow(s, module, list));
        s.blank();
        s.row(Cell.text("Results by test class", Style.LABEL));
        s.textRow(Style.HEADER, "Test class", "Total", "Passed", "Failed", "Skipped", "Pass rate");
        group(r -> r.module() + " / " + r.className()).forEach((cls, list) -> resultRow(s, cls, list));
        s.blank();
        s.row(Cell.text("Sheets in this report: " + String.join(", ",
                selected.stream().map(n -> n + " " + SHEETS.get(n)).toList()) + ".", Style.NOTE));
        return s;
    }

    private void resultRow(Sheet s, String name, List<TestRun> list) {
        int p = (int) list.stream().filter(r -> r.status().equals("PASSED")).count();
        int f = (int) list.stream().filter(r -> r.status().equals("FAILED")).count();
        int k = (int) list.stream().filter(r -> r.status().equals("SKIPPED")).count();
        int t = p + f + k;
        if (t == 0) {
            return; // only setup failures, shown on sheet 4
        }
        s.row(Cell.text(name), Cell.number(t), Cell.number(p), Cell.number(f, f > 0 ? Style.FAIL : Style.NORMAL),
                Cell.number(k, k > 0 ? Style.WARN : Style.NORMAL), Cell.text(rate(p, t)));
    }

    // Sheet 2
    private Sheet traceabilitySheet() {
        Sheet s = new Sheet("2 Traceability Matrix").widths(16, 36, 50, 26);
        s.row(Cell.text("Requirement Traceability Matrix", Style.TITLE)).blank();
        List<Map<String, String>> mapping = readInput("requirement_mapping.csv");
        if (mapping.isEmpty()) {
            return note(s, "Input not provided: add requirement IDs and their test cases to "
                    + new File(inputDir, "requirement_mapping.csv").getPath() + " (see README.md in that folder).");
        }
        s.textRow(Style.HEADER, "Requirement ID", "Requirement", "Linked test cases (result)", "Requirement status");
        for (Map<String, String> req : mapping) {
            List<String> linked = new ArrayList<>();
            int pass = 0, fail = 0, notRun = 0;
            for (String token : req.getOrDefault("test cases", "").split("[;|]")) {
                String t = token.trim();
                if (t.isEmpty()) {
                    continue;
                }
                List<TestRun> matched = runs.stream().filter(r -> !r.status().equals("SETUP FAILED") && matches(r, t)).toList();
                if (matched.isEmpty()) {
                    notRun++;
                    linked.add(t + " (not run)");
                }
                for (TestRun r : matched) {
                    linked.add(r.className() + "." + r.method() + " (" + r.status() + ")");
                    if (r.status().equals("PASSED")) {
                        pass++;
                    } else {
                        fail++;
                    }
                }
            }
            String status = linked.isEmpty() ? "Not covered"
                    : fail > 0 ? "Covered - failing"
                    : pass > 0 && notRun == 0 ? "Covered - passing"
                    : pass > 0 ? "Covered - partly run" : "Covered - not run in this execution";
            Style style = status.endsWith("passing") ? Style.PASS : status.endsWith("failing") || status.equals("Not covered")
                    ? Style.FAIL : Style.WARN;
            s.row(Cell.text(req.getOrDefault("requirement id", "")), Cell.text(req.getOrDefault("requirement title", "")),
                    Cell.text(String.join("\n", linked)), Cell.text(status, style));
        }
        return s;
    }

    /** Test reference forms: method, Class.method, Class#method, Class:TC_18. */
    private static boolean matches(TestRun r, String ref) {
        String x = ref.trim();
        if (x.equalsIgnoreCase(r.method()) || x.equalsIgnoreCase(r.className() + "." + r.method())
                || x.equalsIgnoreCase(r.className() + "#" + r.method())) {
            return true;
        }
        return !r.tcId().isEmpty() && x.equalsIgnoreCase(r.className() + ":" + r.tcId());
    }

    // Sheet 3
    private Sheet detailsSheet() {
        Sheet s = new Sheet("3 Test Case Details").widths(12, 28, 9, 40, 44, 14, 11, 9, 50);
        s.row(Cell.text("Test Case Execution Details", Style.TITLE)).blank();
        s.textRow(Style.HEADER, "Portal", "Test class", "TC ID", "Test method", "Description", "Status", "Duration (s)",
                "Retries", "Error");
        for (TestRun r : runs) {
            s.row(Cell.text(r.module()), Cell.text(r.className()), Cell.text(r.tcId()), Cell.text(r.method()),
                    Cell.text(r.description()), Cell.text(r.status(), statusStyle(r.status())),
                    Cell.number(Math.round(r.durationMs() / 100.0) / 10.0), Cell.number(r.retries()), Cell.text(r.error()));
        }
        return s;
    }

    // Sheet 4
    private Sheet failedSheet(Map<String, String> defectsByTest) {
        Sheet s = new Sheet("4 Failed Test Analysis").widths(12, 28, 40, 14, 60, 38, 22, 30, 16, 16);
        s.row(Cell.text("Failed Test Case Analysis", Style.TITLE)).blank();
        List<TestRun> problems = runs.stream().filter(r -> !r.status().equals("PASSED")).toList();
        if (problems.isEmpty()) {
            return note(s, "No failed or skipped tests in this execution.");
        }
        s.row(Cell.text("Suggested cause is derived from the error type and is a starting point for review. Screenshots of "
                + "failures are in the attached Extent report.", Style.NOTE)).blank();
        s.textRow(Style.HEADER, "Portal", "Test class", "Test method", "Status", "Error", "Suggested cause",
                "Linked defect", "Confirmed root cause", "Owner", "Action");
        for (TestRun r : problems) {
            String defect = defectsByTest.getOrDefault(r.method().toLowerCase(Locale.ENGLISH),
                    defectsByTest.getOrDefault((r.className() + "." + r.method()).toLowerCase(Locale.ENGLISH), ""));
            s.row(Cell.text(r.module()), Cell.text(r.className()), Cell.text(r.method()),
                    Cell.text(r.status(), statusStyle(r.status())), Cell.text(r.error()), Cell.text(r.category()),
                    Cell.text(defect), Cell.text(""), Cell.text(""), Cell.text(""));
        }
        return s;
    }

    // Sheet 5
    private Sheet defectSheet(List<Map<String, String>> allDefects) {
        Sheet s = new Sheet("5 Defect Summary").widths(14, 46, 12, 14, 36, 12);
        s.row(Cell.text("Defect Summary", Style.TITLE)).blank();
        if (allDefects.isEmpty()) {
            return note(s, "Input not provided: add the release's defects to "
                    + new File(inputDir, "defects.csv").getPath() + " (see README.md in that folder).");
        }
        List<Map<String, String>> defects = allDefects.stream().filter(this::appliesToRelease).toList();
        Map<String, int[]> bySeverity = new TreeMap<>();
        for (Map<String, String> d : defects) {
            int[] c = bySeverity.computeIfAbsent(d.getOrDefault("severity", "Not set"), k -> new int[2]);
            c[isOpen(d) ? 0 : 1]++;
        }
        s.textRow(Style.HEADER, "Severity", "Open", "Closed", "Total");
        bySeverity.forEach((sev, c) -> s.row(Cell.text(sev), Cell.number(c[0], c[0] > 0 ? Style.WARN : Style.NORMAL),
                Cell.number(c[1]), Cell.number(c[0] + c[1])));
        long blocking = defects.stream().filter(d -> isOpen(d) && isBlocking(d)).count();
        s.blank();
        kv(s, "Open blocker / critical defects", String.valueOf(blocking));
        s.blank();
        s.textRow(Style.HEADER, "Defect ID", "Title", "Severity", "Status", "Linked test (result in this run)", "Release");
        for (Map<String, String> d : defects) {
            String test = d.getOrDefault("linked test", "");
            String result = test.isEmpty() ? "" : runs.stream().filter(r -> matches(r, test)).map(TestRun::status)
                    .findFirst().orElse("not run");
            Style style = isOpen(d) && isBlocking(d) ? Style.FAIL : isOpen(d) ? Style.WARN : Style.NORMAL;
            s.row(Cell.text(d.getOrDefault("defect id", "")), Cell.text(d.getOrDefault("title", "")),
                    Cell.text(d.getOrDefault("severity", ""), style), Cell.text(d.getOrDefault("status", "")),
                    Cell.text(test.isEmpty() ? "" : test + " (" + result + ")"), Cell.text(d.getOrDefault("release", "")));
        }
        return s;
    }

    private boolean appliesToRelease(Map<String, String> d) {
        String release = d.getOrDefault("release", "").trim();
        return release.isEmpty() || releaseVersion.isEmpty() || release.equalsIgnoreCase(releaseVersion);
    }

    private static boolean isOpen(Map<String, String> d) {
        return !CLOSED_DEFECT_STATUSES.contains(d.getOrDefault("status", "").trim().toLowerCase(Locale.ENGLISH));
    }

    private static boolean isBlocking(Map<String, String> d) {
        return BLOCKING_SEVERITIES.contains(d.getOrDefault("severity", "").trim().toLowerCase(Locale.ENGLISH));
    }

    // Sheet 6
    private Sheet coverageSheet() {
        Sheet s = new Sheet("6 Automation Coverage").widths(30, 16, 18, 14, 26);
        s.row(Cell.text("Automation Coverage", Style.TITLE)).blank();
        s.row(Cell.text("Automated test cases are counted from this execution - run the full suite for release coverage.",
                Style.NOTE)).blank();
        List<Map<String, String>> manual = readInput("manual_test_counts.csv");
        Map<String, Set<String>> previous = previousReleaseTests();
        s.textRow(Style.HEADER, "Module", "Manual test cases", "Automated test cases", "Coverage", "Change vs previous release");
        List<TestRun> tests = runs.stream().filter(r -> !r.status().equals("SETUP FAILED")).toList();
        if (manual.isEmpty()) {
            group(TestRun::module).forEach((module, list) -> {
                int automated = (int) list.stream().filter(r -> !r.status().equals("SETUP FAILED")).map(TestRun::key).distinct().count();
                s.row(Cell.text(module), Cell.text("Not provided"), Cell.number(automated), Cell.text("-"),
                        Cell.text(change(automated, previous.get(module))));
            });
            s.blank();
            note(s, "Coverage % needs the manual test case count per module in "
                    + new File(inputDir, "manual_test_counts.csv").getPath() + " (see README.md in that folder).");
            return s;
        }
        for (Map<String, String> m : manual) {
            String module = m.getOrDefault("module", "");
            List<String> classes = splitList(m.getOrDefault("test classes", ""));
            int automated = (int) tests.stream().filter(r -> inModule(r.module(), r.className(), module, classes))
                    .map(TestRun::key).distinct().count();
            Set<String> before = new LinkedHashSet<>();
            previous.forEach((mod, keys) -> keys.stream()
                    .filter(k -> inModule(mod, k.substring(0, Math.max(0, k.indexOf('.'))), module, classes))
                    .forEach(before::add));
            String total = m.getOrDefault("manual test cases", "").trim();
            String coverage = "-";
            try {
                int manualCount = Integer.parseInt(total);
                coverage = manualCount > 0 ? String.format("%.1f%%", automated * 100.0 / manualCount) : "-";
            } catch (NumberFormatException e) {
                total = total.isEmpty() ? "Not provided" : total;
            }
            s.row(Cell.text(module), Cell.text(total), Cell.number(automated), Cell.text(coverage),
                    Cell.text(change(automated, previous.isEmpty() ? null : before)));
        }
        return s;
    }

    private static boolean inModule(String portal, String className, String module, List<String> classes) {
        if (!classes.isEmpty()) {
            return classes.stream().anyMatch(c -> c.equalsIgnoreCase(className));
        }
        return portal.equalsIgnoreCase(module);
    }

    private static String change(int now, Set<String> before) {
        if (before == null) {
            return "No previous release recorded";
        }
        int diff = now - before.size();
        return (diff > 0 ? "+" : "") + diff + " (was " + before.size() + ")";
    }

    /** Tests per portal in the latest recorded Release run of another release version. */
    private Map<String, Set<String>> previousReleaseTests() {
        List<HistoryRow> rows = readHistory().stream()
                .filter(h -> "release".equalsIgnoreCase(h.reportType()) && !h.release().equalsIgnoreCase(releaseVersion)
                        && !h.status().equals("SETUP FAILED"))
                .toList();
        String latest = rows.stream().map(HistoryRow::runKey).max(Comparator.comparing(k -> k.substring(k.indexOf('|') + 1)))
                .orElse(null);
        Map<String, Set<String>> byModule = new TreeMap<>();
        if (latest != null) {
            rows.stream().filter(h -> h.runKey().equals(latest))
                    .forEach(h -> byModule.computeIfAbsent(h.module(), k -> new LinkedHashSet<>()).add(h.testKey()));
        }
        return byModule;
    }

    // Sheet 7
    private Sheet stabilitySheet(List<HistoryRow> window) {
        Sheet s = new Sheet("7 Automation Stability").widths(34, 22, 12, 9, 9, 9, 9, 12, 30);
        s.row(Cell.text("Automation Stability", Style.TITLE)).blank();
        Map<String, List<HistoryRow>> byRun = new LinkedHashMap<>();
        window.forEach(h -> byRun.computeIfAbsent(h.runKey(), k -> new ArrayList<>()).add(h));
        if (byRun.size() < 3) {
            s.row(Cell.text("Only " + byRun.size() + " run(s) recorded so far - figures become meaningful after several runs.",
                    Style.NOTE)).blank();
        }
        s.row(Cell.text("Runs (latest " + byRun.size() + ")", Style.LABEL));
        s.textRow(Style.HEADER, "Build", "Date", "Release", "Tests", "Passed", "Failed", "Skipped", "Pass rate", "Duration");
        long totalDuration = 0;
        for (List<HistoryRow> run : byRun.values()) {
            HistoryRow first = run.get(0);
            List<HistoryRow> tests = run.stream().filter(h -> !h.status().equals("SETUP FAILED")).toList();
            int p = (int) tests.stream().filter(h -> h.status().equals("PASSED")).count();
            int f = (int) tests.stream().filter(h -> h.status().equals("FAILED")).count();
            int k = tests.size() - p - f;
            totalDuration += first.runDurationSec();
            s.row(Cell.text("#" + first.build()), Cell.text(first.timestamp().replace('T', ' ')), Cell.text(first.release()),
                    Cell.number(tests.size()), Cell.number(p), Cell.number(f, f > 0 ? Style.FAIL : Style.NORMAL),
                    Cell.number(k, k > 0 ? Style.WARN : Style.NORMAL), Cell.text(rate(p, tests.size())),
                    Cell.text(seconds(first.runDurationSec())));
        }
        if (!byRun.isEmpty()) {
            s.blank();
            kv(s, "Average run duration", seconds(totalDuration / byRun.size()));
        }

        // Per test across the runs
        Map<String, List<HistoryRow>> byTest = new TreeMap<>();
        window.stream().filter(h -> !h.status().equals("SETUP FAILED"))
                .forEach(h -> byTest.computeIfAbsent(h.testKey(), k -> new ArrayList<>()).add(h));
        int stable = 0;
        List<List<Cell>> unstable = new ArrayList<>();
        for (Map.Entry<String, List<HistoryRow>> e : byTest.entrySet()) {
            List<HistoryRow> h = e.getValue();
            int p = (int) h.stream().filter(x -> x.status().equals("PASSED")).count();
            int f = (int) h.stream().filter(x -> x.status().equals("FAILED")).count();
            int k = h.size() - p - f;
            int retried = h.stream().mapToInt(HistoryRow::retries).sum();
            if (f == 0 && k == 0 && retried == 0) {
                stable++;
                continue;
            }
            boolean flaky = p > 0 && f > 0;
            String pattern = String.join(" ", h.stream().map(x -> x.status().substring(0, 1)).toList());
            unstable.add(List.of(Cell.text(e.getKey()), Cell.text(h.get(0).module()), Cell.text(pattern), Cell.number(h.size()),
                    Cell.number(p), Cell.number(f, f > 0 ? Style.FAIL : Style.NORMAL), Cell.number(k, k > 0 ? Style.WARN : Style.NORMAL),
                    Cell.number(retried, retried > 0 ? Style.WARN : Style.NORMAL),
                    Cell.text(flaky ? "Flaky - passed in some runs and failed in others" : f > 0 ? "Failing" : k > 0 ? "Skipped in some runs" : "Needed retries",
                            flaky ? Style.WARN : f > 0 ? Style.FAIL : Style.NORMAL)));
        }
        s.blank();
        kv(s, "Tests that passed in every run", String.valueOf(stable));
        kv(s, "Tests with failures, skips or retries", String.valueOf(unstable.size()));
        if (!unstable.isEmpty()) {
            s.blank();
            s.textRow(Style.HEADER, "Test", "Portal", "Results (oldest first)", "Runs", "Passed", "Failed", "Skipped",
                    "Retries", "Assessment");
            unstable.forEach(s::row);
        }
        return s;
    }

    // Sheet 8
    private Sheet signOffSheet(List<Map<String, String>> allDefects, List<HistoryRow> window) {
        Sheet s = new Sheet("8 Release Sign-off").widths(36, 24, 24, 16);
        s.row(Cell.text("Release Sign-off (draft)", Style.TITLE)).blank();
        s.row(Cell.text("Prepared automatically from this execution. The decision and approvals are entered by the responsible people.",
                Style.NOTE)).blank();
        kv(s, "Release version", releaseVersion.isEmpty() ? "Not set" : releaseVersion);
        kv(s, "Build", build.jobName + " #" + build.number);
        kv(s, "Executed", date(start));
        s.blank();

        int passed = count("PASSED"), failed = count("FAILED"), skipped = count("SKIPPED");
        int total = passed + failed + skipped;
        double passRate = total == 0 ? 0 : passed * 100.0 / total;
        List<Map<String, String>> defects = allDefects.stream().filter(this::appliesToRelease).toList();
        long openBlocking = defects.stream().filter(d -> isOpen(d) && isBlocking(d)).count();

        s.textRow(Style.HEADER, "Exit criterion", "Target", "Actual", "Status");
        // A target that is not a number counts as not set
        Double minRate = parseDouble(setting("report.exit.min.pass.rate", ""));
        criterion(s, "Minimum pass rate (%)", minRate == null ? "" : String.valueOf(minRate),
                String.format("%.2f", passRate), minRate == null ? null : passRate >= minRate);
        Double maxBlocking = parseDouble(setting("report.exit.max.open.critical", ""));
        String maxText = maxBlocking == null ? "" : String.valueOf(maxBlocking.longValue());
        if (allDefects.isEmpty()) {
            criterion(s, "Maximum open blocker / critical defects", maxText, "Defect list not provided", null);
        } else {
            criterion(s, "Maximum open blocker / critical defects", maxText, String.valueOf(openBlocking),
                    maxBlocking == null ? null : openBlocking <= maxBlocking);
        }
        s.blank();
        s.row(Cell.text("Known risks", Style.LABEL));
        kv(s, "Failed tests", failed + (failed > 0 ? " - see sheet 4" : ""));
        kv(s, "Skipped tests", String.valueOf(skipped));
        kv(s, "Setup failures", String.valueOf(count("SETUP FAILED")));
        long flaky = window.stream().filter(h -> !h.status().equals("SETUP FAILED"))
                .collect(java.util.stream.Collectors.groupingBy(HistoryRow::testKey)).values().stream()
                .filter(h -> h.stream().anyMatch(x -> x.status().equals("PASSED")) && h.stream().anyMatch(x -> x.status().equals("FAILED")))
                .count();
        kv(s, "Flaky tests (sheet 7)", String.valueOf(flaky));
        kv(s, "Open defects", allDefects.isEmpty() ? "Defect list not provided" : String.valueOf(defects.stream().filter(ReleaseReportWorkbook::isOpen).count()));
        s.blank();
        s.row(Cell.text("Decision", Style.LABEL));
        s.textRow(Style.HEADER, "Field", "Entry", "", "");
        for (String field : List.of("Go / No-Go", "Conditions or comments", "Approved by (QA)", "Approved by (Development)",
                "Approved by (Product / Release)", "Date")) {
            s.row(Cell.text(field), Cell.text(""));
        }
        return s;
    }

    private static void criterion(Sheet s, String name, String target, String actual, Boolean met) {
        s.row(Cell.text(name), Cell.text(target.isEmpty() ? "Not set" : target), Cell.text(actual),
                met == null ? Cell.text("Target not set", Style.WARN) : met ? Cell.text("Met", Style.PASS) : Cell.text("Not met", Style.FAIL));
    }

    // ------------------------------------------------------------------ history

    /** History rows of the latest report.stability.runs runs, oldest first, including this run. */
    private List<HistoryRow> stabilityWindow() {
        int runsWanted = Integer.parseInt(setting("report.stability.runs", "10"));
        List<HistoryRow> all = new ArrayList<>(readHistory());
        all.addAll(currentHistoryRows());
        List<String> runKeys = all.stream().map(HistoryRow::runKey).distinct()
                .sorted(Comparator.comparing(k -> k.substring(k.indexOf('|') + 1))).toList();
        Set<String> keep = new LinkedHashSet<>(runKeys.subList(Math.max(0, runKeys.size() - runsWanted), runKeys.size()));
        return all.stream().filter(h -> keep.contains(h.runKey()))
                .sorted(Comparator.comparing((HistoryRow h) -> h.timestamp())).toList();
    }

    private List<HistoryRow> currentHistoryRows() {
        long runSeconds = start == null || end == null ? 0 : Math.max(0, (end.getTime() - start.getTime()) / 1000);
        return runs.stream().map(r -> new HistoryRow(build.number, timestamp, releaseVersion,
                reportType, r.module(), r.className(), r.method(), r.status(), r.retries(),
                runSeconds)).toList();
    }

    private static File historyFile() {
        return new File(setting("report.history.file", DEFAULT_HISTORY_FILE));
    }

    private List<HistoryRow> readHistory() {
        File file = historyFile();
        if (!file.isFile()) {
            return List.of();
        }
        List<HistoryRow> rows = new ArrayList<>();
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            for (String line : lines.subList(Math.min(1, lines.size()), lines.size())) {
                List<String> v = splitCsv(line);
                if (v.size() < 12) {
                    continue;
                }
                rows.add(new HistoryRow(v.get(0), v.get(1), v.get(2), v.get(3), v.get(5), v.get(6), v.get(7), v.get(8),
                        parseInt(v.get(9)), parseLong(v.get(11))));
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[WARN] Run history not readable (" + file + "): " + e.getMessage());
        }
        return rows;
    }

    /**
     * Appends this run to the history. Only Jenkins builds are recorded (local runs would distort the trend),
     * unless report.history.record=true.
     */
    private void recordHistory() {
        boolean record = Boolean.parseBoolean(setting("report.history.record",
                String.valueOf(EmailReportSender.BuildInfo.isJenkinsBuild())));
        if (!record) {
            return;
        }
        File file = historyFile();
        try {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            boolean newFile = !file.isFile() || file.length() == 0;
            try (Writer w = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
                if (newFile) {
                    w.write(HISTORY_HEADER + "\n");
                }
                for (HistoryRow h : currentHistoryRows()) {
                    w.write(String.join(",", csv(h.build()), csv(h.timestamp()), csv(h.release()), csv(h.reportType()),
                            csv(build.jobName), csv(h.module()), csv(h.className()), csv(h.method()), csv(h.status()),
                            String.valueOf(h.retries()), "0", String.valueOf(h.runDurationSec())) + "\n");
                }
            }
        } catch (IOException e) {
            System.err.println("[WARN] Run history not updated (" + file + "): " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ input files

    /**
     * Rows of an input CSV as header (lowercase) -> value. Lines starting with # are comments; a missing file
     * gives an empty list.
     */
    private List<Map<String, String>> readInput(String name) {
        File file = new File(inputDir, name);
        List<Map<String, String>> rows = new ArrayList<>();
        if (!file.isFile()) {
            return rows;
        }
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8).stream()
                    .map(l -> l.replace("﻿", "")).filter(l -> !l.isBlank() && !l.trim().startsWith("#")).toList();
            if (lines.isEmpty()) {
                return rows;
            }
            List<String> header = splitCsv(lines.get(0)).stream().map(h -> h.toLowerCase(Locale.ENGLISH)).toList();
            for (String line : lines.subList(1, lines.size())) {
                List<String> values = splitCsv(line);
                Map<String, String> row = new LinkedHashMap<>();
                for (int i = 0; i < header.size(); i++) {
                    row.put(header.get(i), i < values.size() ? values.get(i) : "");
                }
                if (row.values().stream().anyMatch(v -> !v.isBlank())) {
                    rows.add(row);
                }
            }
        } catch (IOException e) {
            System.err.println("[WARN] Report input not readable (" + file + "): " + e.getMessage());
        }
        return rows;
    }

    // ------------------------------------------------------------------ helpers

    private int count(String status) {
        return (int) runs.stream().filter(r -> r.status().equals(status)).count();
    }

    private Map<String, List<TestRun>> group(java.util.function.Function<TestRun, String> key) {
        Map<String, List<TestRun>> groups = new TreeMap<>();
        runs.forEach(r -> groups.computeIfAbsent(key.apply(r), k -> new ArrayList<>()).add(r));
        return groups;
    }

    private static void kv(Sheet s, String label, String value) {
        s.row(Cell.text(label, Style.LABEL), Cell.text(value));
    }

    private static Sheet note(Sheet s, String text) {
        s.row(Cell.text(text, Style.NOTE));
        return s;
    }

    private static Style statusStyle(String status) {
        return switch (status) {
            case "PASSED" -> Style.PASS;
            case "SKIPPED" -> Style.WARN;
            default -> Style.FAIL;
        };
    }

    private static String rate(int passed, int total) {
        return total == 0 ? "-" : String.format("%.2f%%", passed * 100.0 / total);
    }

    private static String date(Date d) {
        return d == null ? "N/A" : new SimpleDateFormat("dd MMM yyyy, hh:mm a z", Locale.ENGLISH).format(d);
    }

    private String duration() {
        return start == null || end == null ? "N/A" : seconds(Math.max(0, (end.getTime() - start.getTime()) / 1000));
    }

    private static String seconds(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return h > 0 ? h + " hr " + m + " min" : m > 0 ? m + " min " + s + " sec" : s + " sec";
    }

    private static String appHost() {
        try {
            return new java.net.URL(ConfigReader.get("url")).getHost();
        } catch (Exception e) {
            return String.valueOf(ConfigReader.get("url"));
        }
    }

    private static String errorMessage(Throwable t) {
        if (t == null) {
            return "";
        }
        String msg = t.getMessage();
        if (msg == null || msg.isBlank()) {
            msg = t.getClass().getSimpleName();
        }
        msg = msg.split("\\R", 2)[0].trim().replaceAll(" on instance \\S+", "");
        return msg.length() > MAX_ERROR_LENGTH ? msg.substring(0, MAX_ERROR_LENGTH) + "..." : msg;
    }

    /** Masks personal data that can appear in error messages: email addresses and long numbers (e.g. mobiles). */
    static String mask(String text) {
        return text.replaceAll("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+", "<email>")
                .replaceAll("(?<!\\d)(\\d{4})\\d{4,9}(\\d{2})(?!\\d)", "$1XXXX$2");
    }

    private static List<String> splitList(String value) {
        List<String> items = new ArrayList<>();
        for (String part : value.split("[;|]")) {
            if (!part.isBlank()) {
                items.add(part.trim());
            }
        }
        return items;
    }

    /** Splits one CSV line; commas inside double quotes are kept, values are trimmed and unquoted. */
    static List<String> splitCsv(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == ',' && !quoted) {
                values.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        values.add(cur.toString().trim());
        return values;
    }

    private static String csv(String value) {
        String v = value == null ? "" : value;
        return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }

    private static int parseInt(String v) {
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Double parseDouble(String v) {
        try {
            return v == null || v.isBlank() ? null : Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long parseLong(String v) {
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String setting(String key, String defaultValue) {
        String value = ConfigReader.get(key);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }
}
