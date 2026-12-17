package pages.rcs;

import locators.rcs.CampaignPageLocators;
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

import java.io.File;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Page object for the RCS portal Campaign module: campaign list (search, download, operator filter, date range,
 * refresh, row menu), the Setup / Edit / Clone Campaign form (contacts import, template drawer, variables,
 * capability toggle, Save Draft, Send), Campaign Overview (View) and the Create New Report page opened by Export.
 * Used by RCSCampaignFlowTest through RCSCampaignTestHelper.
 */
public class CampaignPage {

    private static final Duration SUBMIT_TIMEOUT = Duration.ofSeconds(60);

    /** Start / End Time in the list, e.g. "17/12/2026, 03:51:27 pm" (lowercase am/pm). */
    public static final DateTimeFormatter LIST_TIME_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("dd/MM/yyyy, hh:mm:ss a").toFormatter(Locale.ENGLISH);
    /** Each side of the date range input, e.g. "December 11, 2026". */
    public static final DateTimeFormatter DATE_RANGE_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH);

    /** One row of the campaign list, as displayed. */
    public record CampaignRow(String name, String status, String assistant, String category, String operator,
            String campaignType, String template, String tags, String startTime, String endTime) {
    }

    /** Upload summary of the form: file, mobile number column and record counts (-1 when not shown). */
    public record UploadSummary(String fileName, String mobileColumn, int valid, int total, int duplicate, int invalid) {
    }

    /** A template offered by the Choose Template drawer. */
    public record DrawerTemplate(String name, String type) {
    }

    /** Outcome of Save Draft / Send: the toast shown and whether the list was reached. */
    public record ActionResult(boolean success, String message) {
    }

    private final WebDriver driver;
    private final WebDriverWait wait;
    private final Duration listTimeout;

    public CampaignPage(WebDriver driver) {
        this.driver = driver;
        int timeout = base.DriverFactory.isHeadlessModeEnabled() ? 45 : 30;
        this.listTimeout = Duration.ofSeconds(timeout);
        this.wait = new WebDriverWait(driver, listTimeout);
        // Angular re-renders lists and dropdown options while they load
        this.wait.ignoring(StaleElementReferenceException.class);
    }

    // ==================== Navigation ====================

    /**
     * Opens Campaign from the RCS portal side menu (or its route when the menu cannot be clicked), waits for the
     * list and returns its URL.
     */
    public String navigateToCampaigns() {
        try {
            WebElement menu = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.CAMPAIGN_MENU));
            jsScrollIntoView(menu);
            menu.click();
        } catch (TimeoutException | ElementClickInterceptedException e) {
            // Route: /rcs/cst/<service id>/campaign - same base as the current portal page
            String url = driver.getCurrentUrl().split("\\?")[0];
            int cst = url.indexOf("/cst/");
            if (cst < 0) {
                throw e;
            }
            int end = url.indexOf('/', cst + 5);
            driver.get((end > 0 ? url.substring(0, end) : url) + "/campaign");
        }
        waitForCampaignList();
        return driver.getCurrentUrl().split("\\?")[0];
    }

    /** Waits for the "Campaigns" header and for the list (rows or "No Results Found") to settle. */
    public void waitForCampaignList() {
        wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.LIST_PAGE_HEADER));
        waitForListSettled();
    }

    public boolean isOnCampaignList() {
        return !visible(CampaignPageLocators.LIST_PAGE_HEADER).isEmpty();
    }

    public String getListHeaderText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.LIST_PAGE_HEADER))
                .getText().trim();
    }

    /**
     * The list reloads after each search / filter / refresh, showing a skeleton and sometimes a transient
     * "No Results Found". Waits until it shows rows or the empty message and stays unchanged for ~1s.
     */
    public void waitForListSettled() {
        pause(400);
        final String[] last = { "" };
        final int[] stable = { 0 };
        try {
            new WebDriverWait(driver, listTimeout).pollingEvery(Duration.ofMillis(400)).until(d -> {
                String state = listState();
                boolean loaded = !state.startsWith("0|") || state.endsWith("|true");
                if (loaded && state.equals(last[0])) {
                    stable[0]++;
                } else {
                    stable[0] = 0;
                }
                last[0] = state;
                return stable[0] >= 2;
            });
        } catch (TimeoutException e) {
            // Leave it to the caller's checks to report what is shown
        }
    }

    // "rows|all rows text|no-results shown", read in one script call (no implicit wait on absent elements)
    private String listState() {
        Object state = js().executeScript(
                "var rows = [...document.querySelectorAll('mat-row')];"
                        + "var none = [...document.querySelectorAll('h3')].some(h => h.offsetParent && h.innerText.trim() === 'No Results Found');"
                        + "return rows.length + '|' + rows.map(r => r.innerText.replace(/\\s+/g, ' ').trim()).join('#') + '|' + none;");
        return state == null ? "" : state.toString();
    }

    public boolean isNoResultsDisplayed() {
        return listState().endsWith("|true");
    }

    // ==================== List data ====================

    /** Header texts in display order (read from the DOM, so columns scrolled out of view are included). */
    public List<String> getTableHeaders() {
        wait.until(ExpectedConditions.presenceOfElementLocated(CampaignPageLocators.TABLE_HEADER_CELLS));
        List<String> headers = new ArrayList<>();
        for (WebElement th : driver.findElements(CampaignPageLocators.TABLE_HEADER_CELLS)) {
            String text = textContent(th);
            if (!text.isEmpty()) {
                headers.add(text);
            }
        }
        return headers;
    }

    public int getRowCount() {
        return driver.findElements(CampaignPageLocators.TABLE_ROWS).size();
    }

    /** All rows currently listed (read in one script call). */
    @SuppressWarnings("unchecked")
    public List<CampaignRow> getRows() {
        Object result = js().executeScript(
                "var cols = arguments[0];"
                        + "return [...document.querySelectorAll('mat-row')].map(r => cols.map(c => {"
                        + "  var td = r.querySelector('td.cdk-column-' + c); if (!td) return '';"
                        + "  var copy = td.cloneNode(true); copy.querySelectorAll('button, mat-icon').forEach(b => b.remove());"
                        + "  return copy.textContent.replace(/\\s+/g, ' ').trim(); }));",
                List.of(CampaignPageLocators.COL_NAME, CampaignPageLocators.COL_STATUS, CampaignPageLocators.COL_ASSISTANT,
                        CampaignPageLocators.COL_CATEGORY, CampaignPageLocators.COL_OPERATOR,
                        CampaignPageLocators.COL_CAMPAIGN_TYPE, CampaignPageLocators.COL_TEMPLATE,
                        CampaignPageLocators.COL_TAGS, CampaignPageLocators.COL_START_TIME,
                        CampaignPageLocators.COL_END_TIME));
        List<CampaignRow> rows = new ArrayList<>();
        if (result == null) {
            return rows;
        }
        for (Object item : (List<Object>) result) {
            List<Object> c = (List<Object>) item;
            rows.add(new CampaignRow(str(c.get(0)), str(c.get(1)), str(c.get(2)), str(c.get(3)), str(c.get(4)),
                    str(c.get(5)), str(c.get(6)), str(c.get(7)), str(c.get(8)), str(c.get(9))));
        }
        return rows;
    }

    /** Listed campaign names. */
    public List<String> getListedNames() {
        return getRows().stream().map(CampaignRow::name).toList();
    }

    /** Listed row whose campaign name equals {@code name} (ignoring case), or null. */
    public CampaignRow findRow(String name) {
        return getRows().stream().filter(r -> r.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    private WebElement findRowElement(String name) {
        for (WebElement row : driver.findElements(CampaignPageLocators.TABLE_ROWS)) {
            List<WebElement> cells = row.findElements(CampaignPageLocators.cell(CampaignPageLocators.COL_NAME));
            if (!cells.isEmpty() && cellName(cells.get(0)).equalsIgnoreCase(name)) {
                return row;
            }
        }
        return null;
    }

    // The name cell also holds the row menu button (icon text "more_vert")
    private String cellName(WebElement cell) {
        Object text = js().executeScript("var c = arguments[0].cloneNode(true);"
                + "c.querySelectorAll('button, mat-icon').forEach(b => b.remove());"
                + "return c.textContent.replace(/\\s+/g, ' ').trim();", cell);
        return text == null ? "" : text.toString();
    }

    /** Parses a list Start / End Time; null when it is not a date (e.g. "N/A" for drafts). */
    public static LocalDateTime parseListTime(String text) {
        try {
            return LocalDateTime.parse(text.replaceAll("\\s+", " ").trim(), LIST_TIME_FORMAT);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // ==================== Search ====================

    /** Types into the search box and waits until the list shows only matching names (or the empty message). */
    public void search(String text) {
        WebElement box = wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.SEARCH_BOX));
        box.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        box.sendKeys(text);
        waitForListSettled();
        if (!searchResultMatches(text)) {
            try {
                new WebDriverWait(driver, Duration.ofSeconds(20)).pollingEvery(Duration.ofMillis(500))
                        .until(d -> searchResultMatches(text));
            } catch (TimeoutException e) {
                // The caller validates and reports the listed names
            }
            waitForListSettled();
        }
    }

    private boolean searchResultMatches(String text) {
        if (isNoResultsDisplayed()) {
            return true;
        }
        List<String> names = getListedNames();
        return !names.isEmpty() && names.stream().allMatch(n -> n.toLowerCase().contains(text.toLowerCase()));
    }

    public String getSearchText() {
        Object value = js().executeScript("return arguments[0].value;",
                driver.findElement(CampaignPageLocators.SEARCH_BOX));
        return value == null ? "" : value.toString();
    }

    /** Empties the search box (when it has text) and waits for the full list. */
    public void clearSearch() {
        if (getSearchText().isEmpty()) {
            return;
        }
        WebElement box = driver.findElement(CampaignPageLocators.SEARCH_BOX);
        box.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        if (!getSearchText().isEmpty()) {
            js().executeScript("arguments[0].value=''; arguments[0].dispatchEvent(new Event('input',{bubbles:true}));", box);
        }
        waitForListSettled();
    }

    // ==================== Download ====================

    public boolean isDownloadButtonEnabled() {
        List<WebElement> button = visible(CampaignPageLocators.DOWNLOAD_BUTTON);
        return !button.isEmpty() && button.get(0).isEnabled();
    }

    public void clickDownload() {
        WebElement button = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.DOWNLOAD_BUTTON));
        jsScrollIntoView(button);
        button.click();
    }

    // ==================== Filters / refresh ====================

    /** Opens the Filters panel; the first click on the button does not always open it, so it is retried. */
    public void openFiltersPanel() {
        for (int attempt = 1; attempt <= 3 && visible(CampaignPageLocators.OPEN_FILTER_PANEL).isEmpty(); attempt++) {
            WebElement button = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.FILTERS_BUTTON));
            jsScrollIntoView(button);
            if (attempt == 1) {
                button.click();
            } else {
                jsClick(button);
            }
            try {
                new WebDriverWait(driver, Duration.ofSeconds(3)).until(
                        d -> !visible(CampaignPageLocators.OPEN_FILTER_PANEL).isEmpty());
            } catch (TimeoutException e) {
                // try again
            }
        }
        wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.FILTER_OPERATOR_SELECT));
    }

    /** Operator options offered by the filter panel (enabled ones). */
    public List<String> getOperatorFilterOptions() {
        openFiltersPanel();
        List<String> options = optionTexts(openDropdown(CampaignPageLocators.FILTER_OPERATOR_SELECT));
        closeDropdown(CampaignPageLocators.FILTER_OPERATOR_SELECT);
        return options;
    }

    /** Selects the operator in the filter panel, clicks Apply and waits for the list. */
    public void applyOperatorFilter(String operator) {
        openFiltersPanel();
        selectOption(CampaignPageLocators.FILTER_OPERATOR_SELECT, operator);
        wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.FILTER_APPLY_BUTTON)).click();
        waitForListSettled();
    }

    /** Texts of the applied-filter chips, e.g. "Operator Type: Jio". */
    public List<String> getAppliedFilterChips() {
        List<String> chips = new ArrayList<>();
        for (WebElement chip : visible(CampaignPageLocators.APPLIED_FILTER_CHIPS)) {
            chips.add(innerText(chip));
        }
        return chips;
    }

    /** Clicks Clear All when filters are applied and waits for the list. */
    public void clearAllFiltersIfApplied() {
        List<WebElement> clearAll = visible(CampaignPageLocators.CLEAR_ALL_FILTERS);
        if (!clearAll.isEmpty()) {
            clearAll.get(0).click();
            waitForListSettled();
        }
    }

    /** Toolbar Refresh (reloads the list data only; search and filters stay). */
    public void clickRefresh() {
        WebElement refresh = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.REFRESH_BUTTON));
        jsScrollIntoView(refresh);
        refresh.click();
        waitForListSettled();
    }

    // ==================== Date range ====================

    /** Picks a preset range (e.g. "Last 7 Days") from the date range input and waits for the list. */
    public void selectDateRange(String option) {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.DATE_RANGE_INPUT));
        jsScrollIntoView(input);
        input.click();
        wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.dateRangeOption(option))).click();
        wait.until(d -> !getDateRangeText().isEmpty());
        waitForListSettled();
    }

    /** Text of the date range input, e.g. "December 11, 2026 - December 17, 2026" (empty when none). */
    public String getDateRangeText() {
        List<WebElement> input = driver.findElements(CampaignPageLocators.DATE_RANGE_INPUT);
        if (input.isEmpty()) {
            return "";
        }
        Object value = js().executeScript("return arguments[0].value;", input.get(0));
        return value == null ? "" : value.toString().trim();
    }

    /** Start and end date of the range shown in the date input, or null when it cannot be read. */
    public LocalDate[] getSelectedDateRange() {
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

    /** Time zone the browser renders dates in (IANA id, e.g. "Asia/Calcutta"). */
    public String getBrowserTimeZone() {
        Object zone = js().executeScript("return Intl.DateTimeFormat().resolvedOptions().timeZone;");
        return zone == null ? "" : zone.toString();
    }

    // ==================== Row menu ====================

    /** Items of the campaign's row menu (three dots), e.g. [View, Clone] or [Edit]; the menu is closed again. */
    public List<String> getRowMenuItems(String name) {
        openRowMenu(name);
        List<String> items = new ArrayList<>();
        for (WebElement item : visible(CampaignPageLocators.OPEN_ROW_MENU_ITEMS)) {
            items.add(innerText(item));
        }
        new Actions(driver).sendKeys(Keys.ESCAPE).perform();
        try {
            new WebDriverWait(driver, Duration.ofSeconds(3)).until(
                    d -> visible(CampaignPageLocators.OPEN_ROW_MENU_ITEMS).isEmpty());
        } catch (TimeoutException e) {
            js().executeScript("var b = document.querySelector('.cdk-overlay-backdrop'); if (b) b.click();");
        }
        return items;
    }

    /** Row menu (three dots) -> item (View / Edit / Clone). */
    public void clickRowMenuItem(String name, String item) {
        openRowMenu(name);
        wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.openRowMenuItem(item))).click();
    }

    private void openRowMenu(String name) {
        WebElement row = Objects.requireNonNull(findRowElement(name), "Campaign not listed: " + name);
        WebElement dots = row.findElement(CampaignPageLocators.ROW_MENU_BUTTON);
        jsScrollIntoView(dots);
        dots.click();
        wait.until(d -> !visible(CampaignPageLocators.OPEN_ROW_MENU_ITEMS).isEmpty());
    }

    // ==================== Setup / Edit / Clone form ====================

    public void clickSetupCampaign() {
        wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.SETUP_CAMPAIGN_BUTTON)).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.SETUP_PAGE_HEADER));
    }

    /** Waits for the form page with the given header locator (Setup / Edit / Clone) and returns its text. */
    public String waitForFormHeader(By header) {
        WebElement element = wait.until(ExpectedConditions.visibilityOfElementLocated(header));
        // The form fields are filled in after the page shows (edit / clone load the saved campaign)
        waitForFormLoaded();
        return element.getText().trim();
    }

    public boolean isDisplayed(By locator) {
        return !visible(locator).isEmpty();
    }

    /** Edit / Clone fill the form from the saved campaign; waits until the category shows (or 10s). */
    private void waitForFormLoaded() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(400))
                    .until(d -> !getSelectedCategory().isEmpty() || isDisplayed(CampaignPageLocators.SETUP_PAGE_HEADER));
        } catch (TimeoutException e) {
            // The caller checks the values
        }
    }

    public void enterCampaignName(String name) {
        type(CampaignPageLocators.CAMPAIGN_NAME_INPUT, name);
    }

    /** Empties the name field and moves focus away, so its "required" message shows. */
    public void clearCampaignName() {
        WebElement input = wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.CAMPAIGN_NAME_INPUT));
        jsScrollIntoView(input);
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(Keys.TAB);
    }

    public String getCampaignNameValue() {
        return fieldValue(CampaignPageLocators.CAMPAIGN_NAME_INPUT);
    }

    /** True when Angular marks the name field invalid (empty, or an existing name - checked by the server). */
    public boolean isCampaignNameInvalid() {
        String cls = driver.findElement(CampaignPageLocators.CAMPAIGN_NAME_INPUT).getAttribute("class");
        return cls != null && cls.contains("ng-invalid");
    }

    /**
     * The existing-name check runs on the server after typing: waits until the field is settled (not pending)
     * and returns the name's own messages (empty when the name is accepted).
     */
    public List<String> waitForCampaignNameErrors(Duration timeout) {
        try {
            new WebDriverWait(driver, timeout).pollingEvery(Duration.ofMillis(400)).until(d -> {
                String cls = Objects.toString(d.findElement(CampaignPageLocators.CAMPAIGN_NAME_INPUT).getAttribute("class"), "");
                return !cls.contains("ng-pending") && (cls.contains("ng-invalid") ? !getNameErrors().isEmpty() : true);
            });
        } catch (TimeoutException e) {
            // Return what is shown
        }
        return getNameErrors();
    }

    /** Messages shown under the campaign name field. */
    public List<String> getNameErrors() {
        Object result = js().executeScript(
                "var i = document.getElementById('campaign_name'); if (!i) return [];"
                        + "var box = i.parentElement; for (var n = 0; n < 3 && box && !box.querySelector('.invalid-feedback, .text-danger'); n++) box = box.parentElement;"
                        + "if (!box) return [];"
                        + "return [...box.querySelectorAll('.invalid-feedback, .text-danger')].filter(e => e.offsetParent)"
                        + ".map(e => e.innerText.replace(/\\s+/g, ' ').trim()).filter(t => t && t !== '*');");
        List<String> errors = new ArrayList<>();
        if (result instanceof List<?> list) {
            list.forEach(o -> errors.add(String.valueOf(o)));
        }
        return errors;
    }

    /** Campaign Category options (enabled). */
    public List<String> getCategoryOptions() {
        List<String> options = optionTexts(openDropdown(CampaignPageLocators.CATEGORY_SELECT));
        closeDropdown(CampaignPageLocators.CATEGORY_SELECT);
        return options;
    }

    public void selectCategory(String category) {
        selectOption(CampaignPageLocators.CATEGORY_SELECT, category);
    }

    public String getSelectedCategory() {
        return selectedValue(CampaignPageLocators.CATEGORY_SELECT);
    }

    public boolean isAssistantsDropdownEnabled() {
        WebElement select = wait.until(ExpectedConditions.presenceOfElementLocated(CampaignPageLocators.ASSISTANTS_SELECT));
        return !Objects.toString(select.getAttribute("class"), "").contains("ng-select-disabled");
    }

    /**
     * Assistants offered for the selected category. The panel shows a single disabled "No Items Found" option
     * when the category has none - that is returned as an empty list.
     */
    @SuppressWarnings("unchecked")
    public List<String> getAssistantOptions() {
        if (!isAssistantsDropdownEnabled()) {
            return List.of();
        }
        WebElement select = driver.findElement(CampaignPageLocators.ASSISTANTS_SELECT);
        jsScrollIntoView(select);
        new Actions(driver).moveToElement(select).click().perform();
        // Options are re-rendered while the category's assistants load: two equal reads in a row, and an empty
        // list ("No Items Found" also shows briefly before they arrive) must hold for a few seconds
        final List<String>[] last = new List[] { null };
        final long[] emptySince = { 0 };
        List<String> enabled;
        try {
            enabled = new WebDriverWait(driver, Duration.ofSeconds(20)).pollingEvery(Duration.ofMillis(700)).until(d -> {
                List<String> now = readEnabledOptions();
                boolean same = now != null && now.equals(last[0]);
                last[0] = now;
                if (now == null || !now.isEmpty()) {
                    emptySince[0] = 0;
                    return same ? now : null;
                }
                if (emptySince[0] == 0) {
                    emptySince[0] = System.currentTimeMillis();
                }
                return System.currentTimeMillis() - emptySince[0] >= 5000 ? now : null;
            });
        } catch (TimeoutException e) {
            enabled = last[0] != null ? last[0] : List.of();
        }
        closeDropdown(CampaignPageLocators.ASSISTANTS_SELECT);
        return enabled;
    }

    /** Enabled options of the open panel (without "No Items Found"); null while the panel shows no option. */
    @SuppressWarnings("unchecked")
    private List<String> readEnabledOptions() {
        Object result = js().executeScript(
                "var opts = [...document.querySelectorAll('ng-dropdown-panel .ng-option')].filter(o => o.offsetParent);"
                        + "if (opts.length === 0) return null;"
                        + "return opts.filter(o => !o.classList.contains('ng-option-disabled'))"
                        + ".map(o => o.innerText.replace(/\\s+/g, ' ').trim())"
                        + ".filter(t => t && t.toLowerCase() !== 'no items found');");
        return result == null ? null : new ArrayList<>((List<String>) result);
    }

    public void selectAssistant(String optionText) {
        selectOption(CampaignPageLocators.ASSISTANTS_SELECT, optionText);
        closeDropdown(CampaignPageLocators.ASSISTANTS_SELECT);
    }

    /** Selected assistant, e.g. "testassistant001 - Jio" ("" when none). */
    public String getSelectedAssistant() {
        return selectedValue(CampaignPageLocators.ASSISTANTS_SELECT);
    }

    // ==================== Contacts import ====================

    /**
     * Import Contacts -> file -> confirmation (Proceed) -> Preview: returns the column names the Preview offers
     * for the mobile number. The Preview stays open until {@link #selectMobileColumnAndClose(String)}.
     */
    public List<String> importContacts(File csv) {
        WebElement button = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.IMPORT_CONTACTS_BUTTON));
        jsScrollIntoView(button);
        button.click();
        wait.until(ExpectedConditions.presenceOfElementLocated(CampaignPageLocators.CONTACTS_FILE_INPUT))
                .sendKeys(csv.getAbsolutePath());
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).until(
                    ExpectedConditions.elementToBeClickable(CampaignPageLocators.MODAL_PROCEED_BUTTON)).click();
        } catch (TimeoutException e) {
            // No confirmation asked for this upload
        }
        List<String> columns = optionTexts(openDropdown(CampaignPageLocators.PREVIEW_HEADER_SELECT));
        closeDropdown(CampaignPageLocators.PREVIEW_HEADER_SELECT);
        return columns;
    }

    /**
     * Picks the mobile number column in the Preview and closes it.
     *
     * @return the error toast shown for the column (e.g. "Invalid Header"), or "" when it was accepted
     */
    public String selectMobileColumnAndClose(String column) {
        selectOption(CampaignPageLocators.PREVIEW_HEADER_SELECT, column);
        closeDropdown(CampaignPageLocators.PREVIEW_HEADER_SELECT);
        // An invalid column shows an error toast and keeps Close disabled
        String error = "";
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(300)).until(d ->
                    !visible(CampaignPageLocators.ERROR_TOASTS).isEmpty()
                            || visible(CampaignPageLocators.PREVIEW_CLOSE_BUTTON).stream().anyMatch(WebElement::isEnabled));
        } catch (TimeoutException e) {
            // reported below
        }
        List<WebElement> errors = visible(CampaignPageLocators.ERROR_TOASTS);
        if (!errors.isEmpty()) {
            error = innerText(errors.get(0));
        }
        List<WebElement> close = visible(CampaignPageLocators.PREVIEW_CLOSE_BUTTON);
        if (!close.isEmpty() && close.get(0).isEnabled()) {
            close.get(0).click();
            wait.until(d -> visible(CampaignPageLocators.MODALS).isEmpty());
        }
        return error;
    }

    /** Closes any open modal (Escape, then a Close / Cancel button) - used after a rejected import. */
    public void closeOpenModals() {
        for (int i = 0; i < 3 && !visible(CampaignPageLocators.MODALS).isEmpty(); i++) {
            new Actions(driver).sendKeys(Keys.ESCAPE).perform();
            pause(400);
            for (WebElement b : visible(By.xpath("//ngb-modal-window//button[normalize-space()='Cancel' or normalize-space()='Close']"))) {
                if (b.isEnabled()) {
                    jsClick(b);
                    break;
                }
            }
        }
    }

    /** Upload summary in the form ("" / -1 for what is not shown). */
    @SuppressWarnings("unchecked")
    public UploadSummary getUploadSummary() {
        Object result = js().executeScript(
                "var t = s => { var e = document.querySelector(s); return e ? e.innerText.replace(/\\s+/g, ' ').trim() : ''; };"
                        + "var stats = {}; document.querySelectorAll('app-file-count-summary .stat-box').forEach(b => {"
                        + "  var l = b.querySelector('.stat-label'), v = b.querySelector('.stat-value');"
                        + "  if (l && v) stats[l.textContent.replace(/\\s+/g, ' ').trim().toLowerCase()] = v.textContent.trim(); });"
                        + "var stat = k => { var key = Object.keys(stats).find(s => s.includes(k)); return key ? stats[key] : ''; };"
                        + "return [t('.uploaded-file-container.file-name'), t('.selected-column-value'),"
                        + "  t('app-file-count-summary .final-number'), stat('total'), stat('duplicate'), stat('invalid')];");
        List<Object> v = (List<Object>) result;
        return new UploadSummary(str(v.get(0)), str(v.get(1)), number(v.get(2)), number(v.get(3)), number(v.get(4)),
                number(v.get(5)));
    }

    // ==================== Template ====================

    public boolean isChooseTemplateEnabled() {
        List<WebElement> button = visible(CampaignPageLocators.CHOOSE_TEMPLATE_BUTTON);
        return !button.isEmpty() && button.get(0).isEnabled();
    }

    /** Choose Template -> side drawer; returns the templates it lists (name and type, e.g. PLAIN_TEXT). */
    @SuppressWarnings("unchecked")
    public List<DrawerTemplate> openTemplateDrawer() {
        WebElement button = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.CHOOSE_TEMPLATE_BUTTON));
        jsScrollIntoView(button);
        button.click();
        wait.until(ExpectedConditions.presenceOfElementLocated(CampaignPageLocators.OPEN_TEMPLATE_DRAWER));
        // The drawer table loads after it slides in: two equal reads in a row
        final List<DrawerTemplate>[] last = new List[] { null };
        try {
            return new WebDriverWait(driver, Duration.ofSeconds(15)).pollingEvery(Duration.ofMillis(600)).until(d -> {
                List<DrawerTemplate> now = readDrawerTemplates();
                boolean same = now.equals(last[0]);
                last[0] = now;
                return same ? now : null;
            });
        } catch (TimeoutException e) {
            return last[0] != null ? last[0] : List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private List<DrawerTemplate> readDrawerTemplates() {
        Object result = js().executeScript(
                "return [...document.querySelectorAll('div.side-drawer.open table tbody tr')]"
                        + ".map(tr => [...tr.cells].map(c => c.innerText.replace(/\\s+/g, ' ').trim()))"
                        + ".filter(c => c.length >= 2 && c[0]);");
        List<DrawerTemplate> templates = new ArrayList<>();
        if (result != null) {
            for (Object row : (List<Object>) result) {
                List<Object> cells = (List<Object>) row;
                templates.add(new DrawerTemplate(str(cells.get(0)), str(cells.get(1))));
            }
        }
        return templates;
    }

    /** Clicks the template's row in the open drawer and waits for it to be set in the form. */
    public void chooseTemplate(String name) {
        WebElement cell = wait.until(d -> d.findElements(By.cssSelector("div.side-drawer.open table tbody tr td")).stream()
                .filter(td -> innerText(td).equals(name)).findFirst().orElse(null));
        jsClick(cell);
        wait.until(d -> name.equals(getSelectedTemplateName()));
        if (!present(CampaignPageLocators.OPEN_TEMPLATE_DRAWER).isEmpty()) {
            closeTemplateDrawer();
        }
    }

    public void closeTemplateDrawer() {
        List<WebElement> close = present(CampaignPageLocators.TEMPLATE_DRAWER_CLOSE);
        if (!close.isEmpty()) {
            jsClick(close.get(0));
        }
        try {
            new WebDriverWait(driver, Duration.ofSeconds(5)).until(
                    d -> present(CampaignPageLocators.OPEN_TEMPLATE_DRAWER).isEmpty());
        } catch (TimeoutException e) {
            // A drawer left open does not cover the form fields used next
        }
    }

    public String getSelectedTemplateName() {
        List<WebElement> input = driver.findElements(CampaignPageLocators.TEMPLATE_NAME_INPUT);
        if (input.isEmpty()) {
            return "";
        }
        Object value = js().executeScript("return arguments[0].value;", input.get(0));
        return value == null ? "" : value.toString().trim();
    }

    // ==================== Variables ====================

    public int getVariableCount() {
        return driver.findElements(CampaignPageLocators.VARIABLE_ROWS).size();
    }

    /** Sheet columns offered for the n-th (1-based) variable. */
    public List<String> getVariableSheetOptions(int index) {
        By select = variableSelect(index);
        List<String> options = optionTexts(openDropdown(select));
        closeDropdown(select);
        return options;
    }

    public void selectVariableSheetColumn(int index, String column) {
        By select = variableSelect(index);
        selectOption(select, column);
        closeDropdown(select);
    }

    /** Types a static text for the n-th variable (used when the sheet offers no column). */
    public void setVariableStaticText(int index, String text) {
        type(By.xpath("(//div[contains(@class,'variable-input-group')])[" + index
                + "]//input[@formcontrolname='static_value']"), text);
    }

    /** Value of the n-th variable: its sheet column, else its static text ("" when not mapped). */
    public String getVariableValue(int index) {
        WebElement row = driver.findElements(CampaignPageLocators.VARIABLE_ROWS).get(index - 1);
        List<WebElement> labels = row.findElements(By.cssSelector("ng-select .ng-value-label"));
        if (!labels.isEmpty() && !innerText(labels.get(0)).isEmpty()) {
            return innerText(labels.get(0));
        }
        List<WebElement> stat = row.findElements(CampaignPageLocators.VARIABLE_STATIC_INPUT);
        if (!stat.isEmpty()) {
            Object value = js().executeScript("return arguments[0].value;", stat.get(0));
            return value == null ? "" : value.toString().trim();
        }
        return "";
    }

    private By variableSelect(int index) {
        return By.xpath("(//div[contains(@class,'variable-input-group')])[" + index + "]//ng-select[@formcontrolname='value']");
    }

    // ==================== Toggles ====================

    public boolean isToggleOn(String formControlName) {
        List<WebElement> button = driver.findElements(CampaignPageLocators.toggleButton(formControlName));
        return !button.isEmpty() && "true".equals(button.get(0).getAttribute("aria-checked"));
    }

    public boolean isToggleEnabled(String formControlName) {
        List<WebElement> button = driver.findElements(CampaignPageLocators.toggleButton(formControlName));
        return !button.isEmpty() && button.get(0).isEnabled();
    }

    /**
     * Switches "Check RCS Capability" on and accepts the "Enable Capability Check?" dialog (billing note).
     *
     * @return the dialog text ("" when none was shown or the toggle was already on)
     */
    public String enableCapabilityCheck() {
        if (isToggleOn(CampaignPageLocators.TOGGLE_CAPABILITY_CHECK)) {
            return "";
        }
        WebElement toggle = wait.until(ExpectedConditions.elementToBeClickable(
                CampaignPageLocators.toggleButton(CampaignPageLocators.TOGGLE_CAPABILITY_CHECK)));
        jsScrollIntoView(toggle);
        toggle.click();
        String dialog = "";
        try {
            WebElement confirm = new WebDriverWait(driver, Duration.ofSeconds(8)).until(
                    ExpectedConditions.elementToBeClickable(CampaignPageLocators.CAPABILITY_CONFIRM_BUTTON));
            List<WebElement> modal = visible(CampaignPageLocators.MODALS);
            dialog = modal.isEmpty() ? "" : innerText(modal.get(0));
            confirm.click();
            wait.until(d -> visible(CampaignPageLocators.MODALS).isEmpty());
        } catch (TimeoutException e) {
            // Switched on without a dialog
        }
        wait.until(d -> isToggleOn(CampaignPageLocators.TOGGLE_CAPABILITY_CHECK));
        return dialog;
    }

    // ==================== Save Draft / Send ====================

    public boolean isSendEnabled() {
        WebElement send = wait.until(ExpectedConditions.presenceOfElementLocated(CampaignPageLocators.SEND_BUTTON));
        return send.isEnabled();
    }

    public boolean isSaveDraftEnabled() {
        WebElement save = wait.until(ExpectedConditions.presenceOfElementLocated(CampaignPageLocators.SAVE_DRAFT_BUTTON));
        return save.isEnabled();
    }

    /** Save Draft; waits for the campaign list (success) or an error toast. */
    public ActionResult saveDraft() {
        WebElement save = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.SAVE_DRAFT_BUTTON));
        jsScrollIntoView(save);
        save.click();
        return waitForListOrError();
    }

    /**
     * Send; accepts a confirmation dialog if one appears, then waits for the campaign list (success) or an
     * error toast.
     *
     * @return the result, with the confirmation dialog text (if any) prefixed to the message
     */
    public ActionResult send() {
        WebElement send = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.SEND_BUTTON));
        jsScrollIntoView(send);
        send.click();
        String confirmation = "";
        try {
            WebElement confirm = new WebDriverWait(driver, Duration.ofSeconds(4)).pollingEvery(Duration.ofMillis(300))
                    .until(d -> visible(CampaignPageLocators.MODAL_CONFIRM_BUTTONS).stream().findFirst().orElse(null));
            List<WebElement> modal = visible(CampaignPageLocators.MODALS);
            confirmation = modal.isEmpty() ? "" : "[confirmation: " + innerText(modal.get(0)) + "] ";
            confirm.click();
        } catch (TimeoutException e) {
            // No confirmation dialog (the usual case)
        }
        ActionResult result = waitForListOrError();
        return new ActionResult(result.success(), confirmation + result.message());
    }

    private ActionResult waitForListOrError() {
        final String[] toast = { "" };
        new WebDriverWait(driver, SUBMIT_TIMEOUT).pollingEvery(Duration.ofMillis(400)).until(d -> {
            for (WebElement t : visible(CampaignPageLocators.TOASTS)) {
                String text = innerText(t);
                if (!text.isEmpty()) {
                    toast[0] = text;
                }
            }
            return isOnCampaignList() || !visible(CampaignPageLocators.ERROR_TOASTS).isEmpty();
        });
        if (isOnCampaignList()) {
            waitForListSettled();
            return new ActionResult(true, toast[0]);
        }
        return new ActionResult(false, innerText(visible(CampaignPageLocators.ERROR_TOASTS).get(0)));
    }

    public void clickCancel() {
        WebElement cancel = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.CANCEL_BUTTON));
        jsScrollIntoView(cancel);
        cancel.click();
    }

    // ==================== View (Campaign Overview) ====================

    public void waitForViewPage() {
        wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.VIEW_PAGE_HEADER));
    }

    /** Labelled values of the overview (Campaign ID, Campaign Name, Category, ...), once they are filled in. */
    @SuppressWarnings("unchecked")
    public Map<String, String> getViewInfo() {
        final Map<String, String>[] info = new Map[] { Map.of() };
        try {
            new WebDriverWait(driver, Duration.ofSeconds(20)).pollingEvery(Duration.ofMillis(500)).until(d -> {
                info[0] = readLabelled("div.info-field", ".info-label", ".info-value");
                return !info[0].getOrDefault("Campaign Name", "").isEmpty();
            });
        } catch (TimeoutException e) {
            // Return what is shown
        }
        return info[0];
    }

    /** Analytics cards of the overview (Submitted, Rejected, Delivered, ...) as label -> number text. */
    @SuppressWarnings("unchecked")
    public Map<String, String> getViewAnalytics() {
        final Map<String, String>[] stats = new Map[] { Map.of() };
        try {
            new WebDriverWait(driver, Duration.ofSeconds(20)).pollingEvery(Duration.ofMillis(500)).until(d -> {
                stats[0] = readLabelled("app-analytics-card .stats_item", "p[title]", "h6");
                return stats[0].containsKey("Submitted");
            });
        } catch (TimeoutException e) {
            // Return what is shown
        }
        return stats[0];
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> readLabelled(String item, String label, String value) {
        Object result = js().executeScript(
                "return [...document.querySelectorAll(arguments[0])].map(f => {"
                        + "  var l = f.querySelector(arguments[1]), v = f.querySelector(arguments[2]);"
                        // textContent: the labels are upper-cased by CSS, innerText would return "CAMPAIGN NAME"
                        + "  return [l ? l.textContent.replace(/\\s+/g, ' ').trim() : '', v ? v.innerText.replace(/\\s+/g, ' ').trim() : '']; });",
                item, label, value);
        Map<String, String> values = new LinkedHashMap<>();
        if (result != null) {
            for (Object pair : (List<Object>) result) {
                List<Object> p = (List<Object>) pair;
                if (!str(p.get(0)).isEmpty()) {
                    values.put(str(p.get(0)), str(p.get(1)));
                }
            }
        }
        return values;
    }

    public void clickExportCampaignReport() {
        WebElement export = wait.until(ExpectedConditions.elementToBeClickable(CampaignPageLocators.EXPORT_REPORT_BUTTON));
        jsScrollIntoView(export);
        export.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.REPORT_PAGE_HEADER));
    }

    // ==================== Create New Report ====================

    public String getReportHeaderText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(CampaignPageLocators.REPORT_PAGE_HEADER))
                .getText().trim();
    }

    /** Values of the report form: report name, date range, report type, category, operator, campaign chips. */
    public Map<String, String> getReportFormValues() {
        // Prefilled values arrive after the page shows
        try {
            new WebDriverWait(driver, Duration.ofSeconds(15)).pollingEvery(Duration.ofMillis(500))
                    .until(d -> !selectedValue(CampaignPageLocators.reportSelect("report_type")).isEmpty()
                            && !visible(CampaignPageLocators.REPORT_CAMPAIGN_CHIPS).isEmpty());
        } catch (TimeoutException e) {
            // Return what is shown
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("Report Name", fieldValue(CampaignPageLocators.REPORT_NAME_INPUT));
        values.put("Date Range", getDateRangeText());
        values.put("Report Type", selectedValue(CampaignPageLocators.reportSelect("report_type")));
        values.put("Category", selectedValue(CampaignPageLocators.reportSelect("category")));
        values.put("Operator", selectedValue(CampaignPageLocators.reportSelect("bsp_name")));
        values.put("Campaign List", String.join(", ", visible(CampaignPageLocators.REPORT_CAMPAIGN_CHIPS).stream()
                .map(this::innerText).toList()));
        return values;
    }

    public String getCurrentUrl() {
        return driver.getCurrentUrl();
    }

    // ==================== Helpers ====================

    private void selectOption(By ngSelect, String text) {
        openDropdown(ngSelect);
        WebElement option = wait.until(d -> visible(CampaignPageLocators.OPEN_DROPDOWN_OPTIONS).stream()
                .filter(o -> innerText(o).equalsIgnoreCase(text)).findFirst().orElse(null));
        option.click();
    }

    /**
     * Opens an ng-select and returns its enabled options. A mouse click does not always open it (seen in the
     * Filters popup in a visible browser), so it falls back to a mousedown on the control, then the keyboard.
     */
    private List<WebElement> openDropdown(By ngSelect) {
        WebElement select = wait.until(ExpectedConditions.visibilityOfElementLocated(ngSelect));
        jsScrollIntoView(select);
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                switch (attempt) {
                    case 1 -> new Actions(driver).moveToElement(select).click().perform();
                    case 2 -> js().executeScript("arguments[0].querySelector('.ng-select-container')"
                            + ".dispatchEvent(new MouseEvent('mousedown', {bubbles: true}));", select);
                    default -> select.findElement(By.cssSelector("input")).sendKeys(Keys.ARROW_DOWN);
                }
            } catch (WebDriverException e) {
                // try the next way of opening it
            }
            try {
                return new WebDriverWait(driver, Duration.ofSeconds(attempt == 3 ? 10 : 3)).until(d -> {
                    List<WebElement> options = visible(CampaignPageLocators.OPEN_DROPDOWN_OPTIONS);
                    return options.isEmpty() ? null : options;
                });
            } catch (TimeoutException e) {
                if (attempt == 3) {
                    throw e;
                }
            }
        }
        throw new IllegalStateException("unreachable");
    }

    /** Closes the ng-select panel if it is still open (Escape in its input). */
    private void closeDropdown(By ngSelect) {
        if (visible(CampaignPageLocators.OPEN_DROPDOWN_ALL_OPTIONS).isEmpty()) {
            return;
        }
        List<WebElement> inputs = driver.findElement(ngSelect).findElements(By.cssSelector("input"));
        try {
            if (!inputs.isEmpty()) {
                inputs.get(0).sendKeys(Keys.ESCAPE);
            }
            new WebDriverWait(driver, Duration.ofSeconds(3)).until(
                    d -> visible(CampaignPageLocators.OPEN_DROPDOWN_ALL_OPTIONS).isEmpty());
        } catch (WebDriverException e) {
            // Timeout or a detached input: close it by clicking elsewhere
            js().executeScript("document.body.click();");
        }
    }

    private String selectedValue(By ngSelect) {
        List<WebElement> select = driver.findElements(ngSelect);
        if (select.isEmpty()) {
            return "";
        }
        // Some selects (e.g. Assistants) render the value with a custom template, without .ng-value-label:
        // read .ng-value then, without its "×" remove icon
        Object text = js().executeScript(
                "var l = arguments[0].querySelector('.ng-value-label');"
                        + "if (l && l.innerText.trim()) return l.innerText;"
                        + "var v = arguments[0].querySelector('.ng-value'); if (!v) return '';"
                        + "var c = v.cloneNode(true); c.querySelectorAll('.ng-value-icon').forEach(i => i.remove());"
                        + "return c.textContent;", select.get(0));
        return text == null ? "" : text.toString().replaceAll("\\s+", " ").replaceFirst("^[×]\\s*", "").trim();
    }

    private List<String> optionTexts(List<WebElement> options) {
        List<String> texts = new ArrayList<>();
        for (WebElement option : options) {
            texts.add(innerText(option));
        }
        return texts;
    }

    private void type(By field, String value) {
        WebElement input = wait.until(d -> visible(field).stream().findFirst().orElse(null));
        jsScrollIntoView(input);
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(value);
    }

    private String fieldValue(By field) {
        List<WebElement> element = driver.findElements(field);
        if (element.isEmpty()) {
            return "";
        }
        Object value = js().executeScript("return arguments[0].value;", element.get(0));
        return value == null ? "" : value.toString();
    }

    // innerText: rendered text only, whitespace collapsed
    private String innerText(WebElement element) {
        Object text = js().executeScript("return arguments[0].innerText;", element);
        return text == null ? "" : text.toString().replaceAll("\\s+", " ").trim();
    }

    private String textContent(WebElement element) {
        Object text = js().executeScript("return arguments[0].textContent;", element);
        return text == null ? "" : text.toString().replaceAll("\\s+", " ").trim();
    }

    private static String str(Object value) {
        return value == null ? "" : value.toString().replaceAll("\\s+", " ").trim();
    }

    private static int number(Object value) {
        String digits = str(value).replaceAll("[^0-9]", "");
        return digits.isEmpty() ? -1 : Integer.parseInt(digits);
    }

    // Presence checks without the driver's implicit wait (2s for every absent element otherwise)
    private List<WebElement> visible(By locator) {
        Duration implicit = driver.manage().timeouts().getImplicitWaitTimeout();
        driver.manage().timeouts().implicitlyWait(Duration.ZERO);
        try {
            return driver.findElements(locator).stream().filter(WebElement::isDisplayed).toList();
        } catch (StaleElementReferenceException e) {
            return List.of();
        } finally {
            driver.manage().timeouts().implicitlyWait(implicit);
        }
    }

    // Elements in the DOM (displayed or not), without the implicit wait
    private List<WebElement> present(By locator) {
        Duration implicit = driver.manage().timeouts().getImplicitWaitTimeout();
        driver.manage().timeouts().implicitlyWait(Duration.ZERO);
        try {
            return driver.findElements(locator);
        } finally {
            driver.manage().timeouts().implicitlyWait(implicit);
        }
    }

    private void jsScrollIntoView(WebElement element) {
        js().executeScript("arguments[0].scrollIntoView({block:'center', inline:'nearest'});", element);
    }

    private void jsClick(WebElement element) {
        js().executeScript("arguments[0].click();", element);
    }

    private JavascriptExecutor js() {
        return (JavascriptExecutor) driver;
    }

    // Short settle pause before the list polling starts (the reload begins asynchronously after an action)
    private void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
