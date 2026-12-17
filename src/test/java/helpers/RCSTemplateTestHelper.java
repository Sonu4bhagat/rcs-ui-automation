package helpers;

import locators.rcs.TemplatesPageLocators;
import org.openqa.selenium.WebDriver;
import pages.rcs.AssistantsPage;
import pages.rcs.TemplatesPage;
import pages.rcs.TemplatesPage.SubmitResult;
import pages.rcs.TemplatesPage.TemplateRow;
import utils.ExtentReportManager;
import utils.TestUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Helper for RCSTemplateFlowTest: the multi-step parts of the RCS Template flow (category / assistant choice,
 * name checks, buttons of every type, submit and list checks, date filter, deleting the latest Pending templates)
 * and the state they share across tests.
 * Login and SSO into the RCS portal are reused from {@link RCSAssistantTestHelper} (not duplicated here).
 * Page actions are in {@link TemplatesPage}; locators in TemplatesPageLocators.
 */
public class RCSTemplateTestHelper {

    public static final String PLAIN_TEXT = "Plain Text";
    public static final String RICH_TEXT = "Rich Text";
    public static final String RICH_CARD = "Rich Card";

    /** Category preference for new templates: Transactional first, Promotional when it has no assistant. */
    public static final List<String> CATEGORY_PREFERENCE = List.of("Transactional", "Promotional");

    /**
     * Review statuses treated as "Pending". A newly submitted template is listed as "Open" (badge class
     * "status_indicator pending"), so both are accepted.
     */
    public static final Set<String> PENDING_STATUSES = Set.of("pending", "open");

    /** Columns of the template list, in display order. */
    public static final List<String> EXPECTED_LIST_HEADERS = List.of(
            "Template Name", "Assistant", "Review Status", "Category", "Operator", "Type", "Created On");

    /** Button types in the order they are added, with the fields (formcontrolname) each one shows. */
    public static final Map<String, List<String>> BUTTON_TYPE_FIELDS = new LinkedHashMap<>();
    static {
        BUTTON_TYPE_FIELDS.put(TemplatesPageLocators.BTN_DIALER, List.of("btn_text", "phone_number"));
        BUTTON_TYPE_FIELDS.put(TemplatesPageLocators.BTN_VISIT_WEBSITE, List.of("btn_text", "post_back", "url"));
        BUTTON_TYPE_FIELDS.put(TemplatesPageLocators.BTN_QUICK_REPLY, List.of("btn_text", "post_back"));
        BUTTON_TYPE_FIELDS.put(TemplatesPageLocators.BTN_LOCATION, List.of("btn_text", "post_back", "latitude", "longitude"));
        BUTTON_TYPE_FIELDS.put(TemplatesPageLocators.BTN_CALENDAR,
                List.of("btn_text", "post_back", "start_time", "end_time", "description", "event_title"));
        BUTTON_TYPE_FIELDS.put(TemplatesPageLocators.BTN_WEBVIEW,
                List.of("btn_text", "webview_mode", "post_back", "description", "url"));
    }

    private static final String MEDIA_IMAGE = "cover_1440x448.jpg";
    private static final int TEMPLATE_NAME_LENGTH = 6;

    /** Category and assistant chosen for a new template, and the categories tried before it. */
    public record CategorySelection(String category, String assistantOption, List<String> categoriesWithoutAssistant) {
        /** Assistant name as listed in the template list ("testassistant001 - Jio" -> "testassistant001"). */
        public String assistantName() {
            return assistantOption.split("\\s+-\\s+")[0].trim();
        }
    }

    /** Template name checks on the create form. */
    public record NameValidation(String generatedName, boolean requiredMessageShown, boolean invalidCharsMessageShown,
            String invalidValueTried, boolean generatedNameAccepted, List<String> errorsForGeneratedName) {
    }

    /** One button added to a Rich Text / Rich Card template. */
    public record ButtonResult(int card, String type, List<String> expectedFields, List<String> shownFields,
            boolean submitted) {
        public boolean showsExpectedFields() {
            return shownFields.containsAll(expectedFields);
        }
    }

    /** Search / filter state and row counts: full list, with search + filter applied, and after the reset. */
    public record ResetResult(String searchBefore, List<String> chipsBefore, int rowsFull, int rowsFiltered,
            String searchAfter, List<String> chipsAfter, int rowsAfter) {
    }

    /** "Last 7 Days" result: the range shown, the range expected for today in the browser time zone, and the rows. */
    public record DateFilterResult(String zone, LocalDate today, LocalDate shownFrom, LocalDate shownTo,
            List<TemplateRow> rows, List<String> rowsOutsideRange, List<String> unparsableDates) {
    }

    /** Templates chosen for deletion and what happened. */
    public record DeleteResult(List<TemplateRow> eligible, List<String> deleted, List<String> confirmationNames,
            List<String> skippedOtherStatus) {
    }

    private final WebDriver driver;
    private final RCSAssistantTestHelper portalHelper;
    private final TemplatesPage templatesPage;
    private final AssistantsPage assistantsPage;

    private final Set<String> generatedNames = new HashSet<>();
    private final List<String> createdTemplates = new ArrayList<>();
    private String templateListUrl;
    private CategorySelection lastSelection;
    private LocalDateTime runStartInBrowserZone;

    public RCSTemplateTestHelper(WebDriver driver) {
        this.driver = driver;
        this.portalHelper = new RCSAssistantTestHelper(driver);
        this.templatesPage = new TemplatesPage(driver);
        this.assistantsPage = portalHelper.getAssistantsPage();
    }

    // ==================== Enterprise portal -> RCS portal (reused) ====================

    public void loginAsEnterprise() {
        portalHelper.loginAsEnterprise();
    }

    public void navigateToServices() {
        portalHelper.navigateToServices();
    }

    public void openRCSService() {
        portalHelper.openRCSService();
    }

    public int identifyActiveServiceAccount() {
        return portalHelper.identifyActiveServiceAccount();
    }

    public boolean performSSO() {
        return portalHelper.performSSO();
    }

    public boolean validateRCSPortalRedirection() {
        return portalHelper.validateRCSPortalRedirection();
    }

    public void logoutFromRCSPortal() {
        ExtentReportManager.logStep("Logout from RCS Portal");
        assistantsPage.logoutFromRCSPortal();
    }

    public boolean isLoggedOut() {
        return assistantsPage.isLoggedOut();
    }

    public void closeRCSPortalAndSwitchBack() {
        portalHelper.closeRCSPortalAndSwitchBack();
    }

    // ==================== Template list ====================

    /** Opens Templates, remembers the list URL and the run start time (in the browser's time zone). */
    public void navigateToTemplates() {
        ExtentReportManager.logStep("Navigate to Templates");
        templateListUrl = templatesPage.navigateToTemplates();
        if (runStartInBrowserZone == null) {
            runStartInBrowserZone = LocalDateTime.now(browserZone());
        }
        ExtentReportManager.logPass("Templates list opened: " + templateListUrl);
    }

    /** True once the Templates list has been reached in this run. */
    public boolean isTemplateListReachable() {
        return templateListUrl != null;
    }

    /** Reloads the list (drops any open form, search, filter or date range). */
    public void backToTemplateList() {
        templatesPage.openTemplateList(templateListUrl);
    }

    /** Name of a listed template to search for (the first row), or null when the list is empty. */
    public String pickListedTemplateName() {
        List<TemplateRow> rows = templatesPage.getRows();
        return rows.isEmpty() ? null : rows.get(0).name();
    }

    /** Searches and returns the listed names. */
    public List<String> searchAndGetNames(String text) {
        ExtentReportManager.logStep("Search templates for: " + text);
        templatesPage.search(text);
        return templatesPage.getColumnValues(TemplatesPageLocators.COL_NAME);
    }

    /**
     * Applies a search and an Operator filter, then resets both the way a user does - empties the search box and
     * clicks Clear All (the toolbar Refresh only reloads the data and keeps both) - and reads the list again.
     */
    public ResetResult resetSearchAndFilters(String searchText) {
        int fullRows = templatesPage.getRowCount();
        String operator = templatesPage.getOperatorFilterOptions().get(0);
        templatesPage.applyOperatorFilter(operator);
        templatesPage.search(searchText);
        String searchBefore = templatesPage.getSearchText();
        List<String> chipsBefore = templatesPage.getAppliedFilterChips();
        int filteredRows = templatesPage.getRowCount();
        ExtentReportManager.logStep("Reset search '" + searchBefore + "' and filters " + chipsBefore
                + " (rows " + filteredRows + " of " + fullRows + ")");

        templatesPage.clearSearch();
        templatesPage.clearAllFiltersIfApplied();
        return new ResetResult(searchBefore, chipsBefore, fullRows, filteredRows, templatesPage.getSearchText(),
                templatesPage.getAppliedFilterChips(), templatesPage.getRowCount());
    }

    // ==================== Create form - common fields ====================

    /** From the list: Create Template -> "New Message Template". */
    public void openCreateTemplateForm() {
        ExtentReportManager.logStep("Open Create Template");
        if (!templatesPage.isOnTemplateList()) {
            backToTemplateList();
        }
        templatesPage.clickCreateTemplate();
    }

    /**
     * Picks the template category and an assistant: tries {@link #CATEGORY_PREFERENCE} in order, then any other
     * category, and uses the first one whose Assistants dropdown offers an assistant (assistants are not always
     * available for every category).
     */
    public CategorySelection selectCategoryAndAssistant() {
        // Later templates of the run reuse the category that offered an assistant the first time (no re-probing);
        // they probe again only if it no longer offers one
        if (lastSelection != null) {
            templatesPage.selectCategory(lastSelection.category());
            List<String> assistants = templatesPage.getAssistantOptions();
            if (!assistants.isEmpty()) {
                String assistant = assistants.stream().filter(a -> a.equalsIgnoreCase(lastSelection.assistantOption()))
                        .findFirst().orElse(assistants.get(0));
                templatesPage.selectAssistant(assistant);
                ExtentReportManager.logInfo("Category '" + lastSelection.category() + "' with assistant '" + assistant + "'");
                lastSelection = new CategorySelection(lastSelection.category(), assistant,
                        lastSelection.categoriesWithoutAssistant());
                return lastSelection;
            }
        }
        lastSelection = probeCategoryAndAssistant();
        return lastSelection;
    }

    private CategorySelection probeCategoryAndAssistant() {
        List<String> offered = templatesPage.getCategoryOptions();
        List<String> order = new ArrayList<>();
        for (String preferred : CATEGORY_PREFERENCE) {
            offered.stream().filter(o -> o.equalsIgnoreCase(preferred)).findFirst().ifPresent(order::add);
        }
        offered.stream().filter(o -> !order.contains(o)).forEach(order::add);

        List<String> withoutAssistant = new ArrayList<>();
        for (String category : order) {
            ExtentReportManager.logStep("Select Template Category: " + category);
            templatesPage.selectCategory(category);
            List<String> assistants = templatesPage.getAssistantOptions();
            if (assistants.isEmpty()) {
                ExtentReportManager.logInfo("No assistant available for category '" + category + "' - trying the next one");
                withoutAssistant.add(category);
                continue;
            }
            String assistant = assistants.get(0);
            templatesPage.selectAssistant(assistant);
            ExtentReportManager.logPass("Category '" + category + "' with assistant '" + assistant + "'");
            return new CategorySelection(category, assistant, withoutAssistant);
        }
        throw new IllegalStateException("No template category offers an assistant (tried " + order + ")");
    }

    /** Random lowercase 6-character name not generated before in this run. */
    public String generateUniqueTemplateName() {
        String name;
        do {
            name = TestUtil.getRandomLowercaseAlphanumeric(TEMPLATE_NAME_LENGTH);
        } while (!generatedNames.add(name));
        return name;
    }

    /**
     * Checks the name field: empty -> "required" message; uppercase / special characters -> "only lowercase..."
     * message; then enters a generated unique name and reads the messages left.
     */
    public NameValidation validateTemplateNameRules() {
        ExtentReportManager.logStep("Validate Template Name field");
        templatesPage.enterTemplateName("tmp");
        templatesPage.clearTemplateName();
        boolean required = templatesPage.getVisibleFieldErrors().stream()
                .anyMatch(e -> e.toLowerCase().contains("required"));

        String invalid = "Invalid-" + TestUtil.getRandomName(3);
        templatesPage.enterTemplateName(invalid);
        boolean invalidChars = templatesPage.getVisibleFieldErrors().stream()
                .anyMatch(e -> e.toLowerCase().contains("lowercase"));

        String name = generateUniqueTemplateName();
        templatesPage.enterTemplateName(name);
        // Other empty mandatory fields (e.g. "Template type is required") show their own messages - keep the name's
        List<String> errors = templatesPage.getVisibleFieldErrors().stream()
                .filter(e -> e.toLowerCase().contains("template name") || e.toLowerCase().contains("lowercase"))
                .toList();
        return new NameValidation(name, required, invalidChars, invalid,
                name.equals(templatesPage.getTemplateNameValue()) && errors.isEmpty(), errors);
    }

    /**
     * Submits the form with an existing template's name (Plain Text with a short message) and returns the
     * error shown. The form keeps its values; the name is then set back to {@code nameToRestore}.
     */
    public SubmitResult submitWithDuplicateName(String existingName, String nameToRestore) {
        ExtentReportManager.logStep("Submit with an existing template name: " + existingName);
        templatesPage.enterTemplateName(existingName);
        templatesPage.selectTemplateType(PLAIN_TEXT);
        templatesPage.enterMessage("Duplicate name check");
        SubmitResult result = templatesPage.submit();
        if (!result.success()) {
            templatesPage.waitForErrorToastsToClose();
        }
        templatesPage.enterTemplateName(nameToRestore);
        return result;
    }

    /**
     * New template form up to the type: Create Template, category + assistant, unique name, template type.
     *
     * @return the name entered
     */
    public String startTemplate(String templateType) {
        openCreateTemplateForm();
        selectCategoryAndAssistant();
        String name = generateUniqueTemplateName();
        templatesPage.enterTemplateName(name);
        templatesPage.selectTemplateType(templateType);
        ExtentReportManager.logInfo("New " + templateType + " template: " + name);
        return name;
    }

    // ==================== Buttons ====================

    /**
     * Adds one button of every type (Dialer Action, Visit Website, Quick Reply, Location, Calendar, Website
     * (Webview)) and fills the fields that type shows. When the template allows fewer buttons (Rich Card: 4),
     * the last card is switched through the remaining types so each type's fields are still checked; only the
     * type it ends with is submitted.
     */
    public List<ButtonResult> addButtonOfEveryType() {
        List<ButtonResult> results = new ArrayList<>();
        int lastCard = 0;
        for (Map.Entry<String, List<String>> entry : BUTTON_TYPE_FIELDS.entrySet()) {
            String type = entry.getKey();
            boolean newCard = templatesPage.isAddButtonEnabled();
            int card = newCard ? templatesPage.addButton() : lastCard;
            if (card == 0) {
                throw new IllegalStateException("Add Button is disabled before any button was added");
            }
            if (!newCard) {
                // The previous result on this card is replaced: it is no longer submitted
                ButtonResult replaced = results.remove(results.size() - 1);
                results.add(new ButtonResult(replaced.card(), replaced.type(), replaced.expectedFields(),
                        replaced.shownFields(), false));
                ExtentReportManager.logInfo("Button limit reached (" + templatesPage.getButtonCardCount()
                        + ") - checking '" + type + "' on button " + card);
            }
            ExtentReportManager.logStep("Button " + card + ": " + type);
            templatesPage.selectButtonType(card, type);
            List<String> shown = templatesPage.getButtonFieldNames(card);
            fillButton(card, type, shown);
            results.add(new ButtonResult(card, type, entry.getValue(), shown, true));
            lastCard = card;
        }
        return results;
    }

    /** Fills the fields the button type shows, each with data that suits it. */
    private void fillButton(int card, String type, List<String> shownFields) {
        String suffix = TestUtil.getRandomLowercaseAlphanumeric(4);
        for (String field : shownFields) {
            switch (field) {
                case "btn_text" -> templatesPage.setButtonField(card, field, shortLabel(type));
                case "phone_number" -> templatesPage.setButtonField(card, field, TestUtil.getRandomPhoneNumber());
                case "post_back" -> templatesPage.setButtonField(card, field, "pb_" + suffix);
                case "url" -> templatesPage.setButtonField(card, field, "https://www.example.com/" + suffix);
                case "latitude" -> templatesPage.setButtonField(card, field, "28.6139");
                case "longitude" -> templatesPage.setButtonField(card, field, "77.2090");
                case "description" -> templatesPage.setButtonField(card, field, "Automation " + type + " description");
                case "event_title" -> templatesPage.setButtonField(card, field, "Automation event " + suffix);
                case "webview_mode" -> templatesPage.selectFirstButtonOption(card, field);
                case "start_time" -> templatesPage.pickButtonDate(card, field, LocalDate.now(browserZone()).plusDays(7));
                case "end_time" -> templatesPage.pickButtonDate(card, field, LocalDate.now(browserZone()).plusDays(8));
                default -> ExtentReportManager.logWarning("Button " + card + " (" + type + ") shows an unknown field: " + field);
            }
        }
    }

    // Button text: max 25 characters
    private static String shortLabel(String type) {
        String label = type.replaceAll("[^A-Za-z ]", "").trim();
        return label.length() > 25 ? label.substring(0, 25) : label;
    }

    // ==================== Submit and list check ====================

    /**
     * Submits the form. If the name is reported as a duplicate (another run or user took it meanwhile), enters
     * a new generated name and submits once more.
     *
     * @return the name the template was submitted with, and the submit result
     */
    public Map.Entry<String, SubmitResult> submitTemplate(String name) {
        ExtentReportManager.logStep("Submit template: " + name);
        SubmitResult result = templatesPage.submit();
        if (!result.success() && result.message().toLowerCase().contains("duplicate")) {
            templatesPage.waitForErrorToastsToClose();
            name = generateUniqueTemplateName();
            ExtentReportManager.logWarning("Name already used - submitting again as " + name);
            templatesPage.enterTemplateName(name);
            result = templatesPage.submit();
        }
        if (result.success()) {
            createdTemplates.add(name);
            ExtentReportManager.logPass("Template submitted: " + name);
        }
        return Map.entry(name, result);
    }

    /** From the submit confirmation: Go to templates List, search the name and return its row (or null). */
    public TemplateRow findSubmittedTemplateInList(String name) {
        if (templatesPage.isDisplayed(TemplatesPageLocators.SUBMIT_CONFIRMATION_MODAL)) {
            templatesPage.goToTemplatesListFromConfirmation();
        } else if (!templatesPage.isOnTemplateList()) {
            backToTemplateList();
        }
        // The search is left applied: the next step opens a new form or resets the list itself
        templatesPage.search(name);
        return templatesPage.findRow(name);
    }

    /**
     * Gets the full, unfiltered list without reloading the page when possible: back from View, then clears any
     * search and filters. Reloads only when the browser is elsewhere (e.g. a form).
     */
    public void resetTemplateList() {
        if (templatesPage.isOnTemplateView()) {
            templatesPage.backFromTemplateView();
        }
        if (!templatesPage.isOnTemplateList()) {
            backToTemplateList();
            return;
        }
        templatesPage.clearSearch();
        templatesPage.clearAllFiltersIfApplied();
    }

    public static boolean isPending(String status) {
        return status != null && PENDING_STATUSES.contains(status.trim().toLowerCase());
    }

    // ==================== View Details ====================

    /** Opens View for the template and reads the labelled values shown there. */
    public Map<String, String> readTemplateView(String name) {
        ExtentReportManager.logStep("View Details of template: " + name);
        templatesPage.openTemplateView(name);
        Map<String, String> values = new LinkedHashMap<>();
        for (String label : List.of("Template Name", "Created On", "Template Type", "Operator Type", "Template Category",
                "Review Status")) {
            values.put(label, templatesPage.getViewFieldValue(label));
        }
        return values;
    }

    /**
     * True when the list's Created On and the View page's value are the same moment: equal text, or both parse
     * (list format or a few common formats) to the same minute.
     */
    public static boolean sameCreatedOn(String listValue, String viewValue) {
        String a = listValue.replaceAll("\\s+", " ").trim();
        String b = viewValue.replaceAll("\\s+", " ").trim();
        if (a.equalsIgnoreCase(b)) {
            return true;
        }
        LocalDateTime left = parseAnyDateTime(a);
        LocalDateTime right = parseAnyDateTime(b);
        return left != null && right != null
                && left.truncatedTo(ChronoUnit.MINUTES).equals(right.truncatedTo(ChronoUnit.MINUTES));
    }

    private static LocalDateTime parseAnyDateTime(String text) {
        for (String pattern : List.of("dd/MM/yyyy, hh:mm:ss a", "dd/MM/yyyy, hh:mm a", "dd/MM/yyyy hh:mm:ss a",
                "dd-MM-yyyy, hh:mm:ss a", "dd MMM yyyy, hh:mm a", "dd MMM yyyy, hh:mm:ss a", "MMM d, yyyy, h:mm:ss a",
                "MMM d, yyyy, h:mm a", "yyyy-MM-dd HH:mm:ss")) {
            try {
                DateTimeFormatter format = new DateTimeFormatterBuilder().parseCaseInsensitive()
                        .appendPattern(pattern).toFormatter(Locale.ENGLISH);
                return LocalDateTime.parse(text, format);
            } catch (DateTimeParseException e) {
                // try the next format
            }
        }
        return null;
    }

    // ==================== Date range ====================

    /**
     * Selects "Last 7 Days" on a fresh list and checks every row's Created On against the range. The app shows
     * dates in the browser's time zone, so "today" is taken in that zone, and the range is inclusive of both
     * ends (whole days: from 00:00 of the first to 23:59:59 of the last).
     */
    public DateFilterResult filterLast7Days() {
        resetTemplateList();
        if (!templatesPage.getDateRangeText().isEmpty()) {
            backToTemplateList(); // a range is already set - start from a clean list
        }
        ExtentReportManager.logStep("Apply date range: Last 7 Days");
        templatesPage.selectDateRange("Last 7 Days");
        ZoneId zone = browserZone();
        LocalDate today = LocalDate.now(zone);
        LocalDate[] shown = templatesPage.getSelectedDateRange();
        LocalDate from = shown != null ? shown[0] : today.minusDays(6);
        LocalDate to = shown != null ? shown[1] : today;

        List<TemplateRow> rows = templatesPage.getRows();
        List<String> outside = new ArrayList<>();
        List<String> unparsable = new ArrayList<>();
        for (TemplateRow row : rows) {
            LocalDateTime created = TemplatesPage.parseCreatedOn(row.createdOn());
            if (created == null) {
                unparsable.add(row.name() + " = " + row.createdOn());
            } else if (created.isBefore(from.atStartOfDay()) || !created.isBefore(to.plusDays(1).atStartOfDay())) {
                outside.add(row.name() + " = " + row.createdOn());
            }
        }
        ExtentReportManager.logInfo("Range shown: " + templatesPage.getDateRangeText() + " | time zone " + zone
                + " | rows " + rows.size());
        return new DateFilterResult(zone.getId(), today, shown != null ? shown[0] : null,
                shown != null ? shown[1] : null, rows, outside, unparsable);
    }

    // ==================== Delete ====================

    /**
     * Deletes the {@code count} most recent Pending templates (by Created On) from a fresh list, through the
     * row menu -> Delete -> confirmation. Templates in any other status are never touched. To leave data that
     * this run did not create alone, only templates created since this run started are eligible (5 minutes of
     * tolerance for clock differences between this machine and the server).
     */
    public DeleteResult deleteLatestPendingTemplates(int count) {
        // Only templates created since the run started are eligible, so the list may stay on "Last 7 Days"
        // (left by TC_24, it includes them all) - no reload needed; search / filters are cleared
        resetTemplateList();
        LocalDateTime notBefore = (runStartInBrowserZone != null ? runStartInBrowserZone : LocalDateTime.now(browserZone()))
                .minusMinutes(5);

        List<TemplateRow> rows = templatesPage.getRows();
        List<String> otherStatus = new ArrayList<>();
        List<TemplateRow> eligible = new ArrayList<>();
        for (TemplateRow row : rows) {
            LocalDateTime created = TemplatesPage.parseCreatedOn(row.createdOn());
            if (!isPending(row.status())) {
                otherStatus.add(row.name() + " (" + row.status() + ")");
            } else if (created != null && !created.isBefore(notBefore)) {
                eligible.add(row);
            }
        }
        eligible.sort(Comparator.comparing((TemplateRow r) -> TemplatesPage.parseCreatedOn(r.createdOn())).reversed());
        List<TemplateRow> toDelete = eligible.subList(0, Math.min(count, eligible.size()));
        ExtentReportManager.logInfo("Pending templates to delete (latest first): "
                + toDelete.stream().map(TemplateRow::name).toList() + " | not touched (other status): " + otherStatus);

        List<String> deleted = new ArrayList<>();
        List<String> confirmationNames = new ArrayList<>();
        for (TemplateRow row : new ArrayList<>(toDelete)) {
            ExtentReportManager.logStep("Delete template: " + row.name());
            confirmationNames.add(templatesPage.deleteTemplate(row.name()));
            deleted.add(row.name());
            createdTemplates.remove(row.name());
        }
        return new DeleteResult(List.copyOf(toDelete), deleted, confirmationNames, otherStatus);
    }

    /** Names (of those given) still listed: one fresh reload (data from the server), then each name searched. */
    public List<String> stillListed(List<String> names) {
        backToTemplateList();
        List<String> listed = new ArrayList<>();
        for (String name : names) {
            if (templatesPage.findRow(name) == null) {
                templatesPage.search(name);
            }
            if (templatesPage.findRow(name) != null) {
                listed.add(name);
            }
        }
        return listed;
    }

    // ==================== Shared ====================

    private ZoneId browserZone() {
        try {
            String zone = templatesPage.getBrowserTimeZone();
            return zone.isEmpty() ? ZoneId.systemDefault() : ZoneId.of(zone);
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    public TemplatesPage getTemplatesPage() {
        return templatesPage;
    }

    public RCSAssistantTestHelper getPortalHelper() {
        return portalHelper;
    }

    public String getTemplateListUrl() {
        return templateListUrl;
    }

    /** Templates this run submitted and has not deleted. */
    public List<String> getCreatedTemplates() {
        return List.copyOf(createdTemplates);
    }
}
