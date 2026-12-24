package pages.rcs;

import locators.rcs.RCSDashboardLocators;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import utils.ConfigReader;
import utils.ExtentReportManager;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Page object for the RCS portal Dashboard, and the Dashboard flow of RCSDashboardFlowTest: navigation, the
 * Assistants dropdown (options read from the page, approval status checked against Manage Assistants) and the details
 * shown for the selected assistant (compared with an external test-data file or the assistant's View Assistant page).
 *
 * Nothing is hardcoded: assistant names, IDs and expected values come from the application or from the file in
 * rcs.dashboard.expected.data. Manage Assistants and View Assistant are only read (search, open the View page).
 */
public class RCSDashboardPage {

    public static final String HEADING = "Dashboard";
    public static final String NO_ITEMS = "No items found";
    public static final String APPROVED = "Approved";

    // Field labels as the Dashboard shows them
    public static final String SERVICE_ACCOUNT = "Service Account Name";
    public static final String NAME = "Assistant Name";
    public static final String ID = "Assistant ID";
    public static final String USE_CASE = "Assistant Use Case";
    public static final String ICON = "Assistant Icon";
    public static final String COVER = "Assistant Cover Image";
    public static final String NUMBER = "Primary Number";
    public static final String WEBSITE = "Primary Website";
    public static final String EMAIL = "Primary Email Id";
    public static final String PRIVACY = "Privacy URL";
    public static final String TERMS = "Terms & Conditions URL";

    public static final List<String> TEXT_FIELDS = List.of(SERVICE_ACCOUNT, NAME, ID, USE_CASE, NUMBER, WEBSITE, EMAIL,
            PRIVACY, TERMS);
    public static final List<String> IMAGE_FIELDS = List.of(ICON, COVER);
    public static final List<String> URL_FIELDS = List.of(WEBSITE, PRIVACY, TERMS);
    public static final List<String> ALL_FIELDS = List.of(SERVICE_ACCOUNT, NAME, ID, USE_CASE, ICON, COVER, NUMBER, WEBSITE,
            EMAIL, PRIVACY, TERMS);

    public static final String DEFAULT_EXPECTED_DATA = "src/test/resources/testdata/rcs_dashboard_assistants.csv";
    public static final String DEFAULT_REQUIRED_FIELDS = SERVICE_ACCOUNT + "," + NAME + "," + ID + "," + USE_CASE + ","
            + ICON + "," + COVER;

    /** View Assistant labels that differ from the Dashboard ones. */
    private static final Map<String, String> VIEW_LABELS = Map.of("Assistant Cover", COVER);
    private static final Pattern EMAIL_FORMAT = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern NUMBER_FORMAT = Pattern.compile("^\\+?[0-9][0-9 \\-]{6,18}[0-9]$");

    // ==================== Results ====================

    /** One entry of the Assistants dropdown: name, status badge (blank when none) and whether it can be selected. */
    public record AssistantOption(String name, String status, boolean disabled) {
    }

    /**
     * The dropdown as read: expanded, its options, "No items found" shown, and the selections tried (selected name ->
     * name shown in the closed dropdown afterwards) with whether the panel closed after each.
     */
    public record DropdownCheck(boolean expanded, List<AssistantOption> options, boolean noItemsShown,
            Map<String, String> selections, Map<String, Boolean> closedAfterSelect, String detailsNameWhenEmpty) {
        public List<String> names() {
            return options.stream().map(AssistantOption::name).toList();
        }
    }

    /** One row of Manage Assistants. */
    public record ListedAssistant(String name, String serviceAccount, String status) {
        public boolean approved() {
            return APPROVED.equalsIgnoreCase(status);
        }
    }

    /**
     * Approval status of the offered assistants from Manage Assistants: rows found by searching each offered name,
     * and the rows of the list's first page (assistants that are not approved must not be offered).
     */
    public record ApprovalCheck(String serviceAccount, List<AssistantOption> options, Map<String, List<ListedAssistant>> searched,
            List<ListedAssistant> firstPage) {
    }

    public record ImageInfo(boolean present, boolean visible, boolean loaded, long naturalWidth, long naturalHeight, String src) {
    }

    /** Field shown on the Dashboard: text, link target (null when shown as text) and image (null for text fields). */
    public record FieldValue(boolean shown, String text, String href, ImageInfo image) {
    }

    public record AssistantDetails(Map<String, FieldValue> fields) {
        public FieldValue field(String name) {
            return fields.getOrDefault(name, new FieldValue(false, "", null, null));
        }

        public String text(String name) {
            FieldValue value = field(name);
            return value.image() != null ? Objects.toString(value.image().src(), "") : value.text();
        }
    }

    /** Expected values of one assistant and where they come from (test-data file or View Assistant page). */
    public record ExpectedDetails(String assistant, String source, Map<String, String> values) {
        public String value(String field) {
            return values.getOrDefault(field, "");
        }
    }

    public record SelectionResult(String requested, String shownInDropdown, boolean closedAfterSelect, AssistantDetails details) {
    }

    public record SwitchResult(String assistantA, String assistantB, ExpectedDetails expectedB, AssistantDetails aBefore,
            AssistantDetails bDetails, AssistantDetails aAfter) {
    }

    // ==================== State ====================

    private final WebDriver driver;
    private final WebDriverWait wait;
    private final AssistantsPage assistantsPage;
    private String dashboardUrl;
    private DropdownCheck lastDropdown;
    private ApprovalCheck lastApproval;
    private String detailsAssistant;
    private ExpectedDetails detailsExpected;
    private AssistantDetails detailsShown;
    private String headerServiceAccount = "";
    private final Map<String, ExpectedDetails> expectedCache = new LinkedHashMap<>();

    public RCSDashboardPage(WebDriver driver, AssistantsPage assistantsPage) {
        this.driver = driver;
        int seconds = base.DriverFactory.isHeadlessModeEnabled() ? 45 : 30;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(seconds));
        this.wait.ignoring(StaleElementReferenceException.class);
        this.assistantsPage = assistantsPage;
    }

    public DropdownCheck getLastDropdown() {
        return lastDropdown;
    }

    public ApprovalCheck getLastApproval() {
        return lastApproval;
    }

    public String getDetailsAssistant() {
        return detailsAssistant;
    }

    public ExpectedDetails getDetailsExpected() {
        return detailsExpected;
    }

    public AssistantDetails getDetailsShown() {
        return detailsShown;
    }

    public String getHeaderServiceAccount() {
        return headerServiceAccount;
    }

    // ==================== Navigation ====================

    public boolean isMenuVisible() {
        try {
            return wait.until(ExpectedConditions.visibilityOfElementLocated(RCSDashboardLocators.DASHBOARD_MENU)).isDisplayed();
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean isMenuClickable() {
        try {
            wait.until(ExpectedConditions.elementToBeClickable(RCSDashboardLocators.DASHBOARD_MENU));
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    /**
     * Opens the Dashboard from the side menu and waits until it is loaded. When the portal already shows the
     * Dashboard (it opens there after SSO), Manage Assistants is opened first so the menu click is a real redirect.
     * Returns the Dashboard URL.
     */
    public String navigateToDashboard() {
        ExtentReportManager.logStep("Navigate to the RCS Dashboard from the side menu");
        if (isOnDashboard()) {
            assistantsPage.navigateToManageAssistants();
        }
        openFromMenu();
        dashboardUrl = driver.getCurrentUrl().split("\\?")[0];
        ExtentReportManager.logPass("RCS Dashboard opened: " + dashboardUrl);
        return dashboardUrl;
    }

    // Side menu click (route when the menu cannot be clicked), then waits for the Dashboard to load
    private void openFromMenu() {
        try {
            WebElement menu = wait.until(ExpectedConditions.elementToBeClickable(RCSDashboardLocators.DASHBOARD_MENU));
            jsScrollIntoView(menu);
            menu.click();
            new WebDriverWait(driver, Duration.ofSeconds(15)).until(ExpectedConditions.urlContains("/dashboard"));
        } catch (TimeoutException | ElementClickInterceptedException e) {
            if (dashboardUrl == null) {
                throw e;
            }
            driver.navigate().to(dashboardUrl);
        }
        waitForDashboardLoaded();
    }

    /** Back on the Dashboard (with no dropdown open); reopens it when another page is shown. */
    public void showDashboard() {
        if (!isOnDashboard()) {
            openFromMenu();
        }
        closeDropdown();
    }

    public boolean isOnDashboard() {
        return driver.getCurrentUrl().split("\\?")[0].endsWith("/dashboard") && isDisplayed(RCSDashboardLocators.PAGE);
    }

    public boolean isReachable() {
        return dashboardUrl != null;
    }

    /** Heading, Assistants dropdown and the details card are shown and the details stop changing. */
    public void waitForDashboardLoaded() {
        wait.until(ExpectedConditions.visibilityOfElementLocated(RCSDashboardLocators.HEADING));
        wait.until(ExpectedConditions.visibilityOfElementLocated(RCSDashboardLocators.ASSISTANT_SELECT));
        // An assistant is selected by default once the list has loaded: wait for its details (or an empty selection)
        try {
            new WebDriverWait(driver, Duration.ofSeconds(15)).pollingEvery(Duration.ofMillis(500))
                    .until(d -> !selectedName().isEmpty() ? !readDetails(false).text(NAME).isEmpty() : null);
        } catch (TimeoutException e) {
            // no assistant selected (none offered) - the empty state is checked by the tests
        }
        waitForStableDetails();
        headerServiceAccount = textNow(RCSDashboardLocators.HEADER_SERVICE_ACCOUNT);
    }

    public String getHeadingText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(RCSDashboardLocators.HEADING)).getText().trim();
    }

    public boolean isMenuActive() {
        return isDisplayed(RCSDashboardLocators.DASHBOARD_MENU_ACTIVE);
    }

    public boolean isAssistantDropdownDisplayed() {
        return isDisplayed(RCSDashboardLocators.ASSISTANT_SELECT) && isDisplayed(RCSDashboardLocators.ASSISTANT_LABEL);
    }

    public boolean isDetailsSectionDisplayed() {
        return isDisplayed(RCSDashboardLocators.DETAIL_BLOCKS);
    }

    /** Error toasts shown on the page (empty when none). */
    public List<String> getErrorMessages() {
        return findNow(RCSDashboardLocators.ERROR_TOASTS).stream().filter(this::shown).map(e -> e.getText().trim())
                .filter(t -> !t.isEmpty()).toList();
    }

    /** Labels of the detail fields the Dashboard shows, in page order. */
    public List<String> getDetailLabels() {
        return new ArrayList<>(readDetails(false).fields().keySet());
    }

    // ==================== Assistants dropdown ====================

    /**
     * Expands the dropdown, reads its options, then selects the first option and (when there are several) the last
     * one, recording the name shown afterwards and whether the panel closed. Leaves the first option selected.
     */
    public DropdownCheck checkAssistantDropdown() {
        ExtentReportManager.logStep("Assistants dropdown: expand, read the options, select");
        showDashboard();
        boolean expanded = openDropdown();
        List<AssistantOption> options = readOptions();
        boolean noItems = findNow(RCSDashboardLocators.DROPDOWN_OPTIONS).stream().filter(this::shown)
                .anyMatch(o -> textOf(o).equalsIgnoreCase(NO_ITEMS));
        closeDropdown();

        Map<String, String> selections = new LinkedHashMap<>();
        Map<String, Boolean> closed = new LinkedHashMap<>();
        List<AssistantOption> selectable = options.stream().filter(o -> !o.disabled()).toList();
        if (!selectable.isEmpty()) {
            List<String> toTry = new ArrayList<>();
            if (selectable.size() > 1) {
                toTry.add(selectable.get(selectable.size() - 1).name());
            }
            toTry.add(selectable.get(0).name()); // first option last, so it stays selected
            for (String name : toTry) {
                SelectionResult r = selectAssistant(name);
                selections.put(name, r.shownInDropdown());
                closed.put(name, r.closedAfterSelect());
            }
        }
        String emptyName = options.isEmpty() ? readDetails(false).text(NAME) : null;
        lastDropdown = new DropdownCheck(expanded, options, noItems, selections, closed, emptyName);
        ExtentReportManager.logInfo("Assistants offered: " + lastDropdown.names() + " (statuses: "
                + options.stream().map(AssistantOption::status).toList() + ")");
        return lastDropdown;
    }

    /**
     * Selects an assistant by name (ignoring case), waits until its details are shown and returns them with the
     * name the closed dropdown shows and whether the panel closed by itself.
     */
    public SelectionResult selectAssistant(String name) {
        showDashboard();
        openDropdown();
        WebElement option = wait.until(d -> findNow(RCSDashboardLocators.DROPDOWN_OPTIONS).stream().filter(this::shown)
                .filter(o -> optionName(o).equalsIgnoreCase(name)).findFirst().orElse(null));
        jsScrollIntoView(option);
        try {
            option.click();
        } catch (ElementClickInterceptedException e) {
            js().executeScript("arguments[0].click();", option);
        }
        boolean closed = waitUntil(Duration.ofSeconds(3), () -> !isDisplayed(RCSDashboardLocators.DROPDOWN_PANEL));
        closeDropdown();
        // Details refresh for the new assistant
        try {
            new WebDriverWait(driver, Duration.ofSeconds(20)).pollingEvery(Duration.ofMillis(300))
                    .until(d -> hasAllFields(readDetails(false)) && readDetails(false).text(NAME).equalsIgnoreCase(name));
        } catch (TimeoutException e) {
            ExtentReportManager.logWarning("Details still show '" + readDetails(false).text(NAME) + "' after selecting " + name);
        }
        waitForStableDetails();
        AssistantDetails details = readDetails(true);
        return new SelectionResult(name, selectedName(), closed, details);
    }

    /** Name shown in the closed dropdown. */
    public String selectedName() {
        return textNow(RCSDashboardLocators.SELECTED_NAME);
    }

    public static List<String> dropdownProblems(DropdownCheck d, boolean closesOnSelect) {
        List<String> problems = new ArrayList<>();
        if (!d.expanded()) {
            problems.add("The Assistants dropdown did not expand");
        }
        if (d.options().isEmpty()) {
            if (!d.noItemsShown()) {
                problems.add("No assistant offered and no '" + NO_ITEMS + "' message");
            }
            if (d.detailsNameWhenEmpty() != null && !d.detailsNameWhenEmpty().isEmpty()) {
                problems.add("No assistant offered but the details show " + d.detailsNameWhenEmpty());
            }
            return problems;
        }
        Set<String> seen = new HashSet<>();
        for (AssistantOption o : d.options()) {
            if (o.name().isBlank()) {
                problems.add("An option has no assistant name");
            } else if (!seen.add(o.name().toLowerCase(Locale.ROOT))) {
                problems.add("Duplicate option: " + o.name());
            }
            if (o.disabled()) {
                problems.add(o.name() + " cannot be selected");
            }
            if (!o.status().isEmpty() && !APPROVED.equalsIgnoreCase(o.status())) {
                problems.add(o.name() + " is offered with status '" + o.status() + "'");
            }
        }
        d.selections().forEach((requested, shown) -> {
            if (!requested.equalsIgnoreCase(shown)) {
                problems.add("Selected " + requested + " but the dropdown shows '" + shown + "'");
            }
            if (closesOnSelect && !Boolean.TRUE.equals(d.closedAfterSelect().get(requested))) {
                problems.add("The dropdown stayed open after selecting " + requested);
            }
        });
        return problems;
    }

    // ==================== Approval status (Manage Assistants) ====================

    /**
     * Reads the approval status of every offered assistant from Manage Assistants (search by name) and the rows of
     * the list's first page, then returns to the Dashboard. Only reads; nothing is changed.
     */
    public ApprovalCheck verifyApprovalInManageAssistants(List<AssistantOption> options) {
        ExtentReportManager.logStep("Check the approval status of the offered assistants in Manage Assistants");
        String serviceAccount = headerServiceAccount;
        assistantsPage.navigateToManageAssistants();
        List<ListedAssistant> firstPage = readListedAssistants();
        Map<String, List<ListedAssistant>> searched = new LinkedHashMap<>();
        for (AssistantOption option : options) {
            assistantsPage.searchAssistants(option.name());
            searched.put(option.name(), readListedAssistants().stream()
                    .filter(l -> l.name().equalsIgnoreCase(option.name())).toList());
        }
        if (!options.isEmpty()) {
            assistantsPage.clearSearch();
        }
        openFromMenu();
        lastApproval = new ApprovalCheck(serviceAccount, options, searched, firstPage);
        ExtentReportManager.logInfo("Manage Assistants status of the offered assistants: " + searched);
        return lastApproval;
    }

    public static List<String> approvalProblems(ApprovalCheck c) {
        List<String> problems = new ArrayList<>();
        Set<String> offered = new HashSet<>();
        c.options().forEach(o -> offered.add(o.name().toLowerCase(Locale.ROOT)));
        for (AssistantOption o : c.options()) {
            List<ListedAssistant> rows = forAccount(c.searched().getOrDefault(o.name(), List.of()), c.serviceAccount());
            if (rows.isEmpty()) {
                problems.add(o.name() + " is offered but not found in Manage Assistants");
            } else if (rows.stream().noneMatch(ListedAssistant::approved)) {
                problems.add(o.name() + " is offered but its status in Manage Assistants is "
                        + rows.stream().map(ListedAssistant::status).toList());
            }
        }
        for (ListedAssistant row : forAccount(c.firstPage(), c.serviceAccount())) {
            if (!row.approved() && offered.contains(row.name().toLowerCase(Locale.ROOT))
                    && !hasApprovedRow(c, row.name())) {
                problems.add(row.name() + " (" + row.status() + ") is offered");
            }
        }
        return problems;
    }

    /** Approved assistants of this service account on the Manage Assistants first page that are not offered. */
    public static List<String> approvedNotOffered(ApprovalCheck c) {
        Set<String> offered = new HashSet<>();
        c.options().forEach(o -> offered.add(o.name().toLowerCase(Locale.ROOT)));
        return forAccount(c.firstPage(), c.serviceAccount()).stream().filter(ListedAssistant::approved)
                .map(ListedAssistant::name).filter(n -> !offered.contains(n.toLowerCase(Locale.ROOT))).distinct().toList();
    }

    /** Non-approved assistants of this service account that the first page of Manage Assistants lists. */
    public static List<String> nonApprovedListed(ApprovalCheck c) {
        return forAccount(c.firstPage(), c.serviceAccount()).stream().filter(l -> !l.approved())
                .map(l -> l.name() + " (" + l.status() + ")").toList();
    }

    private static boolean hasApprovedRow(ApprovalCheck c, String name) {
        return forAccount(c.searched().getOrDefault(name, List.of()), c.serviceAccount()).stream()
                .anyMatch(ListedAssistant::approved);
    }

    private static List<ListedAssistant> forAccount(List<ListedAssistant> rows, String serviceAccount) {
        if (serviceAccount == null || serviceAccount.isBlank()) {
            return rows;
        }
        return rows.stream().filter(r -> r.serviceAccount().isBlank() || r.serviceAccount().equalsIgnoreCase(serviceAccount))
                .toList();
    }

    private List<ListedAssistant> readListedAssistants() {
        assistantsPage.waitForListOrNoData();
        List<ListedAssistant> rows = new ArrayList<>();
        for (WebElement row : findNow(RCSDashboardLocators.LIST_ROWS)) {
            String name = cellText(row, RCSDashboardLocators.LIST_CELL_NAME);
            if (!name.isEmpty()) {
                rows.add(new ListedAssistant(name, cellText(row, RCSDashboardLocators.LIST_CELL_SERVICE_ACCOUNT),
                        cellText(row, RCSDashboardLocators.LIST_CELL_STATUS)));
            }
        }
        return rows;
    }

    // ==================== Selected assistant details ====================

    /**
     * Picks the assistant whose details are checked: rcs.dashboard.assistant when set, otherwise the first offered
     * assistant that Manage Assistants shows as Approved (the first offered one when that was not checked).
     */
    public String chooseAssistantForDetails() {
        List<AssistantOption> options = lastDropdown != null ? lastDropdown.options() : null;
        if (options == null) {
            showDashboard();
            openDropdown();
            options = readOptions();
            closeDropdown();
        }
        List<String> names = options.stream().filter(o -> !o.disabled()).map(AssistantOption::name).toList();
        String configured = setting("rcs.dashboard.assistant", "");
        if (!configured.isEmpty()) {
            return names.stream().filter(n -> n.equalsIgnoreCase(configured)).findFirst().orElse(null);
        }
        if (lastApproval != null) {
            for (String name : names) {
                if (hasApprovedRow(lastApproval, name)) {
                    return name;
                }
            }
        }
        return names.isEmpty() ? null : names.get(0);
    }

    /**
     * Expected values of the assistant (from the test-data file, else its View Assistant page), then selects it on
     * the Dashboard and reads the details shown. Results are kept for the per-field checks.
     */
    public AssistantDetails loadDetailsOf(String name) throws IOException {
        detailsAssistant = name;
        detailsExpected = expectedDetailsFor(name);
        ExtentReportManager.logStep("Select " + name + " on the Dashboard and read its details");
        detailsShown = selectAssistant(name).details();
        logDetails(name, detailsShown);
        return detailsShown;
    }

    /**
     * Expected details of an assistant: its row in the test-data file (rcs.dashboard.expected.data) when there is one,
     * otherwise the values its View Assistant page shows (Manage Assistants, read only). Returns to the Dashboard.
     */
    public ExpectedDetails expectedDetailsFor(String name) throws IOException {
        String key = name.toLowerCase(Locale.ROOT);
        if (expectedCache.containsKey(key)) {
            return expectedCache.get(key);
        }
        ExpectedDetails expected = testDataFor(name);
        if (expected == null) {
            expected = viewPageDetails(name);
        }
        expectedCache.put(key, expected);
        ExtentReportManager.logInfo("Expected details of " + name + " from " + expected.source());
        return expected;
    }

    /** Row of the test-data file for this assistant (and this service account when the file gives one), or null. */
    public ExpectedDetails testDataFor(String name) throws IOException {
        Path file = expectedDataFile();
        if (!Files.isRegularFile(file)) {
            return null;
        }
        List<List<String>> rows = parseCsv(Files.readString(file, StandardCharsets.UTF_8));
        if (rows.isEmpty()) {
            return null;
        }
        List<String> header = rows.get(0).stream().map(String::trim).toList();
        for (List<String> row : rows.subList(1, rows.size())) {
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = 0; i < header.size() && i < row.size(); i++) {
                values.put(header.get(i), row.get(i).trim());
            }
            String account = values.getOrDefault(SERVICE_ACCOUNT, "");
            if (values.getOrDefault(NAME, "").equalsIgnoreCase(name)
                    && (account.isEmpty() || headerServiceAccount.isEmpty() || account.equalsIgnoreCase(headerServiceAccount))) {
                values.values().removeIf(String::isEmpty); // blank cell = not checked
                return new ExpectedDetails(name, "test data " + file, values);
            }
        }
        return null;
    }

    public static Path expectedDataFile() {
        return Paths.get(setting("rcs.dashboard.expected.data", DEFAULT_EXPECTED_DATA));
    }

    // Opens the assistant's View page from Manage Assistants (search, eye icon), reads it, returns to the Dashboard
    @SuppressWarnings("unchecked")
    private ExpectedDetails viewPageDetails(String name) {
        ExtentReportManager.logStep("Read the expected details of " + name + " from its View Assistant page");
        assistantsPage.navigateToManageAssistants();
        assistantsPage.searchAssistants(name);
        assistantsPage.waitForListOrNoData();
        WebElement row = findNow(RCSDashboardLocators.LIST_ROWS).stream()
                .filter(r -> cellText(r, RCSDashboardLocators.LIST_CELL_NAME).equalsIgnoreCase(name))
                .filter(r -> headerServiceAccount.isEmpty()
                        || cellText(r, RCSDashboardLocators.LIST_CELL_SERVICE_ACCOUNT).equalsIgnoreCase(headerServiceAccount))
                .findFirst().orElseThrow(() -> new IllegalStateException(name + " not found in Manage Assistants"
                        + (headerServiceAccount.isEmpty() ? "" : " for service account " + headerServiceAccount)));
        WebElement view = row.findElement(RCSDashboardLocators.ROW_VIEW_BUTTON);
        jsScrollIntoView(view);
        try {
            view.click();
        } catch (ElementClickInterceptedException e) {
            js().executeScript("arguments[0].click();", view);
        }
        wait.until(ExpectedConditions.urlContains("/view/"));
        wait.until(ExpectedConditions.visibilityOfElementLocated(RCSDashboardLocators.VIEW_FIELD_BLOCKS));
        // The page first shows "N/A" placeholders and empty images while the assistant loads: wait for this
        // assistant's name and real image files, read twice unchanged
        final Map<String, String>[] last = new Map[] { null };
        Map<String, String> values;
        try {
            values = new WebDriverWait(driver, Duration.ofSeconds(30)).pollingEvery(Duration.ofMillis(500))
                    .until(d -> {
                        Map<String, String> v = readViewFields();
                        boolean same = v.equals(last[0]);
                        last[0] = v;
                        return viewLoaded(v, name) && same ? v : null;
                    });
        } catch (TimeoutException e) {
            Map<String, String> shown = last[0] == null ? Map.of() : last[0];
            Map<String, String> masked = new LinkedHashMap<>();
            shown.forEach((k, v) -> masked.put(k, IMAGE_FIELDS.contains(k) ? fileName(v) : mask(k, v)));
            throw new IllegalStateException("The View Assistant page of " + name + " did not finish loading within 30s"
                    + " - expected details unavailable. Shown: " + masked);
        }
        Map<String, String> expected = new LinkedHashMap<>();
        values.forEach((k, v) -> expected.put(k, isPlaceholder(v) ? "" : v)); // N/A = not configured
        openFromMenu();
        return new ExpectedDetails(name, "View Assistant page", expected);
    }

    // Every field label shown, the requested assistant's name, and both images with a real file
    private static boolean viewLoaded(Map<String, String> v, String name) {
        return v.keySet().containsAll(ALL_FIELDS) && v.getOrDefault(NAME, "").equalsIgnoreCase(name)
                && IMAGE_FIELDS.stream().allMatch(f -> !fileName(v.getOrDefault(f, "")).isEmpty());
    }

    private static boolean isPlaceholder(String value) {
        String v = value == null ? "" : value.trim();
        return v.isEmpty() || v.equalsIgnoreCase("N/A") || v.equalsIgnoreCase("NA") || v.matches("-+");
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> readViewFields() {
        Object raw = js().executeScript(
                "var out = {};"
                        + "document.querySelectorAll('app-sa-cc-view-assistants .col').forEach(function (c) {"
                        + "  var l = c.querySelector('p.text-muted'); if (!l) return;"
                        + "  var k = l.textContent.replace(/\\s+/g, ' ').trim(); if (!k || (k in out)) return;"
                        + "  var img = c.querySelector('img'); var h = c.querySelector('h6');"
                        + "  out[k] = img ? (img.currentSrc || img.src || '') : (h ? h.textContent.replace(/\\s+/g, ' ').trim() : '');"
                        + "});"
                        + "return out;");
        Map<String, String> values = new LinkedHashMap<>();
        if (raw instanceof Map) {
            ((Map<String, Object>) raw).forEach((k, v) -> values.put(VIEW_LABELS.getOrDefault(k, k), str(v)));
        }
        values.keySet().retainAll(ALL_FIELDS);
        return values;
    }

    /** Fields shown on the Dashboard; with waitForImages, waits (up to 10s) until the images have loaded. */
    @SuppressWarnings("unchecked")
    public AssistantDetails readDetails(boolean waitForImages) {
        if (waitForImages) {
            waitUntil(Duration.ofSeconds(10), () -> Boolean.TRUE.equals(js().executeScript(
                    "return [...document.querySelectorAll('app-dashboard .info_label_para img')].every(i => i.complete);")));
        }
        Object raw = js().executeScript(
                "var out = {};"
                        + "document.querySelectorAll('app-dashboard .info_label_para').forEach(function (b) {"
                        + "  var l = b.querySelector('span.label'); if (!l) return;"
                        + "  var k = l.textContent.replace(/\\s+/g, ' ').trim();"
                        + "  var p = b.querySelector('p'); var a = b.querySelector('a[href]'); var i = b.querySelector('img');"
                        + "  out[k] = {text: p ? p.textContent.replace(/\\s+/g, ' ').trim() : (a ? a.textContent.trim() : ''),"
                        + "    href: a ? a.href : null,"
                        + "    img: i ? {src: i.currentSrc || i.src || '', complete: i.complete, w: i.naturalWidth, h: i.naturalHeight,"
                        + "      shown: !!(i.offsetWidth || i.offsetHeight)} : null};"
                        + "});"
                        + "return out;");
        Map<String, FieldValue> fields = new LinkedHashMap<>();
        if (raw instanceof Map) {
            ((Map<String, Object>) raw).forEach((label, value) -> {
                Map<String, Object> v = (Map<String, Object>) value;
                ImageInfo image = null;
                if (v.get("img") instanceof Map) {
                    Map<String, Object> i = (Map<String, Object>) v.get("img");
                    long w = number(i.get("w"));
                    long h = number(i.get("h"));
                    image = new ImageInfo(true, Boolean.TRUE.equals(i.get("shown")),
                            Boolean.TRUE.equals(i.get("complete")) && w > 0 && h > 0, w, h, str(i.get("src")));
                }
                fields.put(label, new FieldValue(true, str(v.get("text")), v.get("href") == null ? null : str(v.get("href")), image));
            });
        }
        return new AssistantDetails(fields);
    }

    /**
     * Problems of one field: shown, required fields not blank, the value equal to the expected one (when expected),
     * format (number, email, URL), link target equal to the text, images visible and loaded. The Assistant Name must
     * equal the selected assistant and the Service Account Name the one in the portal header.
     */
    public static List<String> fieldProblems(String field, AssistantDetails shown, ExpectedDetails expected,
            String selectedAssistant, String headerServiceAccount) {
        List<String> problems = new ArrayList<>();
        FieldValue value = shown.field(field);
        String exp = expected == null ? "" : expected.value(field);
        boolean required = requiredFields().contains(field.toLowerCase(Locale.ROOT));
        if (!value.shown()) {
            // Every field has its labelled block on the Dashboard (an unconfigured one shows it blank)
            problems.add(field + " is not shown on the Dashboard (fields shown: " + shown.fields().keySet() + ")");
            return problems;
        }
        if (IMAGE_FIELDS.contains(field)) {
            ImageInfo image = value.image();
            if (image == null) {
                if (required || !exp.isEmpty()) {
                    problems.add(field + ": no image shown");
                }
                return problems;
            }
            if (!image.visible()) {
                problems.add(field + ": image not visible");
            }
            if (!image.loaded()) {
                problems.add(field + ": image did not load (natural size " + image.naturalWidth() + "x" + image.naturalHeight()
                        + ", " + fileName(image.src()) + ")");
            }
            if (!exp.isEmpty() && !image.src().contains(exp) && !fileName(image.src()).equals(fileName(exp))) {
                problems.add(field + ": shows " + fileName(image.src()) + ", expected " + fileName(exp) + " (" + expected.source() + ")");
            }
            return problems;
        }
        String text = value.text();
        if (text.isEmpty()) {
            if (required || !exp.isEmpty()) {
                problems.add(field + " is blank" + (exp.isEmpty() ? "" : ", expected " + mask(field, exp)
                        + " (" + expected.source() + ")"));
            }
            return problems;
        }
        if (!exp.isEmpty() && !sameValue(field, text, exp)) {
            problems.add(field + ": shows '" + mask(field, text) + "', expected '" + mask(field, exp) + "' (" + expected.source() + ")");
        }
        if (NAME.equals(field) && selectedAssistant != null && !text.equalsIgnoreCase(selectedAssistant)) {
            problems.add(field + ": shows '" + text + "' but '" + selectedAssistant + "' is selected");
        }
        if (SERVICE_ACCOUNT.equals(field) && headerServiceAccount != null && !headerServiceAccount.isEmpty()
                && !text.equalsIgnoreCase(headerServiceAccount)) {
            problems.add(field + ": shows '" + text + "' but the portal header shows '" + headerServiceAccount + "'");
        }
        if (NUMBER.equals(field) && !NUMBER_FORMAT.matcher(text).matches()) {
            problems.add(field + ": '" + mask(field, text) + "' is not a phone number");
        }
        if (EMAIL.equals(field) && !EMAIL_FORMAT.matcher(text).matches()) {
            problems.add(field + ": '" + mask(field, text) + "' is not an email address");
        }
        if (URL_FIELDS.contains(field)) {
            if (!isWebUrl(text)) {
                problems.add(field + ": '" + text + "' is not an http(s) URL");
            }
            if (value.href() != null && !sameUrl(value.href(), text)) {
                problems.add(field + ": link opens '" + value.href() + "' but shows '" + text + "'");
            }
        }
        return problems;
    }

    /** True when the Dashboard shows the labelled block of every field (TC03_01 - TC03_11). */
    public static boolean hasAllFields(AssistantDetails details) {
        return details.fields().keySet().containsAll(ALL_FIELDS);
    }

    /** Fields whose labelled block the Dashboard does not show. */
    public static List<String> missingFields(AssistantDetails details) {
        return ALL_FIELDS.stream().filter(f -> !details.fields().containsKey(f)).toList();
    }

    /** URL fields shown as text without a link (informational: the Dashboard shows them as text). */
    public static List<String> fieldsWithoutLink(AssistantDetails details) {
        return URL_FIELDS.stream().filter(f -> details.field(f).shown() && !details.field(f).text().isEmpty()
                && details.field(f).href() == null).toList();
    }

    public static Set<String> requiredFields() {
        Set<String> required = new HashSet<>();
        Arrays.stream(setting("rcs.dashboard.required.fields", DEFAULT_REQUIRED_FIELDS).split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).forEach(required::add);
        return required;
    }

    public static boolean dropdownClosesOnSelect() {
        return Boolean.parseBoolean(setting("rcs.dashboard.dropdown.closes.on.select", "true"));
    }

    // ==================== Switching between assistants ====================

    /**
     * Assistant B: the first other approved (else offered) assistant, or null when only one is offered.
     */
    public String chooseSecondAssistant(String assistantA) {
        if (lastDropdown == null) {
            return null;
        }
        List<String> others = lastDropdown.options().stream().filter(o -> !o.disabled()).map(AssistantOption::name)
                .filter(n -> !n.equalsIgnoreCase(assistantA)).toList();
        if (lastApproval != null) {
            for (String name : others) {
                if (hasApprovedRow(lastApproval, name)) {
                    return name;
                }
            }
        }
        return others.isEmpty() ? null : others.get(0);
    }

    /** Selects A, then B, then A again, reading the details each time (expected details of B read first). */
    public SwitchResult switchAssistants(String a, String b) throws IOException {
        ExpectedDetails expectedB = expectedDetailsFor(b);
        ExtentReportManager.logStep("Switch assistants: " + a + " -> " + b + " -> " + a);
        AssistantDetails aBefore = selectAssistant(a).details();
        AssistantDetails bDetails = selectAssistant(b).details();
        AssistantDetails aAfter = selectAssistant(a).details();
        return new SwitchResult(a, b, expectedB, aBefore, bDetails, aAfter);
    }

    public static List<String> switchProblems(SwitchResult r, String headerServiceAccount) {
        List<String> problems = new ArrayList<>();
        for (String field : ALL_FIELDS) {
            fieldProblems(field, r.bDetails(), r.expectedB(), r.assistantB(), headerServiceAccount)
                    .forEach(p -> problems.add("After switching to " + r.assistantB() + ": " + p));
        }
        for (String field : List.of(NAME, ID)) {
            String before = r.aBefore().text(field);
            if (!before.isEmpty() && before.equalsIgnoreCase(r.bDetails().text(field))) {
                problems.add(field + " still shows " + r.assistantA() + "'s value after switching to " + r.assistantB());
            }
        }
        for (String field : ALL_FIELDS) {
            String before = r.aBefore().text(field);
            String after = r.aAfter().text(field);
            if (!before.equals(after)) {
                problems.add(field + " of " + r.assistantA() + " changed after switching back: '" + mask(field, before)
                        + "' -> '" + mask(field, after) + "'");
            }
        }
        return problems;
    }

    // ==================== Dropdown helpers ====================

    private boolean openDropdown() {
        if (isDisplayed(RCSDashboardLocators.DROPDOWN_PANEL)) {
            return true;
        }
        WebElement container = wait.until(ExpectedConditions.visibilityOfElementLocated(RCSDashboardLocators.ASSISTANT_SELECT_CONTAINER));
        jsScrollIntoView(container);
        try {
            new Actions(driver).moveToElement(container).click().perform();
        } catch (WebDriverException e) {
            js().executeScript("arguments[0].dispatchEvent(new MouseEvent('mousedown', {bubbles: true}));", container);
        }
        if (!waitUntil(Duration.ofSeconds(3), () -> isDisplayed(RCSDashboardLocators.DROPDOWN_PANEL))) {
            js().executeScript("arguments[0].dispatchEvent(new MouseEvent('mousedown', {bubbles: true}));", container);
        }
        return waitUntil(Duration.ofSeconds(5), () -> isDisplayed(RCSDashboardLocators.DROPDOWN_PANEL));
    }

    /** Options of the open panel, read until two reads agree ("No items found" is not an option). */
    @SuppressWarnings("unchecked")
    private List<AssistantOption> readOptions() {
        final List<AssistantOption>[] last = new List[] { null };
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(500)).until(d -> {
                List<AssistantOption> now = findNow(RCSDashboardLocators.DROPDOWN_OPTIONS).stream().filter(this::shown)
                        .filter(o -> !textOf(o).equalsIgnoreCase(NO_ITEMS))
                        .map(o -> new AssistantOption(optionName(o), childText(o, RCSDashboardLocators.OPTION_STATUS),
                                Objects.toString(o.getAttribute("class"), "").contains("ng-option-disabled")))
                        .toList();
                boolean same = now.equals(last[0]);
                last[0] = now;
                return same ? now : null;
            });
        } catch (TimeoutException e) {
            return last[0] == null ? List.of() : last[0];
        }
    }

    private void closeDropdown() {
        if (!isDisplayed(RCSDashboardLocators.DROPDOWN_PANEL)) {
            return;
        }
        try {
            List<WebElement> inputs = findNow(RCSDashboardLocators.ASSISTANT_SELECT).stream()
                    .flatMap(s -> findNow(s, By.cssSelector("input")).stream()).toList();
            if (!inputs.isEmpty()) {
                inputs.get(0).sendKeys(Keys.ESCAPE);
            }
            waitUntil(Duration.ofSeconds(3), () -> !isDisplayed(RCSDashboardLocators.DROPDOWN_PANEL));
        } catch (WebDriverException e) {
            // closes on the next click elsewhere
        }
    }

    // Name of an option without its status badge
    private String optionName(WebElement option) {
        String name = childText(option, RCSDashboardLocators.OPTION_NAME);
        if (!name.isEmpty()) {
            return name;
        }
        String status = childText(option, RCSDashboardLocators.OPTION_STATUS);
        String text = textOf(option);
        return status.isEmpty() ? text : text.replace(status, "").trim();
    }

    // ==================== Waits / logging ====================

    // Details read twice in a row unchanged (the Dashboard refreshes them after a selection)
    private void waitForStableDetails() {
        final AssistantDetails[] last = { null };
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(500)).until(d -> {
                AssistantDetails now = readDetails(false);
                boolean same = now.equals(last[0]);
                last[0] = now;
                return same;
            });
        } catch (TimeoutException e) {
            // read what is there
        }
    }

    private boolean waitUntil(Duration within, java.util.function.BooleanSupplier condition) {
        try {
            return new WebDriverWait(driver, within).pollingEvery(Duration.ofMillis(200))
                    .until(d -> condition.getAsBoolean() ? Boolean.TRUE : null);
        } catch (TimeoutException e) {
            return false;
        }
    }

    private static void logDetails(String name, AssistantDetails details) {
        StringBuilder sb = new StringBuilder("Dashboard details of ").append(name).append(": ");
        details.fields().forEach((field, value) -> sb.append(field).append("=")
                .append(value.image() != null ? fileName(value.image().src()) + (value.image().loaded() ? " (loaded "
                        + value.image().naturalWidth() + "x" + value.image().naturalHeight() + ")" : " (not loaded)")
                        : "'" + mask(field, value.text()) + "'")
                .append("; "));
        ExtentReportManager.logInfo(sb.toString());
        System.out.println(sb);
    }

    // ==================== Value helpers ====================

    private static boolean sameValue(String field, String shown, String expected) {
        if (NUMBER.equals(field)) {
            return digits(shown).equals(digits(expected));
        }
        if (URL_FIELDS.contains(field)) {
            return sameUrl(shown, expected);
        }
        if (IMAGE_FIELDS.contains(field)) {
            return shown.contains(expected);
        }
        if (NAME.equals(field) || EMAIL.equals(field) || SERVICE_ACCOUNT.equals(field)) {
            return shown.equalsIgnoreCase(expected);
        }
        return shown.replaceAll("\\s+", " ").trim().equals(expected.replaceAll("\\s+", " ").trim());
    }

    private static boolean sameUrl(String a, String b) {
        return normUrl(a).equals(normUrl(b));
    }

    private static String normUrl(String url) {
        String u = url.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u.toLowerCase(Locale.ROOT);
    }

    private static boolean isWebUrl(String text) {
        try {
            URI uri = URI.create(text.trim());
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getHost().contains(".");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String digits(String text) {
        return text.replaceAll("[^0-9]", "");
    }

    private static String fileName(String src) {
        String s = src == null ? "" : src.split("[?#]")[0];
        return s.substring(s.lastIndexOf('/') + 1);
    }

    /** Masks phone numbers and email addresses in report text (keeps the last 4 digits / the domain). */
    public static String mask(String field, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (NUMBER.equals(field)) {
            String d = digits(value);
            return d.length() <= 4 ? "****" : "*".repeat(d.length() - 4) + d.substring(d.length() - 4);
        }
        if (EMAIL.equals(field)) {
            int at = value.indexOf('@');
            return at <= 0 ? "***" : value.charAt(0) + "***" + value.substring(at);
        }
        return value;
    }

    /** CSV rows (quoted cells supported); blank lines and lines starting with # are skipped. */
    static List<List<String>> parseCsv(String content) {
        List<List<String>> rows = new ArrayList<>();
        for (String line : content.replace("\uFEFF", "").split("\\r?\\n")) {
            if (line.isBlank() || line.trim().startsWith("#")) {
                continue;
            }
            List<String> cells = new ArrayList<>();
            StringBuilder cell = new StringBuilder();
            boolean quoted = false;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (quoted) {
                    if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else if (c == '"') {
                        quoted = false;
                    } else {
                        cell.append(c);
                    }
                } else if (c == '"') {
                    quoted = true;
                } else if (c == ',') {
                    cells.add(cell.toString());
                    cell.setLength(0);
                } else {
                    cell.append(c);
                }
            }
            cells.add(cell.toString());
            rows.add(cells);
        }
        return rows;
    }

    // ==================== Utilities ====================

    private String cellText(WebElement row, By cell) {
        List<WebElement> cells = findNow(row, cell);
        return cells.isEmpty() ? "" : str(js().executeScript("return arguments[0].textContent;", cells.get(0)))
                .replaceAll("\\s+", " ").trim();
    }

    private String childText(WebElement parent, By child) {
        List<WebElement> found = findNow(parent, child);
        return found.isEmpty() ? "" : textOf(found.get(0));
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
}
