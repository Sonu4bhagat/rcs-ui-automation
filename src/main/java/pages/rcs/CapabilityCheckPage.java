package pages.rcs;

import locators.rcs.CapabilityCheckLocators;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chromium.HasCdp;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import utils.ConfigReader;
import utils.ExtentReportManager;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Page object for the RCS portal Capability Check page, and the Capability Check flow of RCSCapabilityCheckFlowTest:
 * listing and headers (read from the UI), the "RCS Enabled" sheet rule for records of the past 7 days, the
 * Upload File -> Confirmation -> Preview dialogs (assistant read from the dropdown, CSV from a configured resource,
 * staged under a run-unique name), status polling, result downloads, search and the Last 7 Days filter.
 * The "...Problems" methods return what is not as expected (empty = as expected).
 *
 * Settings (config.properties, -D or environment): rcs.capability.csv, rcs.capability.assistant,
 * rcs.capability.mobile.header, rcs.capability.expected.headers, rcs.capability.status.poll.seconds,
 * rcs.capability.status.max.wait.seconds, rcs.capability.timeout.as.skip, rcs.capability.recent.sheet.downloadable,
 * rcs.capability.time.tolerance.minutes, rcs.download.dir.
 *
 * Records cannot be deleted from the UI, so every run adds one record ("autocap_&lt;run id&gt;_&lt;csv name&gt;").
 */
public class CapabilityCheckPage {

    /** "Uploaded At" in the listing, e.g. "21/12/2026, 12:27 PM". */
    public static final DateTimeFormatter LIST_TIME_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("dd/MM/yyyy, h:mm a").toFormatter(Locale.ENGLISH);
    /** Each side of the date range input, e.g. "December 15, 2026". */
    public static final DateTimeFormatter DATE_RANGE_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH);

    public static final String HEADING = "Capability Check";
    public static final String NO_RESULTS = "No Results Found";
    public static final String DEFAULT_CSV = "src/main/resources/campaign_contacts.csv";
    /** Headers seen on the page (override with rcs.capability.expected.headers, comma separated). */
    public static final String DEFAULT_EXPECTED_HEADERS = "File Name,Uploaded At,Uploaded By,Status,Total Count,"
            + "Enabled,Not Enabled,RCS Enabled,RCS Not Enabled";
    /** Download options named by the requirement; the UI may name them differently (see DownloadCheck). */
    public static final List<String> REQUIRED_DOWNLOADS = List.of("RCS Enabled and Disabled", "RCS Enabled", "RCS Disabled");

    // Column keys (mat-column-<key>) of the listing
    private static final String COL_NAME = "file_name";
    private static final String COL_UPLOADED_AT = "updated_at";
    private static final String COL_STATUS = "status";
    private static final String COL_ENABLED_SHEET = "total_capability_success_link";
    private static final Pattern MOBILE_HEADER = Pattern.compile("(?i)mobile|msisdn|phone|number|contact");

    // ==================== Records ====================

    /** Download action of a link cell: state none (hidden / N/A) / disabled / enabled. */
    public record LinkAction(String column, String header, String state, String text, boolean hasHref) {
        public boolean enabled() {
            return "enabled".equals(state);
        }
    }

    /** One listing row: cells by column key, and the download actions of the link columns. */
    public record Row(Map<String, String> cells, List<LinkAction> links, String statusDetail) {
        public String fileName() {
            return cells.getOrDefault(COL_NAME, "");
        }

        public String uploadedAt() {
            return cells.getOrDefault(COL_UPLOADED_AT, "");
        }

        public String status() {
            return cells.getOrDefault(COL_STATUS, "");
        }

        public LocalDateTime uploadedTime() {
            return parseListTime(uploadedAt());
        }

        public LinkAction link(String column) {
            return links.stream().filter(l -> l.column().equals(column)).findFirst().orElse(null);
        }
    }

    /** Headers as displayed, and the expected ones. */
    public record HeaderCheck(List<String> headers, List<String> expected, Map<String, String> columns) {
    }

    /** TC_03: the record checked, its RCS Enabled action and what happened. record null = no suitable record. */
    public record RestrictionResult(Row record, List<String> recent, LinkAction action, boolean expectDownloadable,
            String clickOutcome, String message, List<String> downloaded) {
    }

    /** Assistants offered, the one selected and the value the dropdown shows afterwards. */
    public record AssistantSelection(List<String> options, String selected, String retained) {
    }

    /** A file the UI should refuse; it is never submitted (cancelled before Upload). */
    public record NegativeUpload(String kind, String fileName, boolean confirmShown, boolean previewShown,
            List<String> headerOptions, boolean uploadEnabled, String message) {
        public boolean validated() {
            return !message.isEmpty() || (previewShown && (headerOptions.isEmpty() || !uploadEnabled))
                    || (!confirmShown && !previewShown);
        }
    }

    /** TC_06 upload outcome. */
    public record UploadResult(String fileName, String confirmFileName, String previewFileName, String mobileHeader,
            String toastType, String toastMessage, LocalDateTime uploadedAt, Row row, List<String> runRecords) {
        public boolean accepted() {
            return "success".equals(toastType);
        }
    }

    /** One status check of the polling. */
    public record StatusCheck(LocalDateTime at, String status) {
    }

    /** Polling result: last status, every check, and whether the timeout was reached. */
    public record PollResult(String status, List<StatusCheck> checks, boolean timedOut, Duration elapsed,
            String failureReason) {
        public boolean completed() {
            return isCompleted(status);
        }

        public boolean failed() {
            return isFailed(status);
        }
    }

    /** One download option of the record: its state and the file received. */
    public record DownloadCheck(String option, String state, String file, long size, List<String> header, int dataRows,
            String outcome) {
        public boolean downloaded() {
            return file != null && !file.isEmpty();
        }
    }

    /** A search: listed file names and the empty-list message. */
    public record SearchOutcome(String term, List<String> names, boolean noResults, String message) {
    }

    /** TC_09 checks. */
    public record SearchChecks(int initialCount, List<String> initialNames, SearchOutcome full, SearchOutcome partial,
            SearchOutcome unknown, String searchTextAfterClear, int restoredCount, List<String> restoredNames,
            Row record) {
    }

    /** TC_10 result. */
    public record DateFilterResult(String rangeText, LocalDate from, LocalDate to, String zone, LocalDate today,
            List<Row> rows, List<String> outside, List<String> undated, boolean noResults, Row uploadedRow,
            Long minutesFromUpload) {
    }

    // ==================== State ====================

    private final WebDriver driver;
    private final WebDriverWait wait;
    private final Duration timeout;
    private final String runId;
    private final String prefix;
    private final Path stagingDir;
    private String capabilityUrl;
    private String selectedAssistant;
    private String uploadedName;
    private LocalDateTime uploadedAt;
    private String lastStatus;
    // The CSV is submitted at most once per run (also when TestNG retries TC_06)
    private UploadResult lastUpload;
    private boolean uploadSubmitted;
    private List<NegativeUpload> invalidChecks;

    public CapabilityCheckPage(WebDriver driver) {
        this.driver = driver;
        int seconds = base.DriverFactory.isHeadlessModeEnabled() ? 45 : 30;
        this.timeout = Duration.ofSeconds(seconds);
        this.wait = new WebDriverWait(driver, timeout);
        this.wait.ignoring(StaleElementReferenceException.class);
        this.runId = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"))
                + ThreadLocalRandom.current().nextInt(10, 100);
        this.prefix = "autocap_" + runId + "_";
        this.stagingDir = Paths.get("target", "capability-upload", runId);
    }

    public String getRunPrefix() {
        return prefix;
    }

    public String getSelectedAssistant() {
        return selectedAssistant;
    }

    public String getUploadedName() {
        return uploadedName;
    }

    public String getLastStatus() {
        return lastStatus;
    }

    // ==================== Navigation ====================

    public boolean isMenuVisible() {
        try {
            return wait.until(ExpectedConditions.visibilityOfElementLocated(CapabilityCheckLocators.CAPABILITY_CHECK_MENU))
                    .isDisplayed();
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Opens Capability Check from the side menu (or its route), waits for the listing and returns the URL. */
    public String navigateToCapabilityCheck() {
        ExtentReportManager.logStep("Navigate to Capability Check");
        try {
            WebElement menu = wait.until(ExpectedConditions.elementToBeClickable(CapabilityCheckLocators.CAPABILITY_CHECK_MENU));
            jsScrollIntoView(menu);
            menu.click();
            new WebDriverWait(driver, Duration.ofSeconds(15)).until(ExpectedConditions.urlContains("/capability"));
        } catch (TimeoutException | ElementClickInterceptedException e) {
            // Route: /rcs/cst/<service id>/capability - same base as the current portal page
            String url = driver.getCurrentUrl().split("\\?")[0];
            int cst = url.indexOf("/cst/");
            if (cst < 0) {
                throw e;
            }
            int end = url.indexOf('/', cst + 5);
            driver.navigate().to((end < 0 ? url : url.substring(0, end)) + "/capability");
        }
        wait.until(ExpectedConditions.visibilityOfElementLocated(CapabilityCheckLocators.PAGE_HEADING));
        waitForListSettled();
        capabilityUrl = driver.getCurrentUrl().split("\\?")[0];
        ExtentReportManager.logPass("Capability Check opened: " + capabilityUrl);
        return capabilityUrl;
    }

    public boolean isReachable() {
        return capabilityUrl != null;
    }

    public String getHeadingText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(CapabilityCheckLocators.PAGE_HEADING)).getText().trim();
    }

    /** Listing shown: the table or the "No Results Found" message. */
    public boolean isListingDisplayed() {
        return isDisplayed(CapabilityCheckLocators.TABLE) || isDisplayed(CapabilityCheckLocators.NO_RESULTS);
    }

    /** Back on the listing with no dialog open and no search text (the date range is kept). */
    public void showListing() {
        closeOpenDialogs();
        if (capabilityUrl != null && !driver.getCurrentUrl().split("\\?")[0].equals(capabilityUrl)) {
            navigateToCapabilityCheck();
        }
        if (!getSearchText().isEmpty()) {
            clearSearch();
        }
    }

    // ==================== Listing ====================

    /** Waits until the listing shows rows or "No Results Found" and stays unchanged for two reads. */
    public void waitForListSettled() {
        final String[] last = { "" };
        final int[] stable = { 0 };
        try {
            new WebDriverWait(driver, timeout).pollingEvery(Duration.ofMillis(400)).until(d -> {
                String state = listState();
                boolean loaded = !state.startsWith("0|") || state.endsWith("|true");
                stable[0] = loaded && state.equals(last[0]) ? stable[0] + 1 : 0;
                last[0] = state;
                return stable[0] >= 2;
            });
        } catch (TimeoutException e) {
            // The caller's checks report what is shown
        }
    }

    private String listState() {
        return str(js().executeScript(
                "var rows = [...new Set(document.querySelectorAll('mat-row, tr[mat-row], tr.mat-mdc-row'))];"
                        + "var none = [...document.querySelectorAll('h3')].some(h => h.offsetParent && h.innerText.trim() === 'No Results Found');"
                        + "return rows.length + '|' + rows.map(r => r.innerText.replace(/\\s+/g, ' ').trim()).join('#') + '|' + none;"));
    }

    public boolean isNoResultsDisplayed() {
        return listState().endsWith("|true");
    }

    /** Header texts in display order with their column keys (mat-column-&lt;key&gt;), read from the DOM. */
    @SuppressWarnings("unchecked")
    public Map<String, String> readColumns() {
        Object raw = js().executeScript(
                "var hs = [...new Set(document.querySelectorAll('mat-header-cell, th[mat-header-cell], th.mat-mdc-header-cell, thead th'))];"
                        + "return hs.map(h => { var k = (h.className.match(/mat-column-([\\w-]+)/) || [])[1] || ('#' + hs.indexOf(h));"
                        + " return [k, h.innerText.replace(/\\s+/g, ' ').trim()]; });");
        Map<String, String> columns = new LinkedHashMap<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                List<Object> pair = (List<Object>) o;
                columns.put(str(pair.get(0)), str(pair.get(1)));
            }
        }
        return columns;
    }

    public HeaderCheck checkHeaders() {
        ExtentReportManager.logStep("Read the listing headers from the page");
        Map<String, String> columns = readColumns();
        List<String> headers = new ArrayList<>(columns.values());
        List<String> expected = Arrays.stream(setting("rcs.capability.expected.headers", DEFAULT_EXPECTED_HEADERS).split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        ExtentReportManager.logInfo("Headers shown: " + headers + " | expected: " + expected);
        return new HeaderCheck(headers, expected, columns);
    }

    /** Missing / blank / duplicated / out-of-order headers. Fields the page does not show are logged, not failed. */
    public static List<String> headerProblems(HeaderCheck check) {
        List<String> problems = new ArrayList<>();
        List<String> shown = check.headers();
        if (shown.isEmpty()) {
            problems.add("No headers shown");
            return problems;
        }
        if (shown.stream().anyMatch(String::isBlank)) {
            problems.add("Blank header in " + shown);
        }
        if (new HashSet<>(shown).size() != shown.size()) {
            problems.add("Duplicated header in " + shown);
        }
        for (String e : check.expected()) {
            if (shown.stream().noneMatch(h -> h.equalsIgnoreCase(e))) {
                problems.add("Expected header missing: '" + e + "'");
            }
        }
        List<String> order = shown.stream().filter(h -> check.expected().stream().anyMatch(h::equalsIgnoreCase)).toList();
        List<String> expectedOrder = check.expected().stream()
                .filter(e -> shown.stream().anyMatch(e::equalsIgnoreCase)).toList();
        if (!lower(order).equals(lower(expectedOrder))) {
            problems.add("Header sequence " + order + ", expected " + expectedOrder);
        }
        // Fields the requirement names "wherever displayed"
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("file name", "(?i).*file.*name.*|.*name.*");
        fields.put("assistant", "(?i).*assistant.*");
        fields.put("status", "(?i).*status.*");
        fields.put("created date", "(?i).*(created|uploaded).*(on|at|date).*");
        fields.put("actions / downloads", "(?i).*(action|download|rcs enabled|rcs not enabled).*");
        fields.forEach((field, regex) -> {
            if (shown.stream().anyMatch(h -> h.matches(regex))) {
                ExtentReportManager.logInfo("Listing field '" + field + "': "
                        + shown.stream().filter(h -> h.matches(regex)).toList());
            } else {
                ExtentReportManager.logWarning("Listing field '" + field + "' is not displayed by the page");
            }
        });
        return problems;
    }

    /** Rows currently listed (cells by column key, link-column actions). */
    @SuppressWarnings("unchecked")
    public List<Row> getRows() {
        Object raw = js().executeScript(
                "var rows = [...new Set(document.querySelectorAll('mat-row, tr[mat-row], tr.mat-mdc-row'))];"
                        + "var heads = {}; document.querySelectorAll('mat-header-cell, th').forEach(h => {"
                        + " var k = (h.className.match(/mat-column-([\\w-]+)/) || [])[1]; if (k) heads[k] = h.innerText.replace(/\\s+/g,' ').trim(); });"
                        + "function vis(e) { return !!(e.offsetWidth || e.offsetHeight || e.getClientRects().length); }"
                        + "return rows.map(r => { var cells = {}, links = [], detail = '';"
                        + " [...r.querySelectorAll('mat-cell, td')].forEach(c => {"
                        + "  var k = (c.className.match(/mat-column-([\\w-]+)/) || [])[1]; if (!k) return;"
                        + "  var t = c.innerText.replace(/\\s+/g, ' ').trim(); cells[k] = t;"
                        + "  if (k === 'status') { detail = [...c.querySelectorAll('[title],[mattooltip],[ng-reflect-message]')]"
                        + "   .map(e => e.getAttribute('title') || e.getAttribute('mattooltip') || e.getAttribute('ng-reflect-message')).filter(x => x).join(' | '); }"
                        + "  if (/_link$/.test(k)) {"
                        + "   var acts = [...c.querySelectorAll('a, button, [role=button], mat-icon, i, img, svg')].filter(vis);"
                        + "   var state = 'none';"
                        + "   if (acts.length) { var off = acts.every(a => a.disabled || a.getAttribute('aria-disabled') === 'true'"
                        + "     || /disabled/.test(a.className && a.className.baseVal !== undefined ? a.className.baseVal : a.className)"
                        + "     || getComputedStyle(a).pointerEvents === 'none' || (a.closest('[disabled]') !== null));"
                        + "     state = off ? 'disabled' : 'enabled'; }"
                        + "   links.push([k, heads[k] || k, state, t, acts.some(a => a.tagName === 'A' && a.getAttribute('href'))]); }"
                        + " }); return [cells, links, detail]; });");
        List<Row> rows = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                List<Object> r = (List<Object>) o;
                Map<String, String> cells = new LinkedHashMap<>();
                ((Map<String, Object>) r.get(0)).forEach((k, v) -> cells.put(k, str(v)));
                List<LinkAction> links = new ArrayList<>();
                for (Object l : (List<Object>) r.get(1)) {
                    List<Object> a = (List<Object>) l;
                    links.add(new LinkAction(str(a.get(0)), str(a.get(1)), str(a.get(2)), str(a.get(3)),
                            Boolean.TRUE.equals(a.get(4))));
                }
                rows.add(new Row(cells, links, str(r.get(2))));
            }
        }
        return rows;
    }

    public List<String> getListedNames() {
        return getRows().stream().map(Row::fileName).toList();
    }

    public static LocalDateTime parseListTime(String text) {
        try {
            return LocalDateTime.parse(text.replaceAll("\\s+", " ").trim(), LIST_TIME_FORMAT);
        } catch (DateTimeParseException | NullPointerException e) {
            return null;
        }
    }

    // ==================== Search / refresh / date range ====================

    public void search(String text) {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(CapabilityCheckLocators.SEARCH_INPUT));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(text);
        input.sendKeys(Keys.ENTER);
        // The list reloads after a debounce: wait until it shows only matching rows or "No Results Found"
        try {
            new WebDriverWait(driver, timeout).pollingEvery(Duration.ofMillis(400)).until(d -> {
                List<String> names = getListedNames();
                return isNoResultsDisplayed() || (!names.isEmpty()
                        && names.stream().allMatch(n -> n.toLowerCase().contains(text.toLowerCase())));
            });
        } catch (TimeoutException e) {
            // reported by the caller's checks
        }
        waitForListSettled();
    }

    public String getSearchText() {
        List<WebElement> input = findNow(CapabilityCheckLocators.SEARCH_INPUT);
        return input.isEmpty() ? "" : str(input.get(0).getAttribute("value")).trim();
    }

    public void clearSearch() {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(CapabilityCheckLocators.SEARCH_INPUT));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(Keys.ENTER);
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> getSearchText().isEmpty());
        } catch (TimeoutException e) {
            // reported by the caller's checks
        }
        waitForListSettled();
    }

    /** Toolbar Refresh (reloads the list data); re-runs the search when the button is not available. */
    public void refreshList() {
        List<WebElement> buttons = findNow(CapabilityCheckLocators.REFRESH_BUTTON).stream()
                .filter(WebElement::isDisplayed).toList();
        if (buttons.isEmpty()) {
            String term = getSearchText();
            if (term.isEmpty()) {
                clearSearch();
            } else {
                search(term);
            }
            return;
        }
        WebElement refresh = buttons.get(0);
        jsScrollIntoView(refresh);
        refresh.click();
        // Refresh must only reload the list: a dialog opening means a wrong button was clicked
        if (openDialogCount() > 0) {
            ExtentReportManager.logWarning("A dialog opened on Refresh ('" + topDialogTitle() + "'), closed again");
            closeOpenDialogs();
        }
        waitForListSettled();
    }

    public void selectDateRange(String option) {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(CapabilityCheckLocators.DATE_RANGE_INPUT));
        jsScrollIntoView(input);
        input.click();
        wait.until(ExpectedConditions.elementToBeClickable(CapabilityCheckLocators.dateRangeOption(option))).click();
        wait.until(d -> !getDateRangeText().isEmpty());
        waitForListSettled();
    }

    public String getDateRangeText() {
        List<WebElement> input = findNow(CapabilityCheckLocators.DATE_RANGE_INPUT);
        return input.isEmpty() ? "" : str(js().executeScript("return arguments[0].value;", input.get(0))).trim();
    }

    private LocalDate[] selectedRange() {
        String[] parts = getDateRangeText().split("\\s+-\\s+");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new LocalDate[] { LocalDate.parse(parts[0].trim(), DATE_RANGE_FORMAT),
                    LocalDate.parse(parts[1].trim(), DATE_RANGE_FORMAT) };
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Time zone the browser renders dates in. */
    public ZoneId browserZone() {
        try {
            return ZoneId.of(str(js().executeScript("return Intl.DateTimeFormat().resolvedOptions().timeZone;")));
        } catch (RuntimeException e) {
            return ZoneId.systemDefault();
        }
    }

    // ==================== TC_03 - RCS Enabled sheet of recent records ====================

    /**
     * Finds a Completed record uploaded within the past 7 days (browser time zone; not a record of this run) and
     * checks its "RCS Enabled" download action without forcing it: a disabled action gets an ordinary click only,
     * an enabled one is not clicked when the rule says it must not be downloadable. Any file the browser saves
     * meanwhile is reported. record null = no suitable record (blocked).
     */
    public RestrictionResult checkRecentEnabledSheet() throws IOException {
        ExtentReportManager.logStep("Find a Completed record of the past 7 days and check its RCS Enabled sheet");
        showListing();
        boolean expectDownloadable = Boolean.parseBoolean(setting("rcs.capability.recent.sheet.downloadable", "false"));
        LocalDate today = LocalDate.now(browserZone());
        List<Row> rows = getRows();
        List<Row> recent = rows.stream().filter(r -> !r.fileName().startsWith(prefix)).filter(r -> {
            LocalDateTime t = r.uploadedTime();
            return t != null && !t.toLocalDate().isBefore(today.minusDays(6)) && !t.toLocalDate().isAfter(today);
        }).toList();
        List<String> recentDesc = recent.stream().map(r -> r.fileName() + " (" + r.uploadedAt() + ", " + r.status() + ")").toList();
        ExtentReportManager.logInfo(rows.size() + " record(s) listed; " + recent.size() + " within the past 7 days: " + recentDesc);
        Row record = recent.stream().filter(r -> isCompleted(r.status())).findFirst().orElse(null);
        if (record == null) {
            return new RestrictionResult(null, recentDesc, null, expectDownloadable, "", "", List.of());
        }
        LinkAction action = record.link(COL_ENABLED_SHEET);
        if (action == null) {
            action = record.links().stream().filter(l -> l.header().equalsIgnoreCase("RCS Enabled")).findFirst()
                    .orElse(new LinkAction(COL_ENABLED_SHEET, "RCS Enabled", "none", "", false));
        }
        ExtentReportManager.logInfo("Record " + record.fileName() + " (" + record.uploadedAt() + "): '" + action.header()
                + "' action " + action.state() + (action.text().isEmpty() ? "" : " ('" + action.text() + "')"));

        File dir = prepareDownloads();
        Set<String> before = listFiles(dir);
        markToastsSeen();
        String clickOutcome = "not clicked";
        if ("disabled".equals(action.state())) {
            // An ordinary user click only - never a script click on a disabled control
            WebElement element = linkElement(record.fileName(), action.column());
            try {
                element.click();
                clickOutcome = "clicked, no effect expected";
            } catch (WebDriverException e) {
                clickOutcome = "not clickable (" + e.getClass().getSimpleName() + ")";
            }
        }
        String[] toast = waitForNewToast(Duration.ofSeconds(3));
        List<String> downloaded = newFiles(dir, before, Duration.ofSeconds(5));
        return new RestrictionResult(record, recentDesc, action, expectDownloadable, clickOutcome,
                toast == null ? "" : toast[1], downloaded);
    }

    public static List<String> restrictionProblems(RestrictionResult r) {
        List<String> problems = new ArrayList<>();
        if (r.record() == null) {
            return problems;
        }
        if (r.expectDownloadable()) {
            if (!r.action().enabled()) {
                problems.add("'" + r.action().header() + "' of " + r.record().fileName() + " is " + r.action().state()
                        + ", expected downloadable");
            }
        } else if (r.action().enabled()) {
            problems.add("'" + r.action().header() + "' of " + r.record().fileName() + " (" + r.record().uploadedAt()
                    + ") is enabled, but the RCS Enabled sheet must not be downloadable within the past 7 days");
        }
        if (!r.downloaded().isEmpty()) {
            problems.add("A file was downloaded: " + r.downloaded());
        }
        return problems;
    }

    // ==================== TC_04 / TC_05 - Upload dialog and assistant ====================

    public boolean isUploadButtonDisplayed() {
        return isDisplayed(CapabilityCheckLocators.UPLOAD_FILE_BUTTON);
    }

    public boolean isUploadButtonEnabled() {
        List<WebElement> b = findNow(CapabilityCheckLocators.UPLOAD_FILE_BUTTON);
        return !b.isEmpty() && b.get(0).isEnabled();
    }

    /** Clicks Upload File and returns whether the Upload File dialog opened. */
    public boolean openUploadDialog() {
        ExtentReportManager.logStep("Click Upload File");
        if (isDisplayed(CapabilityCheckLocators.UPLOAD_DIALOG_TITLE)) {
            return true;
        }
        WebElement button = wait.until(ExpectedConditions.elementToBeClickable(CapabilityCheckLocators.UPLOAD_FILE_BUTTON));
        jsScrollIntoView(button);
        button.click();
        try {
            wait.until(ExpectedConditions.visibilityOfElementLocated(CapabilityCheckLocators.UPLOAD_DIALOG_TITLE));
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean isUploadDialogOpen() {
        return isDisplayed(CapabilityCheckLocators.UPLOAD_DIALOG_TITLE);
    }

    public boolean isAssistantDropdownDisplayed() {
        return isDisplayed(CapabilityCheckLocators.ASSISTANT_SELECT);
    }

    public boolean isAssistantDropdownEnabled() {
        List<WebElement> s = findNow(CapabilityCheckLocators.ASSISTANT_SELECT);
        return !s.isEmpty() && !str(s.get(0).getAttribute("class")).contains("ng-select-disabled");
    }

    /**
     * Reads the assistants offered (dropdown opened and closed again), selects the configured one
     * (rcs.capability.assistant) or else the first offered, and reads back the value shown.
     * selected is empty when none is offered.
     */
    public AssistantSelection selectAssistantFromDropdown() {
        ExtentReportManager.logStep("Open the Assistant dropdown and select an assistant");
        List<String> options = readDropdownOptions(CapabilityCheckLocators.ASSISTANT_SELECT);
        ExtentReportManager.logInfo("Assistants offered: " + options);
        if (options.isEmpty()) {
            return new AssistantSelection(options, "", selectedValue(CapabilityCheckLocators.ASSISTANT_SELECT));
        }
        String wanted = setting("rcs.capability.assistant", "");
        String choice = options.stream().filter(o -> !wanted.isEmpty() && o.equalsIgnoreCase(wanted)).findFirst()
                .orElse(options.get(0));
        if (!wanted.isEmpty() && !choice.equalsIgnoreCase(wanted)) {
            ExtentReportManager.logWarning("Configured assistant '" + wanted + "' is not offered; using " + choice);
        }
        selectOption(CapabilityCheckLocators.ASSISTANT_SELECT, choice);
        String retained = selectedValue(CapabilityCheckLocators.ASSISTANT_SELECT);
        selectedAssistant = choice;
        ExtentReportManager.logInfo("Assistant selected: " + choice + " | shown: " + retained);
        return new AssistantSelection(options, choice, retained);
    }

    // ==================== TC_06 - CSV upload ====================

    /** The configured CSV (rcs.capability.csv, relative to the project), not staged. */
    public static File configuredCsv() {
        return new File(setting("rcs.capability.csv", DEFAULT_CSV)).getAbsoluteFile();
    }

    /** What makes the configured CSV unusable (missing, empty, not .csv). */
    public static List<String> csvProblems(File csv) {
        List<String> problems = new ArrayList<>();
        if (!csv.isFile()) {
            problems.add("CSV not found: " + csv.getPath() + " (set rcs.capability.csv)");
        } else {
            if (csv.length() == 0) {
                problems.add("CSV is empty: " + csv.getName());
            }
            if (!csv.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                problems.add("Not a .csv file: " + csv.getName());
            }
        }
        return problems;
    }

    /**
     * Tries an unsupported extension (.txt) and an empty .csv through the Upload File dialog and reads the
     * validation the UI shows. Neither is ever submitted: each attempt is cancelled before Upload.
     */
    public List<NegativeUpload> tryInvalidFiles() throws IOException {
        if (invalidChecks != null) {
            ExtentReportManager.logInfo("Invalid file checks already done by this run");
            return invalidChecks;
        }
        Files.createDirectories(stagingDir);
        Path txt = stagingDir.resolve(prefix + "unsupported.txt");
        Files.writeString(txt, "not a csv file\r\n", StandardCharsets.UTF_8);
        Path empty = stagingDir.resolve(prefix + "empty.csv");
        Files.write(empty, new byte[0]);
        List<NegativeUpload> results = new ArrayList<>();
        results.add(tryInvalidFile("unsupported extension", txt.toFile()));
        results.add(tryInvalidFile("empty CSV", empty.toFile()));
        invalidChecks = results;
        return results;
    }

    private NegativeUpload tryInvalidFile(String kind, File file) {
        ExtentReportManager.logStep("Select " + kind + " file " + file.getName() + " (cancelled before Upload)");
        closeOpenDialogs();
        openUploadDialog();
        if (selectedAssistant != null) {
            selectOption(CapabilityCheckLocators.ASSISTANT_SELECT, selectedAssistant);
        }
        markToastsSeen();
        wait.until(ExpectedConditions.presenceOfElementLocated(CapabilityCheckLocators.FILE_INPUT)).sendKeys(file.getAbsolutePath());
        String step = waitForStep(Duration.ofSeconds(8));
        boolean confirmShown = "confirm".equals(step);
        boolean previewShown = false;
        List<String> headerOptions = List.of();
        boolean uploadEnabled = false;
        String message = "toast".equals(step) || "error".equals(step) ? readMessage() : "";
        if (confirmShown && file.getName().endsWith(".csv")) {
            // An empty CSV may only be refused at the Preview step: look at it, then cancel
            clickSafely(CapabilityCheckLocators.CONFIRM_PROCEED);
            String next = waitForStep(Duration.ofSeconds(20), "confirm");
            previewShown = "preview".equals(next);
            if (previewShown) {
                // An empty file opens a blank Preview (no header dropdown, Upload disabled)
                try {
                    new WebDriverWait(driver, Duration.ofSeconds(3)).until(d -> isDisplayed(CapabilityCheckLocators.HEADER_SELECT));
                    headerOptions = readDropdownOptions(CapabilityCheckLocators.HEADER_SELECT);
                } catch (TimeoutException e) {
                    headerOptions = List.of();
                }
                List<WebElement> upload = findNow(CapabilityCheckLocators.PREVIEW_UPLOAD);
                uploadEnabled = !upload.isEmpty() && upload.get(0).isEnabled();
            }
            if (message.isEmpty()) {
                message = readMessage();
            }
        }
        closeOpenDialogs(Duration.ofSeconds(3)); // a Preview that is still loading opens late
        NegativeUpload result = new NegativeUpload(kind, file.getName(), confirmShown, previewShown, headerOptions,
                uploadEnabled, message);
        String summary = kind + ": confirm shown=" + confirmShown + ", preview shown=" + previewShown
                + ", header options=" + headerOptions.size() + ", Upload enabled=" + uploadEnabled
                + (message.isEmpty() ? "" : ", message '" + message + "'");
        if (result.validated()) {
            ExtentReportManager.logPass("Refused by the UI - " + summary);
        } else {
            ExtentReportManager.logWarning("No validation shown before Upload - " + summary);
        }
        return result;
    }

    /**
     * Uploads a run-unique copy of the configured CSV: Upload File -> assistant -> file -> Confirmation (Proceed)
     * -> Preview (mobile number header) -> Upload; waits for the toast and for the record in the listing.
     */
    public UploadResult uploadCsv() throws IOException {
        if (lastUpload != null && lastUpload.accepted()) {
            ExtentReportManager.logInfo("Already uploaded by this run, not uploaded again: " + lastUpload.fileName());
            return lastUpload;
        }
        if (uploadSubmitted) {
            return adoptSubmittedUpload();
        }
        File source = configuredCsv();
        Files.createDirectories(stagingDir);
        Path staged = stagingDir.resolve(prefix + source.getName());
        Files.copy(source.toPath(), staged, StandardCopyOption.REPLACE_EXISTING);
        String name = staged.getFileName().toString();
        ExtentReportManager.logStep("Upload " + name + " (copy of " + source.getName() + ") with assistant " + selectedAssistant);

        closeOpenDialogs();
        openUploadDialog();
        selectOption(CapabilityCheckLocators.ASSISTANT_SELECT, selectedAssistant);
        markToastsSeen();
        wait.until(ExpectedConditions.presenceOfElementLocated(CapabilityCheckLocators.FILE_INPUT))
                .sendKeys(staged.toAbsolutePath().toString());
        if (!"confirm".equals(waitForStep(Duration.ofSeconds(15)))) {
            String message = readMessage();
            closeOpenDialogs();
            return new UploadResult(name, "", "", "", "", "Confirmation not shown " + message, null, null, List.of());
        }
        String confirmName = textOf(CapabilityCheckLocators.CONFIRM_FILE_NAME);
        clickSafely(CapabilityCheckLocators.CONFIRM_PROCEED);
        wait.until(ExpectedConditions.visibilityOfElementLocated(CapabilityCheckLocators.PREVIEW_TITLE));
        String previewName = str(js().executeScript("var i = document.querySelector('input#preview_file_name'); return i ? i.value : '';")).trim();

        List<String> headers = readDropdownOptions(CapabilityCheckLocators.HEADER_SELECT);
        String wanted = setting("rcs.capability.mobile.header", "");
        String header = headers.stream().filter(h -> !wanted.isEmpty() && h.equalsIgnoreCase(wanted)).findFirst()
                .orElse(headers.stream().filter(h -> MOBILE_HEADER.matcher(h).find()).findFirst()
                        .orElse(headers.isEmpty() ? "" : headers.get(0)));
        ExtentReportManager.logInfo("Confirmation shows '" + confirmName + "', Preview shows '" + previewName
                + "'; headers offered " + headers + ", mobile number header: " + header);
        if (header.isEmpty()) {
            closeOpenDialogs();
            return new UploadResult(name, confirmName, previewName, "", "", "No header offered in the Preview", null, null, List.of());
        }
        selectOption(CapabilityCheckLocators.HEADER_SELECT, header);
        WebElement upload = wait.until(ExpectedConditions.elementToBeClickable(CapabilityCheckLocators.PREVIEW_UPLOAD));
        uploadSubmitted = true;
        upload.click();
        String[] toast = waitForNewToast(Duration.ofSeconds(60));
        LocalDateTime at = LocalDateTime.now(browserZone());
        try {
            new WebDriverWait(driver, Duration.ofSeconds(15)).until(d -> !isDisplayed(CapabilityCheckLocators.PREVIEW_TITLE)
                    && !isDisplayed(CapabilityCheckLocators.UPLOAD_DIALOG_TITLE));
        } catch (TimeoutException e) {
            closeOpenDialogs();
        }
        String type = toast == null ? "" : toast[0];
        String message = toast == null ? "" : toast[1];
        ExtentReportManager.logInfo("Upload toast [" + type + "] '" + message + "'");
        Row row = null;
        List<String> runRecords = List.of();
        if ("success".equals(type)) {
            uploadedName = name;
            uploadedAt = at;
            row = waitForRecord(name);
            search(prefix.substring(0, prefix.length() - 1));
            runRecords = getListedNames();
            clearSearch();
            if (row != null) {
                lastStatus = row.status();
                ExtentReportManager.logInfo("Listed: " + row.fileName() + " | " + row.uploadedAt() + " | status " + row.status());
            }
        }
        lastUpload = new UploadResult(name, confirmName, previewName, header, type, message, at, row, runRecords);
        return lastUpload;
    }

    /**
     * Upload was already clicked once in this run but no success was seen (e.g. TC_06 retried): the file is not
     * submitted again - the record is looked up in the listing instead.
     */
    private UploadResult adoptSubmittedUpload() {
        String name = prefix + configuredCsv().getName();
        ExtentReportManager.logStep("Upload of " + name + " was already submitted by this run - not uploaded again;"
                + " looking it up in the listing");
        closeOpenDialogs();
        Row row = waitForRecord(name);
        if (row == null) {
            return new UploadResult(name, name, name, "", "", "submitted once already, not listed", null, null, List.of());
        }
        uploadedName = name;
        uploadedAt = row.uploadedTime();
        lastStatus = row.status();
        lastUpload = new UploadResult(name, name, name, "", "success", "submitted earlier in this run", uploadedAt, row,
                List.of(name));
        return lastUpload;
    }

    /** Searches the record by its full name, refreshing until it is listed (up to the page timeout). */
    private Row waitForRecord(String name) {
        search(name);
        try {
            return new WebDriverWait(driver, timeout.multipliedBy(2)).pollingEvery(Duration.ofSeconds(3)).until(d -> {
                Row row = findRow(name);
                if (row == null) {
                    refreshList();
                }
                return row;
            });
        } catch (TimeoutException e) {
            return null;
        } finally {
            clearSearch();
        }
    }

    private Row findRow(String name) {
        return getRows().stream().filter(r -> r.fileName().equals(name)).findFirst().orElse(null);
    }

    public List<String> uploadProblems(UploadResult r) {
        List<String> problems = new ArrayList<>();
        if (!r.confirmFileName().equals(r.fileName())) {
            problems.add("Confirmation shows '" + r.confirmFileName() + "', expected " + r.fileName());
        }
        if (!r.previewFileName().isEmpty() && !r.previewFileName().equals(r.fileName())) {
            problems.add("Preview shows '" + r.previewFileName() + "', expected " + r.fileName());
        }
        if (!r.accepted()) {
            problems.add("Upload not accepted: [" + r.toastType() + "] '" + r.toastMessage() + "'");
            return problems;
        }
        if (r.row() == null) {
            problems.add(r.fileName() + " is not listed after the upload");
            return problems;
        }
        if (r.row().status().isBlank()) {
            problems.add("No initial status shown for " + r.fileName());
        }
        if (!r.runRecords().equals(List.of(r.fileName()))) {
            problems.add("Records of this run listed: " + r.runRecords() + ", expected only " + r.fileName());
        }
        if (readColumns().values().stream().noneMatch(h -> h.toLowerCase().contains("assistant"))) {
            ExtentReportManager.logWarning("The listing has no Assistant column: the association of " + selectedAssistant
                    + " with " + r.fileName() + " cannot be verified from the page");
        }
        return problems;
    }

    // ==================== TC_07 - Status polling ====================

    public Duration pollInterval() {
        return Duration.ofSeconds(intSetting("rcs.capability.status.poll.seconds", 15));
    }

    public Duration maxProcessingWait() {
        return Duration.ofSeconds(intSetting("rcs.capability.status.max.wait.seconds", 180));
    }

    /** Whether a record still Processing at the timeout is reported as inconclusive (skip) instead of failed. */
    public boolean timeoutIsInconclusive() {
        return Boolean.parseBoolean(setting("rcs.capability.timeout.as.skip", "false"));
    }

    /** Polls this run's record (see {@link #pollStatus(String, Duration, Duration)}) with the configured settings. */
    public PollResult pollUploadedStatus() {
        return pollStatus(uploadedName, pollInterval(), maxProcessingWait());
    }

    /**
     * Reusable status polling: keeps the record searched, refreshes the list every {@code interval}, logs each
     * status with its time and keeps clicking the Refresh icon while the status is Processing; stops at any other
     * status (Completed, Failed or one not expected), or when {@code max} has passed.
     */
    public PollResult pollStatus(String fileName, Duration interval, Duration max) {
        ExtentReportManager.logStep("Poll the status of " + fileName + " every " + interval.toSeconds() + "s, up to "
                + max.toSeconds() + "s");
        showListing();
        search(fileName);
        List<StatusCheck> checks = new ArrayList<>();
        long start = System.currentTimeMillis();
        final Row[] last = { null };
        DateTimeFormatter clock = DateTimeFormatter.ofPattern("HH:mm:ss");
        boolean timedOut = false;
        try {
            new WebDriverWait(driver, max).pollingEvery(interval).ignoring(StaleElementReferenceException.class).until(d -> {
                if (!checks.isEmpty()) {
                    refreshList();
                }
                Row row = findRow(fileName);
                String status = row == null ? "(not listed)" : row.status();
                LocalDateTime now = LocalDateTime.now();
                checks.add(new StatusCheck(now, status));
                ExtentReportManager.logInfo("Status check " + checks.size() + " at " + now.format(clock) + ": " + status);
                last[0] = row;
                return row != null && !status.isBlank() && !isProcessing(status) ? status : null;
            });
        } catch (TimeoutException e) {
            timedOut = true;
        }
        Duration elapsed = Duration.ofMillis(System.currentTimeMillis() - start);
        Row row = last[0];
        String status = row == null ? "(not listed)" : row.status();
        String reason = "";
        if (isFailed(status)) {
            reason = row.statusDetail().isEmpty() ? "no reason shown in the listing" : row.statusDetail();
        }
        clearSearch();
        if (fileName.equals(uploadedName)) {
            lastStatus = status;
        }
        ExtentReportManager.logInfo("Polling ended after " + elapsed.toSeconds() + "s and " + checks.size()
                + " check(s): " + status + (timedOut ? " (timeout)" : "") + (reason.isEmpty() ? "" : " | reason: " + reason));
        return new PollResult(status, checks, timedOut, elapsed, reason);
    }

    public static boolean isCompleted(String status) {
        return status != null && status.toLowerCase(Locale.ROOT).startsWith("complete");
    }

    public static boolean isFailed(String status) {
        return status != null && status.toLowerCase(Locale.ROOT).startsWith("fail");
    }

    public static boolean isProcessing(String status) {
        return status != null && status.toLowerCase(Locale.ROOT).contains("process");
    }

    // ==================== TC_08 - Downloads ====================

    /** Download folder: &lt;rcs.download.dir&gt;/capability/&lt;run id&gt;. */
    public File downloadDir() {
        return new File(setting("rcs.download.dir", "target/downloads"), "capability/" + runId).getAbsoluteFile();
    }

    /**
     * For this run's record (only when Completed): every download action of its row - enabled ones are clicked,
     * and the file is read (name, size, CSV header, data rows). Options the requirement names but the page does
     * not show are logged.
     */
    public List<DownloadCheck> downloadResults() throws IOException {
        ExtentReportManager.logStep("Download the results of " + uploadedName);
        showListing();
        search(uploadedName);
        Row row = findRow(uploadedName);
        List<DownloadCheck> checks = new ArrayList<>();
        if (row == null || !isCompleted(row.status())) {
            clearSearch();
            throw new IllegalStateException("Record " + uploadedName + " is not Completed: "
                    + (row == null ? "not listed" : row.status()));
        }
        List<String> offered = row.links().stream().map(LinkAction::header).toList();
        ExtentReportManager.logInfo("Download options of " + uploadedName + ": "
                + row.links().stream().map(l -> l.header() + "=" + l.state()).toList());
        for (String required : REQUIRED_DOWNLOADS) {
            if (offered.stream().noneMatch(o -> sameOption(o, required))) {
                ExtentReportManager.logWarning("Download option '" + required + "' is not shown for the completed record");
            }
        }
        File dir = prepareDownloads();
        for (LinkAction link : row.links()) {
            if (!link.enabled()) {
                checks.add(new DownloadCheck(link.header(), link.state(), null, 0, List.of(), 0,
                        "not available ('" + link.text() + "')"));
                continue;
            }
            checks.add(download(row.fileName(), link, dir));
        }
        clearSearch();
        return checks;
    }

    private DownloadCheck download(String fileName, LinkAction link, File dir) throws IOException {
        Set<String> before = listFiles(dir);
        Set<String> windows = driver.getWindowHandles();
        String current = driver.getWindowHandle();
        WebElement element = linkElement(fileName, link.column());
        jsScrollIntoView(element);
        element.click();
        List<String> files = newFiles(dir, before, Duration.ofSeconds(45));
        Set<String> opened = new HashSet<>(driver.getWindowHandles());
        opened.removeAll(windows);
        for (String handle : opened) {
            driver.switchTo().window(handle).close();
        }
        driver.switchTo().window(current);
        if (files.isEmpty()) {
            String outcome = opened.isEmpty() ? "no file received within 45s" : "opened in a new tab, no file received";
            ExtentReportManager.logWarning(link.header() + ": " + outcome);
            return new DownloadCheck(link.header(), link.state(), null, 0, List.of(), 0, outcome);
        }
        File file = new File(dir, files.get(0));
        waitForStableSize(file);
        List<String> header = List.of();
        int dataRows = 0;
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            header = lines.isEmpty() ? List.of() : Arrays.stream(lines.get(0).replace("﻿", "").split(","))
                    .map(s -> s.replace("\"", "").trim()).toList();
            dataRows = (int) lines.stream().skip(1).filter(l -> !l.isBlank()).count();
        }
        // Contents hold phone numbers: only the header and the row count are logged
        ExtentReportManager.logInfo(link.header() + ": " + file.getName() + " (" + file.length() + " bytes), header "
                + header + ", " + dataRows + " data row(s)");
        return new DownloadCheck(link.header(), link.state(), file.getName(), file.length(), header, dataRows, "downloaded");
    }

    public static List<String> downloadProblems(List<DownloadCheck> checks) {
        List<String> problems = new ArrayList<>();
        if (checks.isEmpty()) {
            problems.add("No download option shown for the completed record");
        }
        for (DownloadCheck c : checks) {
            if (!"enabled".equals(c.state())) {
                problems.add("'" + c.option() + "' is " + c.state() + " for the completed record");
                continue;
            }
            if (!c.downloaded()) {
                problems.add("'" + c.option() + "': " + c.outcome());
                continue;
            }
            String lower = c.file().toLowerCase(Locale.ROOT);
            if (c.size() <= 0) {
                problems.add("'" + c.option() + "': " + c.file() + " is empty");
            }
            if (!(lower.endsWith(".csv") || lower.endsWith(".xlsx") || lower.endsWith(".xls"))) {
                problems.add("'" + c.option() + "': unexpected file type " + c.file());
            }
            if (lower.endsWith(".csv") && (c.header().isEmpty() || c.header().stream().allMatch(String::isBlank))) {
                problems.add("'" + c.option() + "': " + c.file() + " has no header row");
            }
        }
        return problems;
    }

    private static boolean sameOption(String shown, String required) {
        String s = shown.toLowerCase(Locale.ROOT).replace("not enabled", "disabled");
        return s.equals(required.toLowerCase(Locale.ROOT));
    }

    // ==================== TC_09 - Search ====================

    public SearchChecks runSearchChecks() {
        ExtentReportManager.logStep("Search by file name: full, partial, unknown, clear");
        showListing();
        List<String> initial = getListedNames();
        SearchOutcome full = searchFor(uploadedName);
        Row record = findRow(uploadedName);
        SearchOutcome partial = searchFor(prefix.substring(0, prefix.length() - 1));
        SearchOutcome unknown = searchFor("nomatch_" + runId + "_zz");
        clearSearch();
        List<String> restored = getListedNames();
        ExtentReportManager.logInfo("After clearing: " + restored.size() + " row(s) (before: " + initial.size() + ")");
        if (record != null) {
            ExtentReportManager.logInfo("Record " + record.fileName() + ": status " + record.status()
                    + " (assistant: not shown in the listing; selected at upload: " + selectedAssistant + ")");
        }
        return new SearchChecks(initial.size(), initial, full, partial, unknown, getSearchText(), restored.size(),
                restored, record);
    }

    private SearchOutcome searchFor(String term) {
        search(term);
        List<String> names = getListedNames();
        boolean none = isNoResultsDisplayed();
        String message = none ? NO_RESULTS : "";
        ExtentReportManager.logInfo("'" + term + "': " + names + (none ? " | " + message : ""));
        return new SearchOutcome(term, names, none, message);
    }

    // ==================== TC_10 - Last 7 Days ====================

    public DateFilterResult filterLast7Days() {
        ExtentReportManager.logStep("Apply date range: Last 7 Days");
        showListing();
        selectDateRange("Last 7 Days");
        ZoneId zone = browserZone();
        LocalDate today = LocalDate.now(zone);
        LocalDate[] range = selectedRange();
        List<Row> rows = getRows();
        List<String> outside = new ArrayList<>();
        List<String> undated = new ArrayList<>();
        for (Row r : rows) {
            LocalDateTime t = r.uploadedTime();
            if (t == null) {
                undated.add(r.fileName() + " ('" + r.uploadedAt() + "')");
            } else if (range != null && (t.toLocalDate().isBefore(range[0]) || t.toLocalDate().isAfter(range[1]))) {
                outside.add(r.fileName() + " (" + r.uploadedAt() + ")");
            }
        }
        Row uploadedRow = uploadedName == null ? null : rows.stream()
                .filter(r -> r.fileName().equals(uploadedName)).findFirst().orElse(null);
        Long minutes = null;
        if (uploadedRow != null && uploadedRow.uploadedTime() != null && uploadedAt != null) {
            minutes = Math.abs(ChronoUnit.MINUTES.between(uploadedAt.truncatedTo(ChronoUnit.MINUTES),
                    uploadedRow.uploadedTime()));
        }
        ExtentReportManager.logInfo("Range shown: " + getDateRangeText() + " | browser zone " + zone + ", today " + today
                + " | " + rows.size() + " row(s), outside the range: " + outside.size()
                + (uploadedRow == null ? "" : " | " + uploadedName + " at " + uploadedRow.uploadedAt()
                        + " (uploaded " + uploadedAt.format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) + ")"));
        return new DateFilterResult(getDateRangeText(), range == null ? null : range[0], range == null ? null : range[1],
                zone.getId(), today, rows, outside, undated, isNoResultsDisplayed(), uploadedRow, minutes);
    }

    public static int timeToleranceMinutes() {
        return intSetting("rcs.capability.time.tolerance.minutes", 5);
    }

    // ==================== Dialog helpers ====================

    // Open dialogs (ngb-modal-window), the last one is on top
    private static final String OPEN_DIALOGS_JS =
            "return [...document.querySelectorAll('ngb-modal-window')].filter(w => w.getClientRects().length);";

    /** Title of the dialog on top ("Upload File", "Confirmation", "Preview", ...), "" when none is open. */
    public String topDialogTitle() {
        return str(js().executeScript(OPEN_DIALOGS_JS.replace("return ", "var ws = ")
                + "if (!ws.length) return ''; var h = ws[ws.length - 1].querySelector('h4, h5');"
                + "return h ? h.innerText.replace(/\\s+/g, ' ').trim() : '?';"));
    }

    private int openDialogCount() {
        Object raw = js().executeScript(OPEN_DIALOGS_JS);
        return raw instanceof List<?> list ? list.size() : 0;
    }

    /**
     * Closes the open dialogs one by one from the top (its Cancel / close / X button, else Escape). A dialog that
     * opens late (e.g. a Preview still loading) is waited for during {@code settle} and closed too.
     */
    public void closeOpenDialogs(Duration settle) {
        for (int i = 0; i < 8; i++) {
            int open = openDialogCount();
            if (open == 0) {
                try {
                    new WebDriverWait(driver, settle).pollingEvery(Duration.ofMillis(300)).until(d -> openDialogCount() > 0);
                    continue;
                } catch (TimeoutException e) {
                    return;
                }
            }
            WebElement button = (WebElement) js().executeScript(OPEN_DIALOGS_JS.replace("return ", "var ws = ")
                    + "var w = ws[ws.length - 1];"
                    + "var bs = [...w.querySelectorAll('button')].filter(b => b.getClientRects().length && !b.disabled);"
                    + "var t = b => b.innerText.replace(/\\s+/g, ' ').trim().toLowerCase();"
                    + "return bs.find(b => t(b) === 'cancel') || bs.find(b => t(b) === 'close')"
                    + " || bs.find(b => b.classList.contains('btn-close') || b.getAttribute('aria-label') === 'Close')"
                    + " || bs.find(b => w.querySelector('.modal-header') && w.querySelector('.modal-header').contains(b)) || null;");
            try {
                if (button == null) {
                    new Actions(driver).sendKeys(Keys.ESCAPE).perform();
                } else {
                    try {
                        button.click();
                    } catch (ElementClickInterceptedException e) {
                        js().executeScript("arguments[0].click();", button);
                    }
                }
                new WebDriverWait(driver, Duration.ofSeconds(5)).pollingEvery(Duration.ofMillis(200))
                        .until(d -> openDialogCount() < open);
            } catch (WebDriverException e) {
                // try again
            }
        }
    }

    /** Closes the open dialogs (no wait for dialogs that open late). */
    public void closeOpenDialogs() {
        closeOpenDialogs(Duration.ZERO);
    }

    /** Which step is on top after a file is selected: confirm / preview / toast / error, or "" on timeout. */
    private String waitForStep(Duration within, String... ignore) {
        List<String> skip = List.of(ignore);
        try {
            return new WebDriverWait(driver, within).pollingEvery(Duration.ofMillis(300)).until(d -> {
                String top = topDialogTitle();
                if (top.equals("Confirmation") && !skip.contains("confirm")) {
                    return "confirm";
                }
                if (top.equals("Preview")) {
                    return "preview";
                }
                return newToast() != null ? "toast" : isDisplayed(CapabilityCheckLocators.DIALOG_ERRORS) ? "error" : null;
            });
        } catch (TimeoutException e) {
            return "";
        }
    }

    /** A new toast or an inline dialog error, "" when none. */
    private String readMessage() {
        String[] toast = newToast();
        if (toast != null) {
            return toast[1];
        }
        return findNow(CapabilityCheckLocators.DIALOG_ERRORS).stream().filter(this::shown)
                .map(e -> e.getText().trim()).filter(t -> !t.isEmpty()).findFirst().orElse("");
    }

    /** Enabled options of an ng-select (opened, read until stable, closed again). */
    @SuppressWarnings("unchecked")
    private List<String> readDropdownOptions(By ngSelect) {
        WebElement select = wait.until(ExpectedConditions.visibilityOfElementLocated(ngSelect));
        jsScrollIntoView(select);
        openDropdown(select);
        final List<String>[] last = new List[] { null };
        final long[] emptySince = { 0 };
        List<String> options;
        try {
            options = new WebDriverWait(driver, Duration.ofSeconds(15)).pollingEvery(Duration.ofMillis(500)).until(d -> {
                Object raw = js().executeScript(
                        "var o = [...document.querySelectorAll('ng-dropdown-panel .ng-option')].filter(e => e.offsetParent);"
                                + "if (!o.length) return null;"
                                + "return o.filter(e => !e.classList.contains('ng-option-disabled'))"
                                + ".map(e => e.innerText.replace(/\\s+/g, ' ').trim())"
                                + ".filter(t => t && t.toLowerCase() !== 'no items found');");
                List<String> now = raw == null ? null : new ArrayList<>((List<String>) raw);
                boolean same = now != null && now.equals(last[0]);
                last[0] = now;
                if (now == null || !now.isEmpty()) {
                    emptySince[0] = 0;
                    return same ? now : null;
                }
                emptySince[0] = emptySince[0] == 0 ? System.currentTimeMillis() : emptySince[0];
                return System.currentTimeMillis() - emptySince[0] >= 4000 ? now : null;
            });
        } catch (TimeoutException e) {
            options = last[0] == null ? List.of() : last[0];
        }
        closeDropdown(ngSelect);
        return options;
    }

    private void openDropdown(WebElement select) {
        if (isDisplayed(CapabilityCheckLocators.OPEN_DROPDOWN_OPTIONS)) {
            return;
        }
        WebElement container = findNow(select, By.cssSelector(".ng-select-container")).stream().findFirst().orElse(select);
        try {
            new Actions(driver).moveToElement(container).click().perform();
            new WebDriverWait(driver, Duration.ofSeconds(3)).until(d -> isDisplayed(By.cssSelector("ng-dropdown-panel")));
        } catch (WebDriverException e) {
            js().executeScript("arguments[0].dispatchEvent(new MouseEvent('mousedown', {bubbles: true}));", container);
        }
    }

    private void selectOption(By ngSelect, String text) {
        WebElement select = wait.until(ExpectedConditions.visibilityOfElementLocated(ngSelect));
        jsScrollIntoView(select);
        openDropdown(select);
        WebElement option = wait.until(d -> d.findElements(CapabilityCheckLocators.OPEN_DROPDOWN_OPTIONS).stream()
                .filter(this::shown).filter(o -> o.getText().replaceAll("\\s+", " ").trim().equalsIgnoreCase(text))
                .findFirst().orElse(null));
        option.click();
        closeDropdown(ngSelect);
    }

    private void closeDropdown(By ngSelect) {
        if (!isDisplayed(By.cssSelector("ng-dropdown-panel"))) {
            return;
        }
        try {
            List<WebElement> inputs = findNow(driver.findElement(ngSelect), By.cssSelector("input"));
            if (!inputs.isEmpty()) {
                inputs.get(0).sendKeys(Keys.ESCAPE);
            }
            new WebDriverWait(driver, Duration.ofSeconds(3)).until(d -> !isDisplayed(By.cssSelector("ng-dropdown-panel")));
        } catch (WebDriverException e) {
            // closes on the next click elsewhere
        }
    }

    private String selectedValue(By ngSelect) {
        List<WebElement> select = findNow(ngSelect);
        if (select.isEmpty()) {
            return "";
        }
        return str(js().executeScript(
                "var l = arguments[0].querySelector('.ng-value-label'); if (l && l.innerText.trim()) return l.innerText;"
                        + "var v = arguments[0].querySelector('.ng-value'); if (!v) return '';"
                        + "var c = v.cloneNode(true); c.querySelectorAll('.ng-value-icon').forEach(i => i.remove());"
                        + "return c.textContent;", select.get(0))).replaceAll("\\s+", " ").trim();
    }

    /** Clicks a dialog button; when another dialog layer is still fading over it, clicks it through script. */
    private void clickSafely(By locator) {
        WebElement button = wait.until(ExpectedConditions.elementToBeClickable(locator));
        try {
            button.click();
        } catch (ElementClickInterceptedException e) {
            js().executeScript("arguments[0].click();", button);
        }
    }

    // ==================== Download helpers ====================

    /** Points this browser's downloads at {@link #downloadDir()} (Chrome DevTools). */
    private File prepareDownloads() throws IOException {
        File dir = downloadDir();
        Files.createDirectories(dir.toPath());
        if (!(driver instanceof HasCdp cdp)) {
            throw new IllegalStateException("The browser does not allow setting the download folder: "
                    + driver.getClass().getSimpleName());
        }
        cdp.executeCdpCommand("Browser.setDownloadBehavior",
                Map.of("behavior", "allow", "downloadPath", dir.getAbsolutePath(), "eventsEnabled", true));
        return dir;
    }

    private static Set<String> listFiles(File dir) {
        return new HashSet<>(Arrays.asList(Objects.requireNonNullElse(dir.list(), new String[0])));
    }

    /** Complete files that appear in {@code dir} within {@code within} (empty list when none). */
    private List<String> newFiles(File dir, Set<String> before, Duration within) {
        try {
            return new WebDriverWait(driver, within).pollingEvery(Duration.ofMillis(500)).until(d -> {
                List<String> added = listFiles(dir).stream().filter(n -> !before.contains(n))
                        .filter(n -> !n.endsWith(".crdownload") && !n.endsWith(".tmp"))
                        .filter(n -> new File(dir, n).length() > 0).toList();
                return added.isEmpty() ? null : added;
            });
        } catch (TimeoutException e) {
            return List.of();
        }
    }

    private void waitForStableSize(File file) {
        final long[] size = { -1 };
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(500)).until(d -> {
                long now = file.length();
                boolean stable = now == size[0];
                size[0] = now;
                return stable;
            });
        } catch (TimeoutException e) {
            // read what is there
        }
    }

    /** The clickable element of a row's link cell (the record's row, by file name). */
    private WebElement linkElement(String fileName, String column) {
        for (WebElement row : findNow(CapabilityCheckLocators.ROWS)) {
            List<WebElement> name = findNow(row, By.cssSelector(".mat-column-" + COL_NAME));
            if (!name.isEmpty() && name.get(0).getText().trim().equals(fileName)) {
                WebElement cell = row.findElement(By.cssSelector(".mat-column-" + column));
                return findNow(cell, By.cssSelector("a, button, [role=button], mat-icon, i, img, svg")).stream()
                        .filter(this::shown).findFirst().orElse(cell);
            }
        }
        throw new IllegalStateException(fileName + " is not listed");
    }

    // ==================== Toasts ====================

    private void markToastsSeen() {
        js().executeScript("document.querySelectorAll('.alert-wrapper .alert').forEach(a => a.setAttribute('data-seen', '1'));");
    }

    /** [type, text] of a toast shown after markToastsSeen, or null. type: success / warning / error / info. */
    @SuppressWarnings("unchecked")
    private String[] newToast() {
        Object raw = js().executeScript(
                "var a = [...document.querySelectorAll('.alert-wrapper .alert')].find(e => !e.hasAttribute('data-seen') && e.innerText.trim());"
                        + "if (!a) return null; var m = (a.className.match(/alert-(success|warning|error|danger|info)/) || [])[1] || '';"
                        + "return [m === 'danger' ? 'error' : m, a.innerText.replace(/\\s+/g, ' ').trim()];");
        if (raw instanceof List) {
            List<Object> t = (List<Object>) raw;
            return new String[] { str(t.get(0)), str(t.get(1)) };
        }
        return null;
    }

    private String[] waitForNewToast(Duration within) {
        try {
            return new WebDriverWait(driver, within).pollingEvery(Duration.ofMillis(200)).until(d -> newToast());
        } catch (TimeoutException e) {
            return null;
        }
    }

    // ==================== Utilities ====================

    private boolean isDisplayed(By locator) {
        return findNow(locator).stream().anyMatch(this::shown);
    }

    // Elements present now: without the driver's implicit wait, which would delay every lookup of an absent element
    private List<WebElement> findNow(By locator) {
        return findNow(driver, locator);
    }

    private List<WebElement> findNow(org.openqa.selenium.SearchContext context, By locator) {
        Duration implicit = driver.manage().timeouts().getImplicitWaitTimeout();
        driver.manage().timeouts().implicitlyWait(Duration.ZERO);
        try {
            return context.findElements(locator);
        } catch (StaleElementReferenceException e) {
            return List.of();
        } finally {
            driver.manage().timeouts().implicitlyWait(implicit);
        }
    }

    // A dialog fading out is removed from the DOM between the find and the check: that counts as not displayed
    private boolean shown(WebElement element) {
        try {
            return element.isDisplayed();
        } catch (StaleElementReferenceException e) {
            return false;
        }
    }

    private String textOf(By locator) {
        List<WebElement> e = findNow(locator);
        return e.isEmpty() ? "" : str(js().executeScript("return arguments[0].textContent;", e.get(0))).trim();
    }

    private void jsScrollIntoView(WebElement element) {
        js().executeScript("arguments[0].scrollIntoView({block:'center', inline:'nearest'});", element);
    }

    private JavascriptExecutor js() {
        return (JavascriptExecutor) driver;
    }

    private static List<String> lower(List<String> values) {
        return values.stream().map(v -> v.toLowerCase(Locale.ROOT)).toList();
    }

    private static String str(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String setting(String key, String fallback) {
        String value = ConfigReader.get(key);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static int intSetting(String key, int fallback) {
        try {
            String value = ConfigReader.get(key);
            return value == null || value.isBlank() ? fallback : Math.max(1, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
