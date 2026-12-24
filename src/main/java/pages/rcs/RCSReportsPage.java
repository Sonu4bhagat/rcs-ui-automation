package pages.rcs;

import locators.rcs.RCSReportsLocators;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Page object for the RCS portal Reports page, and the Reports flow of RCSReportsFlowTest: navigation, the three tabs,
 * Create New Report (four-letter name, Last 30 Days, Campaign / Engagement, Promotional then Transactional, operator,
 * Select All campaigns and report parameters, Save), search, the created report's row (polled until its status
 * settles) and its download.
 *
 * Nothing is hardcoded: options, campaigns and parameters are read from the page; the report is saved at most once per
 * run (also when TestNG retries the step).
 */
public class RCSReportsPage {

    public static final String HEADING = "Reports";
    public static final String CREATE_HEADING = "Create New Report";
    public static final String LOGS = "Reports Logs";
    public static final String TEMPLATES = "Report Templates";
    public static final String SUMMARY = "Summary Reports";
    public static final List<String> TABS = List.of(LOGS, TEMPLATES, SUMMARY);
    public static final String LAST_30_DAYS = "Last 30 Days";
    public static final String ALL = "All";
    public static final String SELECT_ALL = "Select All";
    public static final List<String> REPORT_TYPES = List.of("Campaign", "Engagement");
    public static final String DEFAULT_CATEGORIES = "Promotional,Transactional";
    public static final String DEFAULT_STATUSES = "Completed,Processing,Pending,In Progress,Failed";
    public static final String DEFAULT_EXTENSIONS = "zip,csv,xlsx,xls";

    /** "24/12/2026, 12:32:20 pm" */
    public static final DateTimeFormatter CREATED_FORMAT = new DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("dd/MM/yyyy, hh:mm:ss a").toFormatter(Locale.ENGLISH);
    /** "25/11/2026" (listing) */
    public static final DateTimeFormatter LIST_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH);
    /** "November 25, 2026" (date range input) */
    public static final DateTimeFormatter INPUT_DATE = new DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH);

    private static final Pattern MORE = Pattern.compile("\\+\\s*(\\d+)");

    // ==================== Results ====================

    /** One tab as opened: selected, its content shown, the listing settled (rows / empty state), errors shown. */
    public record TabCheck(String tab, boolean selected, boolean contentShown, List<String> headers, int rows,
            boolean emptyState, List<String> errors) {
    }

    /** One entry of a selection menu (campaigns or report parameters). */
    public record MenuEntry(String label, boolean checked) {
    }

    /** What the Select All of a selection menu did: entries before / after, Select All checked, chips shown after. */
    public record SelectAllResult(String section, List<MenuEntry> before, List<MenuEntry> after, boolean selectAllChecked,
            int chipsShown) {
        public int available() {
            return after.size();
        }

        public long checked() {
            return after.stream().filter(MenuEntry::checked).count();
        }
    }

    /** The Create New Report form filled and saved. */
    public record CreateResult(String name, String dateRangeText, List<String> typeOptions, String reportType,
            List<String> categoryOptions, Map<String, Integer> campaignsByCategory, String category, List<String> operatorOptions,
            String operator, SelectAllResult campaigns, SelectAllResult parameters, boolean saveEnabled, String toastType,
            String toastMessage, boolean backOnLogs, LocalDateTime savedAt, String blocked) {
        public boolean accepted() {
            return "success".equals(toastType);
        }
    }

    /** One row of Reports Logs. */
    public record ReportRow(Map<String, String> cells, boolean downloadShown, boolean downloadEnabled) {
        public String name() {
            return cells.getOrDefault("report_name", "");
        }

        public String createdOn() {
            return cells.getOrDefault("created_at", "");
        }

        public String dateRange() {
            return cells.getOrDefault("dateRange", "");
        }

        public String reportType() {
            return cells.getOrDefault("report_type", "");
        }

        public String category() {
            return cells.getOrDefault("report_category", "");
        }

        public String properties() {
            return cells.getOrDefault("properties", "");
        }

        public String campaignIds() {
            return cells.getOrDefault("campaign_ids", "");
        }

        public String status() {
            return cells.getOrDefault("status", "");
        }
    }

    public record SearchResult(int initialCount, String term, List<String> names, boolean emptyState,
            String searchTextAfterClear, int restoredCount) {
    }

    public record StatusPoll(ReportRow row, List<String> statuses, boolean timedOut, Duration elapsed) {
    }

    public record DownloadResult(String file, long size, String extension, int zipEntries, boolean partialLeft, String note) {
        public boolean downloaded() {
            return file != null && size > 0;
        }
    }

    // ==================== State ====================

    private final WebDriver driver;
    private final WebDriverWait wait;
    private final String runId;
    private String reportsUrl;
    private CreateResult created;
    private boolean saveSubmitted;
    private ReportRow createdRow;

    public RCSReportsPage(WebDriver driver) {
        this.driver = driver;
        int seconds = base.DriverFactory.isHeadlessModeEnabled() ? 45 : 30;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(seconds));
        this.wait.ignoring(StaleElementReferenceException.class);
        this.runId = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"))
                + ThreadLocalRandom.current().nextInt(10, 100);
    }

    public CreateResult getCreated() {
        return created;
    }

    public ReportRow getCreatedRow() {
        return createdRow;
    }

    public boolean isReachable() {
        return reportsUrl != null;
    }

    // ==================== Navigation ====================

    public boolean isMenuVisible() {
        try {
            return wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.REPORTS_MENU)).isDisplayed();
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean isMenuClickable() {
        try {
            wait.until(ExpectedConditions.elementToBeClickable(RCSReportsLocators.REPORTS_MENU));
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Opens Reports from the side menu, waits for Reports Logs to settle and returns the URL. */
    public String navigateToReports() {
        ExtentReportManager.logStep("Navigate to Reports from the side menu");
        WebElement menu = wait.until(ExpectedConditions.elementToBeClickable(RCSReportsLocators.REPORTS_MENU));
        jsScrollIntoView(menu);
        try {
            menu.click();
        } catch (ElementClickInterceptedException e) {
            js().executeScript("arguments[0].click();", menu);
        }
        wait.until(ExpectedConditions.urlContains("/reports"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.HEADING));
        waitForListSettled();
        reportsUrl = driver.getCurrentUrl().split("\\?")[0];
        ExtentReportManager.logPass("Reports opened: " + reportsUrl);
        return reportsUrl;
    }

    public String getHeadingText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.HEADING)).getText().trim();
    }

    public boolean isMenuActive() {
        return isDisplayed(RCSReportsLocators.REPORTS_MENU_ACTIVE);
    }

    /** Labels of the tabs shown, in page order. */
    public List<String> getTabLabels() {
        return findNow(RCSReportsLocators.TABS).stream().filter(this::shown).map(this::textOf).toList();
    }

    public String selectedTab() {
        return findNow(RCSReportsLocators.TABS).stream().filter(t -> "true".equals(t.getAttribute("aria-selected")))
                .map(this::textOf).findFirst().orElse("");
    }

    public List<String> getErrorMessages() {
        return findNow(RCSReportsLocators.ERROR_TOASTS).stream().filter(this::shown).map(this::textOf)
                .filter(t -> !t.isEmpty()).toList();
    }

    /** Reports Logs shown (back on the listing from any other Reports view). */
    public void showLogs() {
        closeMenus();
        if (!driver.getCurrentUrl().split("\\?")[0].endsWith("/reports") && reportsUrl != null) {
            driver.navigate().to(reportsUrl);
            wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.HEADING));
        }
        if (!LOGS.equals(selectedTab())) {
            openTab(LOGS);
        }
        waitForListSettled();
    }

    // ==================== Tabs ====================

    /** Opens a tab and returns what it shows once its content has settled. */
    public TabCheck openTab(String label) {
        ExtentReportManager.logStep("Open the " + label + " tab");
        WebElement tab = wait.until(ExpectedConditions.elementToBeClickable(RCSReportsLocators.tab(label)));
        tab.click();
        boolean selected = waitUntil(Duration.ofSeconds(10), () -> label.equals(selectedTab()));
        By component = LOGS.equals(label) ? RCSReportsLocators.LOGS_COMPONENT
                : TEMPLATES.equals(label) ? RCSReportsLocators.TEMPLATES_COMPONENT : RCSReportsLocators.SUMMARY_COMPONENT;
        boolean content = waitUntil(Duration.ofSeconds(15), () -> isDisplayed(component));
        waitForListSettled();
        List<String> headers = findNow(RCSReportsLocators.ACTIVE_HEADER_CELLS).stream().filter(this::shown).map(this::textOf)
                .filter(t -> !t.isEmpty()).toList();
        TabCheck check = new TabCheck(label, selected, content, headers, activeRows().size(),
                isDisplayed(RCSReportsLocators.ACTIVE_NO_RESULTS), getErrorMessages());
        ExtentReportManager.logInfo(label + ": headers " + headers + ", rows " + check.rows()
                + (check.emptyState() ? " (empty-state message)" : ""));
        return check;
    }

    /** Opens the three tabs in turn, then Reports Logs again. */
    public List<TabCheck> checkAllTabs() {
        List<TabCheck> checks = new ArrayList<>();
        for (String tab : TABS) {
            checks.add(openTab(tab));
        }
        openTab(LOGS);
        return checks;
    }

    public static List<String> tabProblems(List<TabCheck> checks) {
        List<String> problems = new ArrayList<>();
        for (TabCheck c : checks) {
            if (!c.selected()) {
                problems.add(c.tab() + ": not selected after clicking it");
            }
            if (!c.contentShown()) {
                problems.add(c.tab() + ": content not shown");
            }
            if (c.headers().isEmpty()) {
                problems.add(c.tab() + ": no table headers shown");
            }
            if (c.rows() == 0 && !c.emptyState() && !SUMMARY.equals(c.tab())) {
                problems.add(c.tab() + ": neither rows nor the empty-state message shown");
            }
            if (!c.errors().isEmpty()) {
                problems.add(c.tab() + ": error message " + c.errors());
            }
        }
        return problems;
    }

    // ==================== Create New Report: navigation ====================

    public boolean isCreateButtonClickable() {
        try {
            wait.until(ExpectedConditions.elementToBeClickable(RCSReportsLocators.CREATE_NEW_REPORT));
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Opens Create New Report from Reports Logs and returns the URL once the form is shown. */
    public String openCreateNewReport() {
        ExtentReportManager.logStep("Open Create New Report");
        showLogs();
        wait.until(ExpectedConditions.elementToBeClickable(RCSReportsLocators.CREATE_NEW_REPORT)).click();
        wait.until(ExpectedConditions.urlContains("/create-new-report"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.REPORT_NAME));
        return driver.getCurrentUrl();
    }

    public boolean isOnCreatePage() {
        return driver.getCurrentUrl().contains("/create-new-report") && isDisplayed(RCSReportsLocators.CREATE_PAGE);
    }

    public String getCreateHeading() {
        return textNow(RCSReportsLocators.CREATE_HEADING);
    }

    /** Form controls of Create New Report that are not shown (empty when all are). */
    public List<String> missingCreateControls() {
        Map<String, By> controls = new LinkedHashMap<>();
        controls.put("Report Name", RCSReportsLocators.REPORT_NAME);
        controls.put("Select Date Range", RCSReportsLocators.CREATE_DATE_INPUT);
        controls.put("Report Type", RCSReportsLocators.REPORT_TYPE);
        controls.put("Category", RCSReportsLocators.CATEGORY);
        controls.put("Operator Type", RCSReportsLocators.OPERATOR);
        controls.put("Save", RCSReportsLocators.SAVE);
        controls.put("Cancel", RCSReportsLocators.CANCEL);
        List<String> missing = new ArrayList<>();
        controls.forEach((name, locator) -> {
            if (!isDisplayed(locator)) {
                missing.add(name);
            }
        });
        return missing;
    }

    // ==================== Create New Report: fill and save ====================

    /** Four letters A-Z / a-z (first upper case), e.g. "Qzpr" - new for every call. */
    public static String newReportName() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        StringBuilder sb = new StringBuilder();
        sb.append((char) ('A' + r.nextInt(26)));
        for (int i = 0; i < 3; i++) {
            sb.append((char) ('a' + r.nextInt(26)));
        }
        return sb.toString();
    }

    /** Campaign or Engagement: rcs.reports.type when set, otherwise random (logged). */
    public static String chooseReportType() {
        String configured = setting("rcs.reports.type", "");
        if (!configured.isEmpty()) {
            return configured;
        }
        return REPORT_TYPES.get(ThreadLocalRandom.current().nextInt(REPORT_TYPES.size()));
    }

    public static List<String> categoryPreference() {
        return Arrays.stream(setting("rcs.reports.categories", DEFAULT_CATEGORIES).split(",")).map(String::trim)
                .filter(s -> !s.isEmpty()).toList();
    }

    /**
     * Fills Create New Report (name, Last 30 Days, report type, category with campaigns, operator, Select All campaigns
     * and report parameters) and saves it once per run. When no preferred category offers a campaign, nothing is saved
     * and the result carries the reason in {@code blocked}.
     */
    public CreateResult createReport() {
        if (saveSubmitted && created != null) {
            ExtentReportManager.logInfo("Report " + created.name() + " already saved by this run - not saved again");
            return created;
        }
        if (!isOnCreatePage()) {
            openCreateNewReport();
        }
        String name = newReportName();
        ExtentReportManager.logStep("Create report " + name);
        WebElement input = wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.REPORT_NAME));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(name);

        selectDateRange(RCSReportsLocators.CREATE_DATE_INPUT, LAST_30_DAYS);
        String dateText = attr(RCSReportsLocators.CREATE_DATE_INPUT, "value");

        String type = chooseReportType();
        List<String> typeOptions = readOptions(RCSReportsLocators.REPORT_TYPE);
        selectOption(RCSReportsLocators.REPORT_TYPE, type);
        ExtentReportManager.logInfo("Report Type: " + type + " (offered " + typeOptions + ")");

        List<String> categoryOptions = readOptions(RCSReportsLocators.CATEGORY);
        List<String> operatorOptions = List.of();
        String operator = "";
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        String category = null;
        List<MenuEntry> campaignsBefore = List.of();
        for (String preferred : categoryPreference()) {
            String option = categoryOptions.stream().filter(o -> o.equalsIgnoreCase(preferred)).findFirst().orElse(null);
            if (option == null) {
                continue;
            }
            selectOption(RCSReportsLocators.CATEGORY, option);
            if (operatorOptions.isEmpty()) {
                operatorOptions = readOptions(RCSReportsLocators.OPERATOR);
                operator = operatorOptions.stream().filter(o -> o.equalsIgnoreCase(ALL)).findFirst()
                        .orElse(selectedValue(RCSReportsLocators.OPERATOR));
                if (operator.isEmpty() && !operatorOptions.isEmpty()) {
                    operator = operatorOptions.get(0);
                }
                if (!operator.isEmpty() && !operator.equalsIgnoreCase(selectedValue(RCSReportsLocators.OPERATOR))) {
                    selectOption(RCSReportsLocators.OPERATOR, operator);
                }
                if (!ALL.equalsIgnoreCase(operator)) {
                    ExtentReportManager.logWarning("Operator Type offers no 'All' option (" + operatorOptions + ") - using "
                            + operator);
                }
            }
            campaignsBefore = readMenu(RCSReportsLocators.CAMPAIGN_ADD, RCSReportsLocators.CAMPAIGN_LIST_LABEL);
            byCategory.put(option, campaignsBefore.size());
            ExtentReportManager.logInfo("Category " + option + ": " + campaignsBefore.size() + " campaign(s)");
            if (!campaignsBefore.isEmpty()) {
                category = option;
                break;
            }
            closeMenus();
        }
        if (category == null) {
            closeMenus();
            created = new CreateResult(name, dateText, typeOptions, type, categoryOptions, byCategory, null, operatorOptions,
                    operator, null, null, false, null, null, false, null,
                    "no campaign under " + byCategory.keySet() + " for " + type + " / " + LAST_30_DAYS);
            return created;
        }
        SelectAllResult campaigns = selectAllInOpenMenu("Campaign List", campaignsBefore, RCSReportsLocators.CAMPAIGN_LIST_LABEL);

        // Report Parameters follow the campaign selection for report types that have them (not Engagement)
        SelectAllResult parameters = null;
        if (waitUntil(Duration.ofSeconds(5), () -> isDisplayed(RCSReportsLocators.PARAMETERS_LABEL))) {
            List<MenuEntry> paramsBefore = readMenu(RCSReportsLocators.PARAMETERS_ADD, RCSReportsLocators.PARAMETERS_LABEL);
            parameters = selectAllInOpenMenu("Report Parameters", paramsBefore, RCSReportsLocators.PARAMETERS_LABEL);
        } else {
            ExtentReportManager.logInfo("Report Parameters are not offered for report type " + type);
        }

        WebElement save = findNow(RCSReportsLocators.SAVE).stream().findFirst().orElse(null);
        boolean saveEnabled = save != null && save.isEnabled();
        if (!saveEnabled) {
            created = new CreateResult(name, dateText, typeOptions, type, categoryOptions, byCategory, category,
                    operatorOptions, operator, campaigns, parameters, false, null, null, false, null, null);
            return created;
        }
        markToastsSeen();
        LocalDateTime savedAt = browserNow();
        jsScrollIntoView(save);
        save.click();
        saveSubmitted = true;
        String[] toast = waitForNewToast(Duration.ofSeconds(20));
        boolean backOnLogs = waitUntil(Duration.ofSeconds(15), () -> driver.getCurrentUrl().split("\\?")[0].endsWith("/reports"));
        created = new CreateResult(name, dateText, typeOptions, type, categoryOptions, byCategory, category, operatorOptions,
                operator, campaigns, parameters, true, toast == null ? null : toast[0], toast == null ? null : toast[1],
                backOnLogs, savedAt, null);
        String summary = "Report " + name + ": type " + type + ", category " + category + " (campaigns per category "
                + byCategory + "), operator " + operator + ", campaigns " + campaigns.checked() + "/" + campaigns.available()
                + ", parameters " + (parameters == null ? "not offered" : parameters.checked() + "/" + parameters.available())
                + " - save: [" + created.toastType() + "] " + created.toastMessage();
        ExtentReportManager.logInfo(summary);
        System.out.println(summary);
        return created;
    }

    public static List<String> createProblems(CreateResult r) {
        List<String> problems = new ArrayList<>();
        if (!r.name().matches("[A-Za-z]{4}")) {
            problems.add("Report name '" + r.name() + "' is not four letters");
        }
        LocalDate[] range = parseInputRange(r.dateRangeText());
        if (range == null) {
            problems.add("Date range not shown after selecting " + LAST_30_DAYS + ": '" + r.dateRangeText() + "'");
        } else if (ChronoUnit.DAYS.between(range[0], range[1]) != 29) {
            problems.add("Date range " + r.dateRangeText() + " is not 30 days");
        }
        if (REPORT_TYPES.stream().noneMatch(t -> t.equalsIgnoreCase(r.reportType()))) {
            problems.add("Report Type " + r.reportType() + " is neither Campaign nor Engagement");
        }
        if (r.campaigns() != null) {
            problems.addAll(selectAllProblems(r.campaigns()));
        }
        if (r.parameters() != null) {
            problems.addAll(selectAllProblems(r.parameters()));
        } else if (typesWithParameters().contains(r.reportType().toLowerCase(Locale.ROOT))) {
            problems.add("Report Parameters section not shown for report type " + r.reportType());
        }
        if (!r.saveEnabled()) {
            problems.add("Save stayed disabled after filling every field");
        } else {
            if (!r.accepted()) {
                problems.add("Save not confirmed: [" + r.toastType() + "] '" + r.toastMessage() + "'");
            }
        }
        return problems;
    }

    /** Report types whose form must offer Report Parameters (rcs.reports.types.with.parameters). */
    public static Set<String> typesWithParameters() {
        Set<String> types = new HashSet<>();
        Arrays.stream(setting("rcs.reports.types.with.parameters", "Campaign").split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).forEach(types::add);
        return types;
    }

    public static List<String> selectAllProblems(SelectAllResult s) {
        List<String> problems = new ArrayList<>();
        if (s.available() == 0) {
            problems.add(s.section() + ": nothing to select");
            return problems;
        }
        if (!s.selectAllChecked()) {
            problems.add(s.section() + ": Select All is not checked");
        }
        if (s.checked() != s.available()) {
            problems.add(s.section() + ": " + s.checked() + " of " + s.available() + " selected after Select All");
        }
        if (s.chipsShown() != s.available()) {
            problems.add(s.section() + ": the form shows " + s.chipsShown() + " selected, " + s.available() + " available");
        }
        return problems;
    }

    // Opens a selection menu (Add) and reads its entries until two reads agree (empty accepted after 4s)
    @SuppressWarnings("unchecked")
    private List<MenuEntry> readMenu(By addButton, By sectionLabel) {
        wait.until(ExpectedConditions.visibilityOfElementLocated(sectionLabel));
        closeMenus();
        WebElement add = wait.until(ExpectedConditions.elementToBeClickable(addButton));
        jsScrollIntoView(add);
        add.click();
        waitUntil(Duration.ofSeconds(5), () -> isDisplayed(RCSReportsLocators.OPEN_MENU));
        final List<MenuEntry>[] last = new List[] { null };
        final long[] emptySince = { 0 };
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(15)).pollingEvery(Duration.ofMillis(400)).until(d -> {
                List<MenuEntry> now = menuEntries();
                boolean same = now.equals(last[0]);
                last[0] = now;
                if (!now.isEmpty()) {
                    emptySince[0] = 0;
                    return same ? now : null;
                }
                emptySince[0] = emptySince[0] == 0 ? System.currentTimeMillis() : emptySince[0];
                return System.currentTimeMillis() - emptySince[0] >= 4000 ? now : null;
            });
        } catch (TimeoutException e) {
            return last[0] == null ? List.of() : last[0];
        }
    }

    // Entries of the open menu, without its Select All
    @SuppressWarnings("unchecked")
    private List<MenuEntry> menuEntries() {
        Object raw = js().executeScript(
                "var ms = [...document.querySelectorAll('.cdk-overlay-container .mat-mdc-menu-panel')];"
                        + "var m = ms[ms.length - 1]; if (!m) return [];"
                        + "return [...m.querySelectorAll('mat-checkbox')].map(c => [c.querySelector('label') ?"
                        + " c.querySelector('label').textContent.replace(/\\s+/g, ' ').trim() : '',"
                        + " !!(c.querySelector('input') && c.querySelector('input').checked)]);");
        List<MenuEntry> entries = new ArrayList<>();
        if (raw instanceof List) {
            for (Object o : (List<Object>) raw) {
                List<Object> e = (List<Object>) o;
                String label = str(e.get(0));
                if (!label.equalsIgnoreCase(SELECT_ALL) && !label.isEmpty()) {
                    entries.add(new MenuEntry(label, Boolean.TRUE.equals(e.get(1))));
                }
            }
        }
        return entries;
    }

    @SuppressWarnings("unchecked")
    private boolean menuSelectAllChecked() {
        return Boolean.TRUE.equals(js().executeScript(
                "var ms = [...document.querySelectorAll('.cdk-overlay-container .mat-mdc-menu-panel')];"
                        + "var m = ms[ms.length - 1]; if (!m) return false;"
                        + "var c = [...m.querySelectorAll('mat-checkbox')].find(x => x.querySelector('label') &&"
                        + " x.querySelector('label').textContent.trim().toLowerCase() === 'select all');"
                        + "return !!(c && c.querySelector('input').checked);"));
    }

    // Clicks Select All of the open menu (when it is not already checked), reads the result, closes the menu
    private SelectAllResult selectAllInOpenMenu(String section, List<MenuEntry> before, By sectionLabel) {
        if (!before.isEmpty() && !menuSelectAllChecked()) {
            WebElement label = wait.until(d -> findNow(RCSReportsLocators.OPEN_MENU).stream().filter(this::shown)
                    .reduce((a, b) -> b).flatMap(m -> findNow(m, By.xpath(".//mat-checkbox//label[normalize-space()='Select All']"))
                            .stream().findFirst()).orElse(null));
            label.click();
            waitUntil(Duration.ofSeconds(5), () -> menuEntries().stream().allMatch(MenuEntry::checked));
        }
        List<MenuEntry> after = menuEntries();
        boolean selectAll = menuSelectAllChecked();
        closeMenus();
        int chips = chipsShown(sectionLabel);
        ExtentReportManager.logInfo(section + ": " + after.stream().filter(MenuEntry::checked).count() + " of " + after.size()
                + " selected (form shows " + chips + ")");
        return new SelectAllResult(section, before, after, selectAll, chips);
    }

    // Selected entries the form shows under a section: chips plus "N More"
    private int chipsShown(By sectionLabel) {
        Object raw = js().executeScript(
                "var l = arguments[0]; var box = l.parentElement.parentElement;"
                        + "var chips = box.querySelectorAll('mat-chip').length;"
                        + "var more = [...box.querySelectorAll('button')].map(b => b.textContent).find(t => /\\d+\\s*More/i.test(t));"
                        + "return chips + (more ? parseInt(more.match(/(\\d+)\\s*More/i)[1], 10) : 0);",
                wait.until(ExpectedConditions.presenceOfElementLocated(sectionLabel)));
        return (int) number(raw);
    }

    // ==================== Reports Logs: find / search / status ====================

    /**
     * The created report's row in Reports Logs (searched by name; the newest row of that name when several), refreshing
     * the list until it is listed (asynchronous creation) - null when not listed within rcs.reports.listed.wait.seconds.
     */
    public ReportRow findCreatedReport() {
        if (created == null || !created.accepted()) {
            return null;
        }
        showLogs();
        search(created.name());
        Duration max = Duration.ofSeconds(intSetting("rcs.reports.listed.wait.seconds", 60));
        long end = System.currentTimeMillis() + max.toMillis();
        ReportRow row = createdRowNow();
        while (row == null && System.currentTimeMillis() < end) {
            refreshList();
            row = createdRowNow();
        }
        createdRow = row;
        return row;
    }

    private ReportRow createdRowNow() {
        return readRows().stream().filter(r -> r.name().equals(created.name()))
                .max((a, b) -> Objects.compare(parseCreated(a.createdOn()), parseCreated(b.createdOn()),
                        (x, y) -> x == null ? -1 : y == null ? 1 : x.compareTo(y)))
                .orElse(null);
    }

    /** Full name, then cleared: names listed for the search and the row count before / after. */
    public SearchResult searchCreatedReport() {
        showLogs();
        clearSearch();
        int initial = activeRows().size();
        search(created.name());
        List<String> names = readRows().stream().map(ReportRow::name).toList();
        boolean empty = isDisplayed(RCSReportsLocators.ACTIVE_NO_RESULTS);
        clearSearch();
        return new SearchResult(initial, created.name(), names, empty, attr(RCSReportsLocators.ACTIVE_SEARCH, "value"),
                activeRows().size());
    }

    /** Polls the created report's status (Refresh) while it is processing, up to rcs.reports.status.max.wait.seconds. */
    public StatusPoll pollCreatedStatus() {
        Duration interval = Duration.ofSeconds(intSetting("rcs.reports.status.poll.seconds", 5));
        Duration max = Duration.ofSeconds(intSetting("rcs.reports.status.max.wait.seconds", 120));
        long start = System.currentTimeMillis();
        List<String> statuses = new ArrayList<>();
        ReportRow row = findCreatedReport();
        while (row != null) {
            statuses.add(row.status());
            if (!isProcessing(row.status()) || System.currentTimeMillis() - start >= max.toMillis()) {
                break;
            }
            pause(interval);
            refreshList();
            ReportRow next = createdRowNow();
            row = next == null ? row : next;
        }
        createdRow = row;
        boolean timedOut = row != null && isProcessing(row.status());
        return new StatusPoll(row, statuses, timedOut, Duration.ofMillis(System.currentTimeMillis() - start));
    }

    public static boolean isProcessing(String status) {
        String s = status == null ? "" : status.toLowerCase(Locale.ROOT);
        return s.contains("process") || s.contains("pending") || s.contains("progress") || s.contains("queue");
    }

    public static boolean isCompleted(String status) {
        return status != null && status.toLowerCase(Locale.ROOT).contains("complet");
    }

    /**
     * Problems of the created report's row: name, Created On (within rcs.reports.time.tolerance.minutes of the save, in
     * the browser's time zone), Date Range (the 30 days the form showed, ending today), Report Type, Category (the list
     * may abbreviate, e.g. Promo), Status (a known status), and the parameter / campaign counts.
     */
    public static List<String> rowProblems(ReportRow row, CreateResult c, LocalDate today) {
        List<String> problems = new ArrayList<>();
        if (!row.name().equals(c.name())) {
            problems.add("Report Name: '" + row.name() + "', expected '" + c.name() + "'");
        }
        LocalDateTime createdOn = parseCreated(row.createdOn());
        if (createdOn == null) {
            problems.add("Created On: '" + row.createdOn() + "' is not a date/time");
        } else if (c.savedAt() != null) {
            long minutes = Math.abs(ChronoUnit.MINUTES.between(c.savedAt(), createdOn));
            if (minutes > intSetting("rcs.reports.time.tolerance.minutes", 5)) {
                problems.add("Created On: " + row.createdOn() + " is " + minutes + " min from the save time " + c.savedAt());
            }
        }
        LocalDate[] listed = parseListRange(row.dateRange());
        LocalDate[] selected = parseInputRange(c.dateRangeText());
        if (listed == null) {
            problems.add("Date Range: '" + row.dateRange() + "' is not a date range");
        } else {
            if (selected != null && !(listed[0].equals(selected[0]) && listed[1].equals(selected[1]))) {
                problems.add("Date Range: " + row.dateRange() + ", selected " + c.dateRangeText());
            }
            if (!listed[1].equals(today) || ChronoUnit.DAYS.between(listed[0], listed[1]) != 29) {
                problems.add("Date Range: " + row.dateRange() + " is not " + LAST_30_DAYS + " ending " + today.format(LIST_DATE));
            }
        }
        if (!row.reportType().equalsIgnoreCase(c.reportType())) {
            problems.add("Report Type: '" + row.reportType() + "', selected '" + c.reportType() + "'");
        }
        if (!sameCategory(row.category(), c.category())) {
            problems.add("Report Category: '" + row.category() + "', selected '" + c.category() + "'");
        }
        Set<String> statuses = new HashSet<>();
        Arrays.stream(setting("rcs.reports.valid.statuses", DEFAULT_STATUSES).split(","))
                .forEach(s -> statuses.add(s.trim().toLowerCase(Locale.ROOT)));
        if (!statuses.contains(row.status().toLowerCase(Locale.ROOT))) {
            problems.add("Status: '" + row.status() + "' is not one of " + statuses);
        }
        if (c.parameters() != null && countShown(row.properties()) != c.parameters().checked()) {
            problems.add("Report Properties: '" + row.properties() + "' shows " + countShown(row.properties()) + ", selected "
                    + c.parameters().checked());
        }
        if (c.campaigns() != null && countShown(row.campaignIds()) != c.campaigns().checked()) {
            problems.add("Campaign Ids: " + countShown(row.campaignIds()) + " shown, selected " + c.campaigns().checked());
        }
        return problems;
    }

    // "Promo" for Promotional, "Trans" for Transactional: one is the start of the other
    private static boolean sameCategory(String listed, String selected) {
        if (listed == null || selected == null || listed.isBlank()) {
            return false;
        }
        String a = listed.trim().toLowerCase(Locale.ROOT);
        String b = selected.trim().toLowerCase(Locale.ROOT);
        return a.startsWith(b) || b.startsWith(a);
    }

    // "assistantName assistantId +18" -> 20
    private static int countShown(String text) {
        Matcher m = MORE.matcher(text);
        int more = m.find() ? Integer.parseInt(m.group(1)) : 0;
        String rest = MORE.matcher(text).replaceAll(" ").trim();
        int listed = rest.isEmpty() ? 0 : rest.split("\\s+").length;
        return listed + more;
    }

    // ==================== Download ====================

    /**
     * Clicks the created report's Download icon and waits for the file in rcs.download.dir/reports/&lt;run&gt; (partial
     * .crdownload / .tmp files are not counted). A zip is opened to count its entries. Extra tabs are closed.
     */
    public DownloadResult downloadCreatedReport() throws IOException {
        showLogs();
        search(created.name());
        WebElement button = rowElement(created.name()).findElement(RCSReportsLocators.ROW_DOWNLOAD);
        File dir = prepareDownloads();
        Set<String> before = listFiles(dir);
        String rcsWindow = driver.getWindowHandle();
        Set<String> windows = driver.getWindowHandles();
        jsScrollIntoView(button);
        button.click();
        Duration within = Duration.ofSeconds(intSetting("rcs.reports.download.wait.seconds", 60));
        List<String> files = newFiles(dir, before, within);
        // The download opens in a new tab: close it and return to the RCS portal
        for (String handle : driver.getWindowHandles()) {
            if (!windows.contains(handle)) {
                driver.switchTo().window(handle);
                driver.close();
            }
        }
        driver.switchTo().window(rcsWindow);
        boolean partial = listFiles(dir).stream().anyMatch(n -> n.endsWith(".crdownload") || n.endsWith(".tmp"));
        if (files.isEmpty()) {
            return new DownloadResult(null, 0, "", 0, partial, "No completed file within " + within.toSeconds() + "s in " + dir);
        }
        File file = new File(dir, files.get(0));
        waitForStableSize(file);
        String ext = file.getName().contains(".") ? file.getName().substring(file.getName().lastIndexOf('.') + 1)
                .toLowerCase(Locale.ROOT) : "";
        int entries = -1;
        String note = "";
        if ("zip".equals(ext)) {
            entries = 0;
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(file.toPath()))) {
                for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                    entries++;
                }
            } catch (IOException e) {
                note = "not a readable zip: " + e.getMessage();
            }
        }
        DownloadResult result = new DownloadResult(file.getName(), file.length(), ext, entries, partial, note);
        ExtentReportManager.logInfo("Downloaded " + file.getName() + " (" + file.length() + " bytes"
                + (entries >= 0 ? ", " + entries + " zip entries" : "") + ")");
        return result;
    }

    public static List<String> downloadProblems(DownloadResult d, String reportName) {
        List<String> problems = new ArrayList<>();
        if (!d.downloaded()) {
            problems.add(d.note().isEmpty() ? "No file downloaded" : d.note());
            return problems;
        }
        Set<String> allowed = new HashSet<>();
        Arrays.stream(setting("rcs.reports.download.extensions", DEFAULT_EXTENSIONS).split(","))
                .forEach(s -> allowed.add(s.trim().toLowerCase(Locale.ROOT)));
        if (!allowed.contains(d.extension())) {
            problems.add(d.file() + ": extension '" + d.extension() + "' is not one of " + allowed);
        }
        if (!d.note().isEmpty()) {
            problems.add(d.file() + ": " + d.note());
        }
        if ("zip".equals(d.extension()) && d.zipEntries() == 0) {
            problems.add(d.file() + ": the zip has no files");
        }
        if (!d.file().toLowerCase(Locale.ROOT).startsWith(reportName.toLowerCase(Locale.ROOT))) {
            problems.add(d.file() + ": file name does not start with the report name " + reportName);
        }
        return problems;
    }

    public File downloadDir() {
        return Paths.get(setting("rcs.download.dir", "target/downloads"), "reports", runId).toFile();
    }

    // ==================== List helpers ====================

    public void search(String text) {
        WebElement input = wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.ACTIVE_SEARCH));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(text, Keys.ENTER);
        waitUntil(Duration.ofSeconds(10), () -> readRows().stream().allMatch(r -> r.name().toLowerCase(Locale.ROOT)
                .contains(text.toLowerCase(Locale.ROOT))));
        waitForListSettled();
    }

    public void clearSearch() {
        WebElement input = wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.ACTIVE_SEARCH));
        if (str(input.getAttribute("value")).isEmpty()) {
            return;
        }
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE, Keys.ENTER);
        waitForListSettled();
    }

    public void refreshList() {
        List<WebElement> refresh = findNow(RCSReportsLocators.LOGS_REFRESH);
        if (refresh.isEmpty()) {
            driver.navigate().refresh();
            wait.until(ExpectedConditions.visibilityOfElementLocated(RCSReportsLocators.HEADING));
        } else {
            refresh.get(0).click();
        }
        waitForListSettled();
    }

    /** Rows of the Reports Logs listing: cells by column id, and the row's Download icon. */
    @SuppressWarnings("unchecked")
    public List<ReportRow> readRows() {
        Object raw = js().executeScript(
                "var b = document.querySelector('app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active'); if (!b) return [];"
                        + "return [...b.querySelectorAll('tr.mat-mdc-row, mat-row')].map(function (r) {"
                        + "  var cells = {}; [...r.children].forEach(function (c) {"
                        + "    var m = c.className.match(/cdk-column-(\\S+)/); if (!m) return;"
                        + "    var t = c.cloneNode(true); t.querySelectorAll('button').forEach(x => x.remove());"
                        // separate items of a cell (e.g. one span per property) joined with a space
                        + "    var leaves = [...t.querySelectorAll('*')].filter(e => !e.children.length)"
                        + "      .map(e => e.textContent.replace(/\\s+/g, ' ').trim()).filter(Boolean);"
                        + "    cells[m[1]] = (leaves.length ? leaves.join(' ') : t.textContent).replace(/\\s+/g, ' ').trim(); });"
                        + "  var d = r.querySelector('td.cdk-column-report_name .bi-download');"
                        + "  var btn = d ? d.closest('button') : null;"
                        + "  return [cells, !!(btn && btn.offsetParent), !!(btn && !btn.disabled)]; });");
        List<ReportRow> rows = new ArrayList<>();
        if (raw instanceof List) {
            for (Object o : (List<Object>) raw) {
                List<Object> r = (List<Object>) o;
                Map<String, String> cells = new LinkedHashMap<>();
                ((Map<String, Object>) r.get(0)).forEach((k, v) -> cells.put(k, str(v)));
                rows.add(new ReportRow(cells, Boolean.TRUE.equals(r.get(1)), Boolean.TRUE.equals(r.get(2))));
            }
        }
        return rows;
    }

    private List<WebElement> activeRows() {
        return findNow(RCSReportsLocators.ACTIVE_ROWS).stream().filter(this::shown).toList();
    }

    private WebElement rowElement(String name) {
        return activeRows().stream().filter(r -> findNow(r, RCSReportsLocators.cell("report_name")).stream()
                .anyMatch(c -> cellName(c).equals(name))).findFirst()
                .orElseThrow(() -> new IllegalStateException(name + " is not listed in Reports Logs"));
    }

    private String cellName(WebElement cell) {
        return str(js().executeScript("var t = arguments[0].cloneNode(true); t.querySelectorAll('button').forEach(x => x.remove());"
                + "return t.textContent;", cell)).replaceAll("\\s+", " ").trim();
    }

    /** Waits until the listing shows rows or the empty-state message and stays unchanged for two reads. */
    public void waitForListSettled() {
        final String[] last = { null };
        try {
            new WebDriverWait(driver, Duration.ofSeconds(15)).pollingEvery(Duration.ofMillis(400)).until(d -> {
                String now = str(js().executeScript(
                        "var b = document.querySelector('app-cst-reports-list mat-tab-body.mat-mdc-tab-body-active');"
                                + "return b ? b.innerText.length + ':' + b.querySelectorAll('tr.mat-mdc-row, mat-row').length"
                                + " + ':' + (b.innerText.indexOf('No Results Found') >= 0) : '';"));
                boolean settled = !now.isEmpty() && now.equals(last[0]);
                last[0] = now;
                return settled;
            });
        } catch (TimeoutException e) {
            // read what is there
        }
    }

    // ==================== Form helpers ====================

    private void selectDateRange(By input, String option) {
        WebElement field = wait.until(ExpectedConditions.elementToBeClickable(input));
        jsScrollIntoView(field);
        field.click();
        WebElement preset = wait.until(d -> findNow(RCSReportsLocators.dateRangeOption(option)).stream().filter(this::shown)
                .findFirst().orElse(null));
        preset.click();
        waitUntil(Duration.ofSeconds(5), () -> !attr(input, "value").isEmpty());
    }

    private List<String> readOptions(By ngSelect) {
        openDropdown(ngSelect);
        List<String> options;
        try {
            options = new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(300)).until(d -> {
                List<String> now = findNow(RCSReportsLocators.OPEN_OPTIONS).stream().filter(this::shown)
                        .filter(o -> !str(o.getAttribute("class")).contains("ng-option-disabled")).map(this::textOf)
                        .filter(t -> !t.isEmpty()).toList();
                return now.isEmpty() ? null : now;
            });
        } catch (TimeoutException e) {
            options = List.of();
        }
        closeDropdown(ngSelect);
        return options;
    }

    private void selectOption(By ngSelect, String text) {
        openDropdown(ngSelect);
        WebElement option = wait.until(d -> findNow(RCSReportsLocators.OPEN_OPTIONS).stream().filter(this::shown)
                .filter(o -> textOf(o).equalsIgnoreCase(text)).findFirst().orElse(null));
        option.click();
        closeDropdown(ngSelect);
        waitUntil(Duration.ofSeconds(5), () -> selectedValue(ngSelect).equalsIgnoreCase(text));
    }

    private String selectedValue(By ngSelect) {
        List<WebElement> select = findNow(ngSelect);
        return select.isEmpty() ? "" : findNow(select.get(0), By.cssSelector(".ng-value-label")).stream().findFirst()
                .map(this::textOf).orElse("");
    }

    private void openDropdown(By ngSelect) {
        WebElement select = wait.until(ExpectedConditions.visibilityOfElementLocated(ngSelect));
        jsScrollIntoView(select);
        if (isDisplayed(RCSReportsLocators.DROPDOWN_PANEL)) {
            return;
        }
        WebElement container = findNow(select, By.cssSelector(".ng-select-container")).stream().findFirst().orElse(select);
        try {
            new Actions(driver).moveToElement(container).click().perform();
        } catch (WebDriverException e) {
            js().executeScript("arguments[0].dispatchEvent(new MouseEvent('mousedown', {bubbles: true}));", container);
        }
        if (!waitUntil(Duration.ofSeconds(3), () -> isDisplayed(RCSReportsLocators.DROPDOWN_PANEL))) {
            js().executeScript("arguments[0].dispatchEvent(new MouseEvent('mousedown', {bubbles: true}));", container);
            waitUntil(Duration.ofSeconds(3), () -> isDisplayed(RCSReportsLocators.DROPDOWN_PANEL));
        }
    }

    private void closeDropdown(By ngSelect) {
        if (!isDisplayed(RCSReportsLocators.DROPDOWN_PANEL)) {
            return;
        }
        try {
            List<WebElement> inputs = findNow(driver.findElement(ngSelect), By.cssSelector("input"));
            if (!inputs.isEmpty()) {
                inputs.get(0).sendKeys(Keys.ESCAPE);
            }
            waitUntil(Duration.ofSeconds(3), () -> !isDisplayed(RCSReportsLocators.DROPDOWN_PANEL));
        } catch (WebDriverException e) {
            // closes on the next click elsewhere
        }
    }

    /** Closes an open selection menu (its backdrop). */
    public void closeMenus() {
        for (int i = 0; i < 3 && isDisplayed(RCSReportsLocators.OPEN_MENU); i++) {
            List<WebElement> backdrop = findNow(RCSReportsLocators.MENU_BACKDROP);
            if (backdrop.isEmpty()) {
                new Actions(driver).sendKeys(Keys.ESCAPE).perform();
            } else {
                js().executeScript("arguments[0].click();", backdrop.get(backdrop.size() - 1));
            }
            waitUntil(Duration.ofSeconds(3), () -> !isDisplayed(RCSReportsLocators.OPEN_MENU));
        }
    }

    // ==================== Dates ====================

    public ZoneId browserZone() {
        try {
            return ZoneId.of(str(js().executeScript("return Intl.DateTimeFormat().resolvedOptions().timeZone;")));
        } catch (RuntimeException e) {
            return ZoneId.systemDefault();
        }
    }

    public LocalDate browserToday() {
        return LocalDate.now(browserZone());
    }

    private LocalDateTime browserNow() {
        return LocalDateTime.now(browserZone());
    }

    public static LocalDateTime parseCreated(String text) {
        try {
            return LocalDateTime.parse(text.trim(), CREATED_FORMAT);
        } catch (DateTimeParseException | NullPointerException e) {
            return null;
        }
    }

    /** "25/11/2026 - 24/12/2026" -> [from, to], or null. */
    public static LocalDate[] parseListRange(String text) {
        return parseRange(text, LIST_DATE);
    }

    /** "November 25, 2026 - December 24, 2026" -> [from, to], or null. */
    public static LocalDate[] parseInputRange(String text) {
        return parseRange(text, INPUT_DATE);
    }

    private static LocalDate[] parseRange(String text, DateTimeFormatter format) {
        if (text == null || !text.contains(" - ")) {
            return null;
        }
        String[] parts = text.split(" - ");
        try {
            return new LocalDate[] { LocalDate.parse(parts[0].trim(), format), LocalDate.parse(parts[1].trim(), format) };
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // ==================== Download helpers ====================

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

    // ==================== Toasts ====================

    private void markToastsSeen() {
        js().executeScript("document.querySelectorAll('.alert-wrapper .alert').forEach(a => a.setAttribute('data-seen', '1'));");
    }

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

    private boolean waitUntil(Duration within, BooleanSupplier condition) {
        try {
            return new WebDriverWait(driver, within).pollingEvery(Duration.ofMillis(200))
                    .until(d -> condition.getAsBoolean() ? Boolean.TRUE : null);
        } catch (TimeoutException e) {
            return false;
        }
    }

    // Interval between status checks (the list has no push update)
    private void pause(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String attr(By locator, String name) {
        List<WebElement> found = findNow(locator);
        return found.isEmpty() ? "" : str(found.get(0).getAttribute(name)).trim();
    }

    private String textOf(WebElement element) {
        try {
            return str(js().executeScript("return arguments[0].textContent;", element)).replaceAll("\\s+", " ").trim();
        } catch (StaleElementReferenceException e) {
            return "";
        }
    }

    private String textNow(By locator) {
        List<WebElement> found = findNow(locator);
        return found.isEmpty() ? "" : textOf(found.get(0));
    }

    private boolean isDisplayed(By locator) {
        return findNow(locator).stream().anyMatch(this::shown);
    }

    private List<WebElement> findNow(By locator) {
        return findNow(driver, locator);
    }

    // Elements present now: without the driver's implicit wait, which would delay every lookup of an absent element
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

    private boolean shown(WebElement element) {
        try {
            return element.isDisplayed();
        } catch (StaleElementReferenceException e) {
            return false;
        }
    }

    private void jsScrollIntoView(WebElement element) {
        js().executeScript("arguments[0].scrollIntoView({block:'center', inline:'nearest'});", element);
    }

    private JavascriptExecutor js() {
        return (JavascriptExecutor) driver;
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0;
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
