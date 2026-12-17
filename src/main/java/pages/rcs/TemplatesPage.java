package pages.rcs;

import locators.rcs.TemplatesPageLocators;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.io.File;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Page object for the RCS portal Templates module: template list (search, filters, date range, row menu,
 * delete), View Details page and the "New Message Template" form (Plain Text, Rich Text, Rich Card).
 * Used by RCSTemplateFlowTest through RCSTemplateTestHelper.
 */
public class TemplatesPage {

    private static final String IMAGE_DIR = "src/main/resources/image/";
    private static final Duration SUBMIT_TIMEOUT = Duration.ofSeconds(60);

    /** "Created On" in the list, e.g. "17/12/2026, 10:58:51 am" (lowercase am/pm). */
    public static final DateTimeFormatter CREATED_ON_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("dd/MM/yyyy, hh:mm:ss a").toFormatter(Locale.ENGLISH);
    /** Each side of the date range input, e.g. "December 11, 2026". */
    public static final DateTimeFormatter DATE_RANGE_FORMAT = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("MMMM d, yyyy").toFormatter(Locale.ENGLISH);
    /** aria-label of a day in the ngb date picker, e.g. "Thursday, December 24, 2026". */
    private static final DateTimeFormatter DAY_ARIA_LABEL = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH);

    /** One row of the template list, as displayed. */
    public record TemplateRow(String name, String assistant, String status, String category, String operator,
            String type, String createdOn) {
    }

    /** Outcome of a form submit: the confirmation dialog, or the error toast text. */
    public record SubmitResult(boolean success, String message) {
    }

    private final WebDriver driver;
    private final WebDriverWait wait;
    private final Duration listTimeout;

    public TemplatesPage(WebDriver driver) {
        this.driver = driver;
        int timeout = base.DriverFactory.isHeadlessModeEnabled() ? 45 : 30;
        this.listTimeout = Duration.ofSeconds(timeout);
        this.wait = new WebDriverWait(driver, listTimeout);
        // Angular re-renders lists and dropdown options while they load
        this.wait.ignoring(StaleElementReferenceException.class);
    }

    // ==================== Navigation ====================

    /**
     * Opens Templates from the RCS portal side menu (or its route when the menu cannot be clicked), waits for the
     * list and returns its URL.
     */
    public String navigateToTemplates() {
        try {
            WebElement menu = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.TEMPLATES_MENU));
            jsScrollIntoView(menu);
            menu.click();
        } catch (TimeoutException | ElementClickInterceptedException e) {
            // Route: /rcs/cst/<service id>/templates - same base as the current portal page
            String url = driver.getCurrentUrl().split("\\?")[0];
            int cst = url.indexOf("/cst/");
            if (cst < 0) {
                throw e;
            }
            int end = url.indexOf('/', cst + 5);
            driver.get((end > 0 ? url.substring(0, end) : url) + "/templates");
        }
        waitForTemplateList();
        return driver.getCurrentUrl().split("\\?")[0];
    }

    /** Reloads the template list from its URL (drops any open form, search or filter). */
    public void openTemplateList(String listUrl) {
        driver.get(listUrl);
        try {
            // A "leave page?" prompt when a half-filled form is left
            driver.switchTo().alert().accept();
        } catch (org.openqa.selenium.NoAlertPresentException e) {
            // none
        }
        waitForTemplateList();
    }

    /** Waits for the "Templates" header and for the list (rows or "No Results Found") to settle. */
    public void waitForTemplateList() {
        wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.LIST_PAGE_HEADER));
        waitForListSettled();
    }

    public boolean isOnTemplateList() {
        return !visible(TemplatesPageLocators.LIST_PAGE_HEADER).isEmpty();
    }

    public String getListHeaderText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.LIST_PAGE_HEADER))
                .getText().trim();
    }

    /**
     * The list reloads after each search / filter / refresh, showing a skeleton and sometimes a transient
     * "No Results Found". Waits until it shows rows or the empty message and stays unchanged for ~1.5s.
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

    // "rows|first row text|no-results shown", read in one script call (no implicit wait on absent elements)
    private String listState() {
        Object state = js().executeScript(
                "var rows = document.querySelectorAll('mat-row');"
                        + "var none = [...document.querySelectorAll('h3')].some(h => h.offsetParent && h.innerText.trim() === 'No Results Found');"
                        + "return rows.length + '|' + (rows.length ? rows[0].innerText.replace(/\\s+/g, ' ').trim() : '') + '|' + none;");
        return state == null ? "" : state.toString();
    }

    public boolean isNoResultsDisplayed() {
        return listState().endsWith("|true");
    }

    // ==================== List data ====================

    /** Header texts in display order (read from the DOM, so columns scrolled out of view are included). */
    public List<String> getTableHeaders() {
        wait.until(ExpectedConditions.presenceOfElementLocated(TemplatesPageLocators.TABLE_HEADER_CELLS));
        List<String> headers = new ArrayList<>();
        for (WebElement th : driver.findElements(TemplatesPageLocators.TABLE_HEADER_CELLS)) {
            String text = textContent(th);
            if (!text.isEmpty()) {
                headers.add(text);
            }
        }
        return headers;
    }

    public int getRowCount() {
        return driver.findElements(TemplatesPageLocators.TABLE_ROWS).size();
    }

    /** All rows currently listed. */
    public List<TemplateRow> getRows() {
        List<TemplateRow> rows = new ArrayList<>();
        for (WebElement row : driver.findElements(TemplatesPageLocators.TABLE_ROWS)) {
            rows.add(new TemplateRow(
                    cellText(row, TemplatesPageLocators.COL_NAME),
                    cellText(row, TemplatesPageLocators.COL_ASSISTANT),
                    cellText(row, TemplatesPageLocators.COL_STATUS),
                    cellText(row, TemplatesPageLocators.COL_CATEGORY),
                    cellText(row, TemplatesPageLocators.COL_OPERATOR),
                    cellText(row, TemplatesPageLocators.COL_TYPE),
                    cellText(row, TemplatesPageLocators.COL_CREATED_ON)));
        }
        return rows;
    }

    /** Values of one column for every listed row. */
    public List<String> getColumnValues(String columnId) {
        List<String> values = new ArrayList<>();
        for (WebElement cell : driver.findElements(TemplatesPageLocators.columnCells(columnId))) {
            values.add(innerText(cell));
        }
        return values;
    }

    /** Listed row whose template name equals {@code name} (ignoring case), or null. */
    public TemplateRow findRow(String name) {
        return getRows().stream().filter(r -> r.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    private WebElement findRowElement(String name) {
        for (WebElement row : driver.findElements(TemplatesPageLocators.TABLE_ROWS)) {
            if (cellText(row, TemplatesPageLocators.COL_NAME).equalsIgnoreCase(name)) {
                return row;
            }
        }
        return null;
    }

    private String cellText(WebElement row, String columnId) {
        List<WebElement> cells = row.findElements(TemplatesPageLocators.cell(columnId));
        return cells.isEmpty() ? "" : innerText(cells.get(0));
    }

    /** Parses a list "Created On" value; null when it is not in the expected format. */
    public static LocalDateTime parseCreatedOn(String text) {
        try {
            return LocalDateTime.parse(text.replaceAll("\\s+", " ").trim(), CREATED_ON_FORMAT);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // ==================== Search ====================

    /** Types into the search box and waits for the list to reload. */
    public void search(String text) {
        WebElement box = wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.SEARCH_BOX));
        box.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        box.sendKeys(text);
        waitForListSettled();
        // The reload can be slow: if the settled list does not match yet, give it until every listed name
        // matches (or the empty message shows), then let it settle once more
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
        List<String> names = getColumnValues(TemplatesPageLocators.COL_NAME);
        return !names.isEmpty() && names.stream().allMatch(n -> n.toLowerCase().contains(text.toLowerCase()));
    }

    public String getSearchText() {
        Object value = js().executeScript("return arguments[0].value;",
                driver.findElement(TemplatesPageLocators.SEARCH_BOX));
        return value == null ? "" : value.toString();
    }

    /** Empties the search box (when it has text) and waits for the full list. */
    public void clearSearch() {
        if (getSearchText().isEmpty()) {
            return;
        }
        WebElement box = driver.findElement(TemplatesPageLocators.SEARCH_BOX);
        box.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        if (!getSearchText().isEmpty()) {
            js().executeScript("arguments[0].value=''; arguments[0].dispatchEvent(new Event('input',{bubbles:true}));", box);
        }
        waitForListSettled();
    }

    // ==================== Filters / refresh ====================

    public void openFiltersPanel() {
        if (visible(TemplatesPageLocators.FILTER_OPERATOR_SELECT).isEmpty()) {
            WebElement button = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.FILTERS_BUTTON));
            button.click();
            wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.FILTER_OPERATOR_SELECT));
        }
    }

    /** Operator Type options offered by the filter panel (enabled ones). */
    public List<String> getOperatorFilterOptions() {
        openFiltersPanel();
        List<String> options = optionTexts(openDropdown(TemplatesPageLocators.FILTER_OPERATOR_SELECT));
        closeDropdown(TemplatesPageLocators.FILTER_OPERATOR_SELECT);
        return options;
    }

    /** Selects the operator in the filter panel, clicks Apply and waits for the list. */
    public void applyOperatorFilter(String operator) {
        openFiltersPanel();
        openDropdown(TemplatesPageLocators.FILTER_OPERATOR_SELECT);
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.openDropdownOption(operator))).click();
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.FILTER_APPLY_BUTTON)).click();
        waitForListSettled();
    }

    /** Texts of the applied-filter chips, e.g. "Operator Type: Jio". */
    public List<String> getAppliedFilterChips() {
        List<String> chips = new ArrayList<>();
        for (WebElement chip : visible(TemplatesPageLocators.APPLIED_FILTER_CHIPS)) {
            chips.add(innerText(chip));
        }
        return chips;
    }

    /** Clicks Clear All when filters are applied and waits for the list. */
    public void clearAllFiltersIfApplied() {
        List<WebElement> clearAll = visible(TemplatesPageLocators.CLEAR_ALL_FILTERS);
        if (!clearAll.isEmpty()) {
            clearAll.get(0).click();
            waitForListSettled();
        }
    }

    public void clickRefresh() {
        WebElement refresh = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.REFRESH_BUTTON));
        jsScrollIntoView(refresh);
        refresh.click();
        waitForListSettled();
    }

    // ==================== Date range ====================

    /** Picks a preset range (e.g. "Last 7 Days") from the date range input and waits for the list. */
    public void selectDateRange(String option) {
        WebElement input = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.DATE_RANGE_INPUT));
        jsScrollIntoView(input);
        input.click();
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.dateRangeOption(option))).click();
        wait.until(d -> !getDateRangeText().isEmpty());
        waitForListSettled();
    }

    /** Text of the date range input, e.g. "December 11, 2026 - December 17, 2026" (empty when none). */
    public String getDateRangeText() {
        Object value = js().executeScript("return arguments[0].value;",
                driver.findElement(TemplatesPageLocators.DATE_RANGE_INPUT));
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

    // ==================== View Details ====================

    /** Clicks the eye icon of the template's row and waits for "Template Overview". */
    public void openTemplateView(String name) {
        WebElement row = Objects.requireNonNull(findRowElement(name), "Template not listed: " + name);
        WebElement view = row.findElement(TemplatesPageLocators.ROW_VIEW_BUTTON);
        jsScrollIntoView(view);
        jsClick(view);
        wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.VIEW_PAGE_HEADER));
    }

    /** Back arrow of the View page; waits for the list (an in-app route change, no page reload). */
    public void backFromTemplateView() {
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.VIEW_BACK_BUTTON)).click();
        waitForTemplateList();
    }

    public boolean isOnTemplateView() {
        return !visible(TemplatesPageLocators.VIEW_PAGE_HEADER).isEmpty();
    }

    /** Value shown under the given label on the View page ("" when the label is not shown). */
    public String getViewFieldValue(String label) {
        try {
            WebElement value = new WebDriverWait(driver, Duration.ofSeconds(15)).until(
                    ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.viewFieldValue(label)));
            new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> !innerText(value).isEmpty());
            return innerText(value);
        } catch (TimeoutException e) {
            return "";
        }
    }

    // ==================== Delete ====================

    /**
     * Row menu (three dots) -> Delete -> confirmation dialog -> Delete.
     *
     * @return the template name shown in the confirmation dialog
     */
    public String deleteTemplate(String name) {
        WebElement row = Objects.requireNonNull(findRowElement(name), "Template not listed: " + name);
        WebElement dots = row.findElement(TemplatesPageLocators.ROW_MENU_BUTTON);
        jsScrollIntoView(dots);
        dots.click();
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.OPEN_ROW_MENU_DELETE)).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.DELETE_MODAL));
        String shownName = driver.findElement(TemplatesPageLocators.DELETE_MODAL_TEMPLATE_NAME).getText()
                .replaceAll("[\"“”]", "").trim();
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.DELETE_MODAL_CONFIRM)).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(TemplatesPageLocators.DELETE_MODAL));
        waitForListSettled();
        return shownName;
    }

    // ==================== Create form - common fields ====================

    public void clickCreateTemplate() {
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.CREATE_TEMPLATE_BUTTON)).click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.CREATE_PAGE_HEADER));
    }

    public boolean isOnCreateTemplatePage() {
        return !visible(TemplatesPageLocators.CREATE_PAGE_HEADER).isEmpty();
    }

    public String getCreatePageHeaderText() {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.CREATE_PAGE_HEADER))
                .getText().trim();
    }

    /** Template Category options (enabled). */
    public List<String> getCategoryOptions() {
        List<String> options = optionTexts(openDropdown(TemplatesPageLocators.CATEGORY_SELECT));
        closeDropdown(TemplatesPageLocators.CATEGORY_SELECT);
        return options;
    }

    public void selectCategory(String category) {
        selectOption(TemplatesPageLocators.CATEGORY_SELECT, category);
    }

    public String getSelectedCategory() {
        return selectedValue(TemplatesPageLocators.CATEGORY_SELECT);
    }

    public boolean isAssistantsDropdownEnabled() {
        WebElement select = wait.until(ExpectedConditions.presenceOfElementLocated(TemplatesPageLocators.ASSISTANTS_SELECT));
        return !Objects.toString(select.getAttribute("class"), "").contains("ng-select-disabled");
    }

    /**
     * Assistants offered for the selected category. The panel shows a single disabled "No Items Found" option
     * when the category has none - that is returned as an empty list.
     */
    public List<String> getAssistantOptions() {
        if (!isAssistantsDropdownEnabled()) {
            return List.of();
        }
        WebElement select = driver.findElement(TemplatesPageLocators.ASSISTANTS_SELECT);
        jsScrollIntoView(select);
        new Actions(driver).moveToElement(select).click().perform();
        // The options are re-rendered while the category's assistants load: read them in one script call and
        // wait until two reads in a row agree
        // ("No Items Found" also shows briefly before they arrive, so an empty list must hold for a few seconds)
        final List<String>[] last = new List[] { null };
        final long[] emptySince = { 0 };
        List<String> enabled;
        try {
            enabled = new WebDriverWait(driver, Duration.ofSeconds(20)).pollingEvery(Duration.ofMillis(700)).until(d -> {
                List<String> now = readEnabledAssistantOptions();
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
        closeDropdown(TemplatesPageLocators.ASSISTANTS_SELECT);
        return enabled;
    }

    /** Enabled options of the open panel (without "No Items Found"); null while the panel shows no option. */
    @SuppressWarnings("unchecked")
    private List<String> readEnabledAssistantOptions() {
        Object result = js().executeScript(
                "var opts = [...document.querySelectorAll('ng-dropdown-panel .ng-option')].filter(o => o.offsetParent);"
                        + "if (opts.length === 0) return null;"
                        + "return opts.filter(o => !o.classList.contains('ng-option-disabled'))"
                        + ".map(o => o.innerText.replace(/\\s+/g, ' ').trim())"
                        + ".filter(t => t && t.toLowerCase() !== 'no items found');");
        return result == null ? null : new ArrayList<>((List<String>) result);
    }

    /** Selects the assistant option (multi-select; the panel is closed afterwards). */
    public void selectAssistant(String optionText) {
        openDropdown(TemplatesPageLocators.ASSISTANTS_SELECT);
        WebElement option = wait.until(d -> visible(TemplatesPageLocators.OPEN_DROPDOWN_OPTIONS).stream()
                .filter(o -> innerText(o).equalsIgnoreCase(optionText)).findFirst().orElse(null));
        option.click();
        closeDropdown(TemplatesPageLocators.ASSISTANTS_SELECT);
    }

    /** Labels of the selected assistants, e.g. "testassistant001 - Jio". */
    public List<String> getSelectedAssistants() {
        List<String> selected = new ArrayList<>();
        for (WebElement value : driver.findElements(TemplatesPageLocators.SELECTED_ASSISTANTS)) {
            // Each chip reads "× testassistant001 - Jio": drop the remove icon
            String text = innerText(value).replaceFirst("^[×xX]\\s+", "").trim();
            if (!text.isEmpty()) {
                selected.add(text);
            }
        }
        return selected;
    }

    public void enterTemplateName(String name) {
        type(TemplatesPageLocators.TEMPLATE_NAME_INPUT, name);
    }

    /** Empties the name field and moves focus away, so its "required" message shows. */
    public void clearTemplateName() {
        WebElement input = wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.TEMPLATE_NAME_INPUT));
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(Keys.TAB);
    }

    public String getTemplateNameValue() {
        return fieldValue(TemplatesPageLocators.TEMPLATE_NAME_INPUT);
    }

    /** Validation messages shown under the form fields (e.g. "Template name is required"). */
    public List<String> getVisibleFieldErrors() {
        List<String> errors = new ArrayList<>();
        for (WebElement error : visible(TemplatesPageLocators.VISIBLE_FIELD_ERRORS)) {
            String text = innerText(error);
            if (!text.isEmpty()) {
                errors.add(text);
            }
        }
        return errors;
    }

    /** Template Type options (enabled). */
    public List<String> getTemplateTypeOptions() {
        List<String> options = optionTexts(openDropdown(TemplatesPageLocators.TEMPLATE_TYPE_SELECT));
        closeDropdown(TemplatesPageLocators.TEMPLATE_TYPE_SELECT);
        return options;
    }

    public void selectTemplateType(String type) {
        selectOption(TemplatesPageLocators.TEMPLATE_TYPE_SELECT, type);
        pause(800); // the type-specific sections render after the choice
    }

    public String getSelectedTemplateType() {
        return selectedValue(TemplatesPageLocators.TEMPLATE_TYPE_SELECT);
    }

    public boolean isDisplayed(By locator) {
        return !visible(locator).isEmpty();
    }

    public boolean isSubmitEnabled() {
        WebElement submit = wait.until(ExpectedConditions.presenceOfElementLocated(TemplatesPageLocators.SUBMIT_BUTTON));
        return submit.isEnabled();
    }

    // ==================== Message content ====================

    public void enterMessage(String text) {
        type(TemplatesPageLocators.MESSAGE_TEXTAREA, text);
    }

    public String getMessageValue() {
        return fieldValue(TemplatesPageLocators.MESSAGE_TEXTAREA);
    }

    /** maxlength of the message box (160 for Plain Text, 2000 for Rich Text / Rich Card); -1 when not set. */
    public int getMessageMaxLength() {
        String max = driver.findElement(TemplatesPageLocators.MESSAGE_TEXTAREA).getAttribute("maxlength");
        return max == null ? -1 : Integer.parseInt(max.trim());
    }

    /** Clicks "Add Variable" of the message (inserts {{n}} and adds a variable-name row). */
    public void addMessageVariable() {
        int before = driver.findElements(TemplatesPageLocators.MESSAGE_VARIABLE_INPUTS).size();
        WebElement add = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.MESSAGE_ADD_VARIABLE));
        jsScrollIntoView(add);
        add.click();
        wait.until(d -> d.findElements(TemplatesPageLocators.MESSAGE_VARIABLE_INPUTS).size() > before);
    }

    public int getMessageVariableCount() {
        return visible(TemplatesPageLocators.MESSAGE_VARIABLE_INPUTS).size();
    }

    /** Fills the n-th (1-based) variable name of the message. */
    public void setMessageVariableName(int index, String name) {
        WebElement input = visible(TemplatesPageLocators.MESSAGE_VARIABLE_INPUTS).get(index - 1);
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(name);
    }

    // ==================== Buttons (Rich Text / Rich Card) ====================

    public int getButtonCardCount() {
        return driver.findElements(TemplatesPageLocators.BUTTON_CARDS).size();
    }

    public boolean isAddButtonEnabled() {
        List<WebElement> add = visible(TemplatesPageLocators.ADD_BUTTON);
        return !add.isEmpty() && add.get(0).isEnabled();
    }

    /** Clicks "Add Button" and waits for the new button card; returns its 1-based index. */
    public int addButton() {
        int before = getButtonCardCount();
        WebElement add = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.ADD_BUTTON));
        jsScrollIntoView(add);
        add.click();
        wait.until(d -> getButtonCardCount() > before);
        return before + 1;
    }

    /** Fixed "Select Button Type" value of a card ("Interactive" / "Non Interactive"). */
    public String getButtonCategory(int index) {
        return selectedValue(TemplatesPageLocators.buttonCardControl(index, "btn_preview"));
    }

    /** Options of the card's "Select Button" dropdown. */
    public List<String> getButtonTypeOptions(int index) {
        By select = TemplatesPageLocators.buttonCardControl(index, "btn_name");
        List<String> options = optionTexts(openDropdown(select));
        closeDropdown(select);
        return options;
    }

    public void selectButtonType(int index, String buttonType) {
        selectOption(TemplatesPageLocators.buttonCardControl(index, "btn_name"), buttonType);
        pause(500); // the type's own fields render after the choice
    }

    public String getSelectedButtonType(int index) {
        return selectedValue(TemplatesPageLocators.buttonCardControl(index, "btn_name"));
    }

    /**
     * formcontrolname of every field the card shows for its button type (excluding the two type dropdowns),
     * e.g. [btn_text, phone_number] for Dialer Action.
     */
    public List<String> getButtonFieldNames(int index) {
        WebElement card = driver.findElement(TemplatesPageLocators.buttonCard(index));
        List<String> names = new ArrayList<>();
        for (WebElement control : card.findElements(By.cssSelector("[formcontrolname]"))) {
            String name = control.getAttribute("formcontrolname");
            if (name == null || name.equals("btn_preview") || name.equals("btn_name") || names.contains(name)) {
                continue;
            }
            if (control.isDisplayed() || "app-date-time-picker".equalsIgnoreCase(control.getTagName())) {
                names.add(name);
            }
        }
        return names;
    }

    public void setButtonField(int index, String formControlName, String value) {
        type(TemplatesPageLocators.buttonCardControl(index, formControlName), value);
    }

    public String getButtonFieldValue(int index, String formControlName) {
        return fieldValue(TemplatesPageLocators.buttonCardControl(index, formControlName));
    }

    /** Picks the first offered option of an ng-select inside the card (e.g. webview_mode); returns it. */
    public String selectFirstButtonOption(int index, String formControlName) {
        By select = TemplatesPageLocators.buttonCardControl(index, formControlName);
        WebElement first = openDropdown(select).get(0);
        String text = innerText(first);
        first.click();
        return text;
    }

    /**
     * Sets a Calendar button date (start_time / end_time) with the date-time picker: month / year selects,
     * the day cell, then Confirm. Returns the value shown in the input.
     */
    public String pickButtonDate(int index, String formControlName, LocalDate date) {
        By input = TemplatesPageLocators.buttonCardDateInput(index, formControlName);
        WebElement field = wait.until(ExpectedConditions.elementToBeClickable(input));
        jsScrollIntoView(field);
        field.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(TemplatesPageLocators.OPEN_DATE_PICKER));
        new Select(driver.findElement(TemplatesPageLocators.DATE_PICKER_YEAR)).selectByValue(String.valueOf(date.getYear()));
        new Select(driver.findElement(TemplatesPageLocators.DATE_PICKER_MONTH)).selectByValue(String.valueOf(date.getMonthValue()));
        wait.until(ExpectedConditions.elementToBeClickable(
                TemplatesPageLocators.datePickerDay(date.format(DAY_ARIA_LABEL)))).click();
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.DATE_PICKER_CONFIRM)).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(TemplatesPageLocators.OPEN_DATE_PICKER));
        return fieldValue(input);
    }

    // ==================== Rich Card ====================

    /** Card Orientation options (enabled). */
    public List<String> getCardOrientationOptions() {
        List<String> options = optionTexts(openDropdown(TemplatesPageLocators.CARD_ORIENTATION_SELECT));
        closeDropdown(TemplatesPageLocators.CARD_ORIENTATION_SELECT);
        return options;
    }

    public void selectCardOrientation(String orientation) {
        selectOption(TemplatesPageLocators.CARD_ORIENTATION_SELECT, orientation);
    }

    public String getSelectedCardOrientation() {
        return selectedValue(TemplatesPageLocators.CARD_ORIENTATION_SELECT);
    }

    /** Card height options (enabled). */
    public List<String> getCardHeightOptions() {
        List<String> options = optionTexts(openDropdown(TemplatesPageLocators.CARD_HEIGHT_SELECT));
        closeDropdown(TemplatesPageLocators.CARD_HEIGHT_SELECT);
        return options;
    }

    public void selectCardHeight(String height) {
        selectOption(TemplatesPageLocators.CARD_HEIGHT_SELECT, height);
        pause(500); // Media URL renders after the height is chosen
    }

    public String getSelectedCardHeight() {
        return selectedValue(TemplatesPageLocators.CARD_HEIGHT_SELECT);
    }

    /**
     * Upload Media -> Upload (default option) -> file from src/main/resources/image -> "Confirm File Upload"
     * Proceed -> wait for the uploaded preview -> Save. Returns the Media URL shown in the form ("" if none).
     */
    public String uploadCardMedia(String fileName) {
        WebElement uploadButton = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.UPLOAD_MEDIA_BUTTON));
        jsScrollIntoView(uploadButton);
        uploadButton.click();
        wait.until(ExpectedConditions.presenceOfElementLocated(TemplatesPageLocators.MEDIA_FILE_INPUT));
        driver.findElement(TemplatesPageLocators.MEDIA_FILE_INPUT).sendKeys(new File(IMAGE_DIR + fileName).getAbsolutePath());
        try {
            new WebDriverWait(driver, Duration.ofSeconds(10)).until(ExpectedConditions.elementToBeClickable(
                    locators.rcs.AssistantsPageLocators.CONFIRM_UPLOAD_PROCEED_BUTTON)).click();
        } catch (TimeoutException e) {
            // No confirmation asked for this upload
        }
        // The upload runs after Proceed; Save before it finishes leaves the Media URL empty
        wait.until(ExpectedConditions.presenceOfElementLocated(TemplatesPageLocators.MEDIA_MODAL_PREVIEW));
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.MEDIA_MODAL_SAVE)).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(TemplatesPageLocators.MEDIA_MODAL_SAVE));
        return getCardMediaUrl();
    }

    public String getCardMediaUrl() {
        List<WebElement> value = driver.findElements(TemplatesPageLocators.MEDIA_URL_VALUE);
        return value.isEmpty() ? "" : innerText(value.get(0));
    }

    public void enterCardTitle(String title) {
        type(TemplatesPageLocators.CARD_TITLE_TEXTAREA, title);
    }

    public String getCardTitleValue() {
        return fieldValue(TemplatesPageLocators.CARD_TITLE_TEXTAREA);
    }

    // ==================== Submit ====================

    /**
     * Clicks Submit and waits (the request takes several seconds) for the "Template approval initiated
     * successfully!" dialog or an error toast.
     */
    public SubmitResult submit() {
        WebElement submit = wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.SUBMIT_BUTTON));
        jsScrollIntoView(submit);
        submit.click();
        new WebDriverWait(driver, SUBMIT_TIMEOUT).pollingEvery(Duration.ofMillis(500)).until(d ->
                !visible(TemplatesPageLocators.SUBMIT_CONFIRMATION_MODAL).isEmpty()
                        || !visible(TemplatesPageLocators.ERROR_TOASTS).isEmpty());
        if (!visible(TemplatesPageLocators.SUBMIT_CONFIRMATION_MODAL).isEmpty()) {
            return new SubmitResult(true,
                    innerText(driver.findElement(TemplatesPageLocators.SUBMIT_CONFIRMATION_MODAL)));
        }
        return new SubmitResult(false, innerText(visible(TemplatesPageLocators.ERROR_TOASTS).get(0)));
    }

    /** "Go to templates List" in the submit confirmation dialog; waits for the list. */
    public void goToTemplatesListFromConfirmation() {
        wait.until(ExpectedConditions.elementToBeClickable(TemplatesPageLocators.GO_TO_TEMPLATES_LIST)).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(TemplatesPageLocators.SUBMIT_CONFIRMATION_MODAL));
        waitForTemplateList();
    }

    /** Waits until no error toast is shown (they close by themselves after some seconds). */
    public void waitForErrorToastsToClose() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(20)).until(
                    ExpectedConditions.invisibilityOfElementLocated(TemplatesPageLocators.ERROR_TOASTS));
        } catch (TimeoutException e) {
            // A toast left open does not block the form
        }
    }

    // ==================== Helpers ====================

    private void selectOption(By ngSelect, String text) {
        openDropdown(ngSelect);
        WebElement option = wait.until(d -> visible(TemplatesPageLocators.OPEN_DROPDOWN_OPTIONS).stream()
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
                    default -> {
                        WebElement input = select.findElement(By.cssSelector("input"));
                        input.sendKeys(Keys.ARROW_DOWN);
                    }
                }
            } catch (org.openqa.selenium.WebDriverException e) {
                // try the next way of opening it
            }
            try {
                return new WebDriverWait(driver, Duration.ofSeconds(attempt == 3 ? 10 : 3)).until(d -> {
                    List<WebElement> options = visible(TemplatesPageLocators.OPEN_DROPDOWN_OPTIONS);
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
        if (visible(TemplatesPageLocators.OPEN_DROPDOWN_ALL_OPTIONS).isEmpty()) {
            return;
        }
        List<WebElement> inputs = driver.findElement(ngSelect).findElements(By.cssSelector("input"));
        if (!inputs.isEmpty()) {
            inputs.get(0).sendKeys(Keys.ESCAPE);
        }
        try {
            new WebDriverWait(driver, Duration.ofSeconds(3)).until(
                    d -> visible(TemplatesPageLocators.OPEN_DROPDOWN_ALL_OPTIONS).isEmpty());
        } catch (TimeoutException e) {
            js().executeScript("document.body.click();");
        }
    }

    private String selectedValue(By ngSelect) {
        List<WebElement> values = driver.findElement(ngSelect).findElements(By.cssSelector(".ng-value-label"));
        return values.isEmpty() ? "" : innerText(values.get(0));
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
        Object value = js().executeScript("return arguments[0].value;", driver.findElement(field));
        return value == null ? "" : value.toString();
    }

    // innerText: rendered text only (the row's hidden menu items are left out), whitespace collapsed
    private String innerText(WebElement element) {
        Object text = js().executeScript("return arguments[0].innerText;", element);
        return text == null ? "" : text.toString().replaceAll("\\s+", " ").trim();
    }

    private String textContent(WebElement element) {
        Object text = js().executeScript("return arguments[0].textContent;", element);
        return text == null ? "" : text.toString().replaceAll("\\s+", " ").trim();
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

    private void jsScrollIntoView(WebElement element) {
        js().executeScript("arguments[0].scrollIntoView({block:'center', inline:'nearest'});", element);
    }

    private void jsClick(WebElement element) {
        js().executeScript("arguments[0].click();", element);
    }

    private JavascriptExecutor js() {
        return (JavascriptExecutor) driver;
    }

    private void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
