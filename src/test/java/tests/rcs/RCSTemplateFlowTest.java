package tests.rcs;

import base.BaseTest;
import helpers.RCSTemplateTestHelper;
import helpers.RCSTemplateTestHelper.ButtonResult;
import helpers.RCSTemplateTestHelper.CategorySelection;
import helpers.RCSTemplateTestHelper.DateFilterResult;
import helpers.RCSTemplateTestHelper.DeleteResult;
import helpers.RCSTemplateTestHelper.NameValidation;
import helpers.RCSTemplateTestHelper.ResetResult;
import locators.rcs.TemplatesPageLocators;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;
import pages.rcs.TemplatesPage;
import pages.rcs.TemplatesPage.SubmitResult;
import pages.rcs.TemplatesPage.TemplateRow;
import utils.ExtentReportManager;

import java.util.List;
import java.util.Map;

/**
 * RCS Template flow (one continuous scenario):
 * Enterprise login -> Services -> RCS SSO (reused from the Assistant flow) -> Templates list (headers, search,
 * operator filter, reset search and filters) -> create Plain Text, Rich Text and Rich Card templates -> View Details ->
 * Last 7 Days filter -> delete the 3 latest Pending templates -> verify they are gone -> logout.
 *
 * Tests only call steps and assert. Multi-step flows and shared state are in {@link RCSTemplateTestHelper},
 * page actions in {@link TemplatesPage}, locators in TemplatesPageLocators.
 *
 * Ordering: TestNG orders by dependencies before priority, so every test depends on the one before it. Tests that
 * start a new section (a list check or a new template) use alwaysRun so one failed section does not skip the
 * others; they skip themselves when the Templates list was never reached.
 */
public class RCSTemplateFlowTest extends BaseTest {

    private RCSTemplateTestHelper helper;
    private TemplatesPage templatesPage;

    // Shared across the steps of the flow
    private String existingTemplateName;
    private CategorySelection plainTextSelection;
    private String plainTextName;
    private String richTextName;
    private String richCardName;
    private List<String> deletedTemplates = List.of();

    @BeforeClass
    public void setupPages() {
        helper = new RCSTemplateTestHelper(driver);
        templatesPage = helper.getTemplatesPage();
        retainSession = true; // one continuous flow - stop BaseTest navigating back to login before each test
    }

    /** For alwaysRun tests: skip when the Templates list was never reached (login / SSO / navigation failed). */
    private void requireTemplateList() {
        if (!helper.isTemplateListReachable()) {
            throw new SkipException("The RCS Templates list was not reached - see the earlier failed step");
        }
    }

    // ==================== Enterprise portal -> RCS portal (same steps as the Assistant flow) ====================

    @Test(priority = 1, description = "Login as Enterprise user with max service accounts")
    public void testLoginAsEnterprise() {
        helper.loginAsEnterprise();
        String url = driver.getCurrentUrl();
        Assert.assertTrue(url.contains("dashboard") || url.contains("home"), "Failed to login - not on dashboard");
    }

    @Test(priority = 2, description = "Navigate to Services tab", dependsOnMethods = "testLoginAsEnterprise")
    public void testNavigateToServices() {
        helper.navigateToServices();
    }

    @Test(priority = 3, description = "Open RCS Service details", dependsOnMethods = "testNavigateToServices")
    public void testOpenRCSService() {
        helper.openRCSService();
    }

    @Test(priority = 4, description = "Identify Active Service Account", dependsOnMethods = "testOpenRCSService")
    public void testIdentifyActiveServiceAccount() {
        Assert.assertTrue(helper.identifyActiveServiceAccount() >= 1, "No active service account found for RCS");
    }

    @Test(priority = 5, description = "Perform SSO to RCS Portal", dependsOnMethods = "testIdentifyActiveServiceAccount")
    public void testPerformSSO() {
        Assert.assertTrue(helper.performSSO(), "SSO to RCS Portal failed");
    }

    @Test(priority = 6, description = "Validate RCS Portal redirection", dependsOnMethods = "testPerformSSO")
    public void testValidateRCSPortalRedirection() {
        Assert.assertTrue(helper.validateRCSPortalRedirection(), "Did not land on RCS Portal correctly");
    }

    // ==================== Module A - Template list ====================

    @Test(priority = 7, description = "TC_01 - Template tab navigation and 'Templates' header",
            dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testTC01_NavigateToTemplates() {
        helper.navigateToTemplates();
        Assert.assertTrue(templatesPage.isOnTemplateList(), "Templates list is not shown");
        Assert.assertEquals(templatesPage.getListHeaderText(), "Templates", "Page header");
    }

    @Test(priority = 8, description = "TC_02 - Template list table headers and their order",
            dependsOnMethods = "testTC01_NavigateToTemplates")
    public void testTC02_VerifyTableHeaders() {
        List<String> headers = templatesPage.getTableHeaders();
        ExtentReportManager.logInfo("Headers shown: " + headers);
        Assert.assertEquals(headers, RCSTemplateTestHelper.EXPECTED_LIST_HEADERS, "Template list headers / order");
    }

    @Test(priority = 9, description = "TC_03 - Search by template name",
            dependsOnMethods = { "testTC01_NavigateToTemplates", "testTC02_VerifyTableHeaders" }, alwaysRun = true)
    public void testTC03_SearchTemplate() {
        requireTemplateList();
        existingTemplateName = helper.pickListedTemplateName();
        if (existingTemplateName == null) {
            throw new SkipException("No template is listed to search for");
        }
        try {
            String partial = existingTemplateName.substring(0, Math.min(4, existingTemplateName.length()));
            List<String> partialResults = helper.searchAndGetNames(partial);
            Assert.assertFalse(partialResults.isEmpty(), "No result for '" + partial + "'");
            Assert.assertTrue(partialResults.stream().allMatch(n -> n.toLowerCase().contains(partial.toLowerCase())),
                    "Search '" + partial + "' listed names that do not contain it: " + partialResults);

            List<String> exactResults = helper.searchAndGetNames(existingTemplateName);
            Assert.assertTrue(exactResults.stream().anyMatch(n -> n.equalsIgnoreCase(existingTemplateName)),
                    "Template '" + existingTemplateName + "' not found by its full name: " + exactResults);
        } finally {
            templatesPage.clearSearch();
        }
    }

    @Test(priority = 10, description = "TC_04 - Filter by Operator",
            dependsOnMethods = { "testTC01_NavigateToTemplates", "testTC03_SearchTemplate" }, alwaysRun = true)
    public void testTC04_FilterByOperator() {
        requireTemplateList();
        try {
            List<String> operators = templatesPage.getOperatorFilterOptions();
            Assert.assertFalse(operators.isEmpty(), "Operator Type filter offers no option");
            String operator = operators.get(0);
            ExtentReportManager.logStep("Apply Operator Type filter: " + operator + " (offered: " + operators + ")");
            templatesPage.applyOperatorFilter(operator);

            List<String> chips = templatesPage.getAppliedFilterChips();
            Assert.assertTrue(chips.stream().anyMatch(c -> c.toLowerCase().contains(operator.toLowerCase())),
                    "No applied-filter chip for '" + operator + "': " + chips);
            List<String> listed = templatesPage.getColumnValues(TemplatesPageLocators.COL_OPERATOR);
            Assert.assertTrue(!listed.isEmpty() || templatesPage.isNoResultsDisplayed(),
                    "Filtered list shows neither rows nor 'No Results Found'");
            Assert.assertTrue(listed.stream().allMatch(o -> o.equalsIgnoreCase(operator)),
                    "Operator filter '" + operator + "' listed other operators: " + listed);
        } finally {
            templatesPage.clearAllFiltersIfApplied();
        }
    }

    // The toolbar Refresh only reloads the data and keeps the search text and filters (app behaviour), so the
    // reset is done the way a user clears them: empty the search box and click Clear All
    @Test(priority = 11, description = "TC_05 - Reset search and filters (clear search + Clear All) restores the full list",
            dependsOnMethods = { "testTC01_NavigateToTemplates", "testTC04_FilterByOperator" }, alwaysRun = true)
    public void testTC05_ResetSearchAndFilters() {
        requireTemplateList();
        String name = existingTemplateName != null ? existingTemplateName : helper.pickListedTemplateName();
        if (name == null) {
            throw new SkipException("No template is listed to search for");
        }
        ResetResult result = helper.resetSearchAndFilters(name.substring(0, Math.min(4, name.length())));
        Assert.assertFalse(result.searchBefore().isEmpty() || result.chipsBefore().isEmpty(),
                "Search / filter was not applied before the reset: search='" + result.searchBefore()
                        + "', filters=" + result.chipsBefore());

        SoftAssert soft = new SoftAssert();
        soft.assertTrue(result.searchAfter().isEmpty(),
                "Search box not cleared (still '" + result.searchAfter() + "')");
        soft.assertTrue(result.chipsAfter().isEmpty(), "Filters not cleared: " + result.chipsAfter());
        soft.assertEquals(result.rowsAfter(), result.rowsFull(),
                "Rows after the reset (filtered list had " + result.rowsFiltered() + ")");
        soft.assertAll();
    }

    @Test(priority = 12, description = "TC_06 - Create Template opens 'New Message Template'",
            dependsOnMethods = { "testTC01_NavigateToTemplates", "testTC05_ResetSearchAndFilters" }, alwaysRun = true)
    public void testTC06_OpenCreateTemplate() {
        requireTemplateList();
        helper.openCreateTemplateForm();
        Assert.assertTrue(templatesPage.isOnCreateTemplatePage(), "Create Template form is not shown");
        Assert.assertEquals(templatesPage.getCreatePageHeaderText(), "New Message Template", "Create page header");
    }

    // ==================== Module B - Common fields ====================

    @Test(priority = 13, description = "TC_07 - Template Category and Assistant (Transactional, else Promotional)",
            dependsOnMethods = "testTC06_OpenCreateTemplate")
    public void testTC07_SelectCategoryAndAssistant() {
        plainTextSelection = helper.selectCategoryAndAssistant();
        if (!plainTextSelection.categoriesWithoutAssistant().isEmpty()) {
            ExtentReportManager.logInfo("No assistant for " + plainTextSelection.categoriesWithoutAssistant()
                    + " - used " + plainTextSelection.category());
        }
        Assert.assertTrue(templatesPage.getSelectedCategory().equalsIgnoreCase(plainTextSelection.category()),
                "Selected category: " + templatesPage.getSelectedCategory());
        List<String> assistants = templatesPage.getSelectedAssistants();
        Assert.assertTrue(assistants.stream().anyMatch(a -> a.equalsIgnoreCase(plainTextSelection.assistantOption())),
                "Assistant '" + plainTextSelection.assistantOption() + "' not selected: " + assistants);
    }

    @Test(priority = 14, description = "TC_08 - Template name: generated unique name, required, allowed characters, duplicate",
            dependsOnMethods = "testTC07_SelectCategoryAndAssistant")
    public void testTC08_TemplateNameValidation() {
        NameValidation check = helper.validateTemplateNameRules();
        plainTextName = check.generatedName();

        Assert.assertTrue(plainTextName.matches("[a-z][a-z0-9]{5}"),
                "Generated name is not 6 lowercase alphanumeric characters: " + plainTextName);
        Assert.assertTrue(check.requiredMessageShown(), "No 'required' message for an empty template name");
        Assert.assertTrue(check.invalidCharsMessageShown(),
                "No 'allowed characters' message for '" + check.invalidValueTried() + "'");
        Assert.assertTrue(check.generatedNameAccepted(),
                "Generated name '" + plainTextName + "' not accepted: " + check.errorsForGeneratedName());

        if (existingTemplateName == null) {
            ExtentReportManager.logWarning("No existing template listed - duplicate-name check not run");
            return;
        }
        SubmitResult duplicate = helper.submitWithDuplicateName(existingTemplateName, plainTextName);
        Assert.assertFalse(duplicate.success(), "A template was created with the existing name '" + existingTemplateName + "'");
        String message = duplicate.message().toLowerCase();
        Assert.assertTrue(message.contains("duplicate") || message.contains("already exists"),
                "Unexpected error for a duplicate name: " + duplicate.message());
        Assert.assertEquals(templatesPage.getTemplateNameValue(), plainTextName, "Name field after the duplicate check");
    }

    // ==================== Module C - Plain Text ====================

    @Test(priority = 15, description = "TC_09 - Select Template Type 'Plain Text'", dependsOnMethods = "testTC08_TemplateNameValidation")
    public void testTC09_SelectPlainText() {
        templatesPage.selectTemplateType(RCSTemplateTestHelper.PLAIN_TEXT);
        Assert.assertEquals(templatesPage.getSelectedTemplateType(), RCSTemplateTestHelper.PLAIN_TEXT, "Template type");
        Assert.assertTrue(templatesPage.isDisplayed(TemplatesPageLocators.MESSAGE_SECTION_HEADER),
                "Message Content section is not shown");
        Assert.assertEquals(templatesPage.getMessageMaxLength(), 160, "Plain Text message maxlength");
    }

    @Test(priority = 16, description = "TC_10 - Plain Text content with a variable", dependsOnMethods = "testTC09_SelectPlainText")
    public void testTC10_EnterPlainTextContent() {
        templatesPage.enterMessage("Hello, your automation update is ");
        templatesPage.addMessageVariable();
        templatesPage.setMessageVariableName(1, "name");

        String message = templatesPage.getMessageValue();
        Assert.assertTrue(message.startsWith("Hello, your automation update is"), "Message content: " + message);
        Assert.assertTrue(message.contains("{{1}}"), "Variable {{1}} not inserted into the message: " + message);
        Assert.assertEquals(templatesPage.getMessageVariableCount(), 1, "Variable rows");
    }

    @Test(priority = 17, description = "TC_11 - Submit enabled only when the mandatory fields are filled",
            dependsOnMethods = "testTC10_EnterPlainTextContent")
    public void testTC11_SubmitEnabledOnlyWhenMandatoryFilled() {
        templatesPage.setMessageVariableName(1, "");
        Assert.assertFalse(templatesPage.isSubmitEnabled(), "Submit enabled with an unnamed variable");
        templatesPage.setMessageVariableName(1, "name");
        Assert.assertTrue(templatesPage.isSubmitEnabled(), "Submit disabled with all mandatory fields filled");

        templatesPage.clearTemplateName();
        Assert.assertFalse(templatesPage.isSubmitEnabled(), "Submit enabled without a template name");
        templatesPage.enterTemplateName(plainTextName);
        Assert.assertTrue(templatesPage.isSubmitEnabled(), "Submit disabled after the template name was restored");
    }

    @Test(priority = 18, description = "TC_12 - Submit Plain Text template and find it in the list",
            dependsOnMethods = "testTC11_SubmitEnabledOnlyWhenMandatoryFilled")
    public void testTC12_SubmitPlainTextTemplate() {
        Map.Entry<String, SubmitResult> submitted = helper.submitTemplate(plainTextName);
        plainTextName = submitted.getKey();
        Assert.assertTrue(submitted.getValue().success(), "Submit failed: " + submitted.getValue().message());

        TemplateRow row = helper.findSubmittedTemplateInList(plainTextName);
        assertListedAsSubmitted(row, plainTextName, RCSTemplateTestHelper.PLAIN_TEXT, plainTextSelection);
    }

    // ==================== Module D - Rich Text ====================

    @Test(priority = 19, description = "TC_13 - New template of type 'Rich Text'",
            dependsOnMethods = { "testTC06_OpenCreateTemplate", "testTC12_SubmitPlainTextTemplate" }, alwaysRun = true)
    public void testTC13_StartRichTextTemplate() {
        requireTemplateList();
        richTextName = helper.startTemplate(RCSTemplateTestHelper.RICH_TEXT);
        Assert.assertEquals(templatesPage.getSelectedTemplateType(), RCSTemplateTestHelper.RICH_TEXT, "Template type");
        Assert.assertTrue(templatesPage.isDisplayed(TemplatesPageLocators.MESSAGE_SECTION_HEADER),
                "Message Content section is not shown");
        Assert.assertTrue(templatesPage.isDisplayed(TemplatesPageLocators.INTERACTIVE_BUTTONS_HEADER),
                "Interactive Buttons section is not shown");
    }

    @Test(priority = 20, description = "TC_14 - Rich Text content with a variable", dependsOnMethods = "testTC13_StartRichTextTemplate")
    public void testTC14_EnterRichTextContent() {
        templatesPage.enterMessage("Rich text automation message for ");
        templatesPage.addMessageVariable();
        templatesPage.setMessageVariableName(1, "customer");
        String message = templatesPage.getMessageValue();
        Assert.assertTrue(message.startsWith("Rich text automation message for"), "Message content: " + message);
        Assert.assertTrue(message.contains("{{1}}"), "Variable {{1}} not inserted into the message: " + message);
    }

    @Test(priority = 21, description = "TC_15 - Rich Text buttons: one of each of the 6 types, with their own fields",
            dependsOnMethods = "testTC14_EnterRichTextContent")
    public void testTC15_AddRichTextButtons() {
        List<ButtonResult> buttons = helper.addButtonOfEveryType();
        assertButtons(buttons);
        Assert.assertEquals(buttons.stream().filter(ButtonResult::submitted).count(),
                (long) RCSTemplateTestHelper.BUTTON_TYPE_FIELDS.size(), "Rich Text buttons kept: " + buttons);
        Assert.assertTrue(templatesPage.isSubmitEnabled(), "Submit disabled after all buttons were filled");
    }

    @Test(priority = 22, description = "TC_16 - Submit Rich Text template and find it in the list",
            dependsOnMethods = "testTC15_AddRichTextButtons")
    public void testTC16_SubmitRichTextTemplate() {
        Map.Entry<String, SubmitResult> submitted = helper.submitTemplate(richTextName);
        richTextName = submitted.getKey();
        Assert.assertTrue(submitted.getValue().success(), "Submit failed: " + submitted.getValue().message());

        TemplateRow row = helper.findSubmittedTemplateInList(richTextName);
        assertListedAsSubmitted(row, richTextName, RCSTemplateTestHelper.RICH_TEXT, null);
    }

    // ==================== Module E - Rich Card ====================

    @Test(priority = 23, description = "TC_17 - New 'Rich Card' template: card orientation",
            dependsOnMethods = { "testTC06_OpenCreateTemplate", "testTC16_SubmitRichTextTemplate" }, alwaysRun = true)
    public void testTC17_RichCardOrientation() {
        requireTemplateList();
        richCardName = helper.startTemplate(RCSTemplateTestHelper.RICH_CARD);
        List<String> orientations = templatesPage.getCardOrientationOptions();
        Assert.assertFalse(orientations.isEmpty(), "Card Orientation offers no option");
        String orientation = orientations.get(0);
        templatesPage.selectCardOrientation(orientation);
        Assert.assertEquals(templatesPage.getSelectedCardOrientation(), orientation, "Card orientation");
    }

    @Test(priority = 24, description = "TC_18 - Rich Card height", dependsOnMethods = "testTC17_RichCardOrientation")
    public void testTC18_RichCardHeight() {
        List<String> heights = templatesPage.getCardHeightOptions();
        Assert.assertFalse(heights.isEmpty(), "Card height offers no option");
        String height = heights.get(0);
        templatesPage.selectCardHeight(height);
        Assert.assertEquals(templatesPage.getSelectedCardHeight(), height, "Card height");
        Assert.assertTrue(templatesPage.isDisplayed(TemplatesPageLocators.UPLOAD_MEDIA_BUTTON),
                "Media URL / Upload Media is not shown after choosing the height");
    }

    @Test(priority = 25, description = "TC_19 - Rich Card image upload (existing test image)",
            dependsOnMethods = "testTC18_RichCardHeight")
    public void testTC19_RichCardImageUpload() {
        String mediaUrl = templatesPage.uploadCardMedia("cover_1440x448.jpg");
        Assert.assertTrue(mediaUrl.contains("cover_1440x448"), "Media URL after the upload: '" + mediaUrl + "'");
    }

    @Test(priority = 26, description = "TC_20 - Rich Card title and message content", dependsOnMethods = "testTC19_RichCardImageUpload")
    public void testTC20_RichCardTitleAndContent() {
        String title = "Automation card " + richCardName;
        templatesPage.enterCardTitle(title);
        templatesPage.enterMessage("Rich card automation message");
        Assert.assertEquals(templatesPage.getCardTitleValue(), title, "Card title");
        Assert.assertEquals(templatesPage.getMessageValue(), "Rich card automation message", "Message content");
    }

    @Test(priority = 27, description = "TC_21 - Rich Card buttons of every type, with their own fields",
            dependsOnMethods = "testTC20_RichCardTitleAndContent")
    public void testTC21_AddRichCardButtons() {
        List<ButtonResult> buttons = helper.addButtonOfEveryType();
        assertButtons(buttons);
        long kept = buttons.stream().filter(ButtonResult::submitted).count();
        ExtentReportManager.logInfo("Rich Card keeps " + kept + " buttons ("
                + buttons.stream().filter(ButtonResult::submitted).map(ButtonResult::type).toList() + ")");
        Assert.assertTrue(kept > 0, "No button kept on the Rich Card");
        Assert.assertTrue(templatesPage.isSubmitEnabled(), "Submit disabled after the Rich Card was filled");
    }

    @Test(priority = 28, description = "TC_22 - Submit Rich Card template and find it in the list",
            dependsOnMethods = "testTC21_AddRichCardButtons")
    public void testTC22_SubmitRichCardTemplate() {
        Map.Entry<String, SubmitResult> submitted = helper.submitTemplate(richCardName);
        richCardName = submitted.getKey();
        Assert.assertTrue(submitted.getValue().success(), "Submit failed: " + submitted.getValue().message());

        TemplateRow row = helper.findSubmittedTemplateInList(richCardName);
        assertListedAsSubmitted(row, richCardName, RCSTemplateTestHelper.RICH_CARD, null);
    }

    // ==================== Module F - View Details ====================

    @Test(priority = 29, description = "TC_23 - View Details shows the values listed for the template",
            dependsOnMethods = { "testTC01_NavigateToTemplates", "testTC22_SubmitRichCardTemplate" }, alwaysRun = true)
    public void testTC23_ViewTemplateDetails() {
        requireTemplateList();
        helper.resetTemplateList();
        // A template created by this run when there is one, else the first listed
        List<String> created = helper.getCreatedTemplates();
        String name = !created.isEmpty() ? created.get(0) : helper.pickListedTemplateName();
        if (name == null) {
            throw new SkipException("No template is listed to view");
        }
        templatesPage.search(name);
        TemplateRow row = templatesPage.findRow(name);
        Assert.assertNotNull(row, "Template '" + name + "' not listed");

        Map<String, String> view = helper.readTemplateView(row.name());
        ExtentReportManager.logInfo("List: " + row + " | View: " + view);
        SoftAssert soft = new SoftAssert();
        soft.assertTrue(view.get("Template Name").equalsIgnoreCase(row.name()), "Template Name: view '"
                + view.get("Template Name") + "' vs list '" + row.name() + "'");
        soft.assertTrue(RCSTemplateTestHelper.sameCreatedOn(row.createdOn(), view.get("Created On")),
                "Created On: view '" + view.get("Created On") + "' vs list '" + row.createdOn() + "'");
        soft.assertTrue(view.get("Template Type").equalsIgnoreCase(row.type()), "Template Type: view '"
                + view.get("Template Type") + "' vs list '" + row.type() + "'");
        soft.assertTrue(view.get("Operator Type").equalsIgnoreCase(row.operator()), "Operator Type: view '"
                + view.get("Operator Type") + "' vs list '" + row.operator() + "'");
        soft.assertTrue(view.get("Template Category").equalsIgnoreCase(row.category()), "Template Category: view '"
                + view.get("Template Category") + "' vs list '" + row.category() + "'");
        soft.assertAll();
    }

    // ==================== Module G - Date filter ====================

    @Test(priority = 30, description = "TC_24 - 'Last 7 Days' lists only templates created in the last 7 days",
            dependsOnMethods = { "testTC01_NavigateToTemplates", "testTC23_ViewTemplateDetails" }, alwaysRun = true)
    public void testTC24_FilterLast7Days() {
        requireTemplateList();
        DateFilterResult result = helper.filterLast7Days();
        Assert.assertNotNull(result.shownFrom(), "Date range input does not show a readable range");
        Assert.assertEquals(result.shownTo(), result.today(), "Range end (today in " + result.zone() + ")");
        Assert.assertEquals(result.shownFrom(), result.today().minusDays(6), "Range start (today - 6 days)");
        Assert.assertTrue(result.unparsableDates().isEmpty(), "Created On values not readable: " + result.unparsableDates());
        Assert.assertTrue(result.rowsOutsideRange().isEmpty(),
                "Rows outside " + result.shownFrom() + " - " + result.shownTo() + ": " + result.rowsOutsideRange());
        if (!helper.getCreatedTemplates().isEmpty()) {
            Assert.assertFalse(result.rows().isEmpty(), "Templates created today are not listed for Last 7 Days");
        } else {
            Assert.assertTrue(!result.rows().isEmpty() || templatesPage.isNoResultsDisplayed(),
                    "List shows neither rows nor 'No Results Found'");
        }
    }

    // ==================== Module H - Delete ====================

    @Test(priority = 31, description = "TC_25 - Delete the 3 latest Pending templates (three-dot menu -> Delete -> confirm)",
            dependsOnMethods = { "testTC01_NavigateToTemplates", "testTC24_FilterLast7Days" }, alwaysRun = true)
    public void testTC25_DeleteLatestPendingTemplates() {
        requireTemplateList();
        DeleteResult result = helper.deleteLatestPendingTemplates(3);
        deletedTemplates = result.deleted();

        Assert.assertTrue(result.eligible().stream().allMatch(r -> RCSTemplateTestHelper.isPending(r.status())),
                "A non-Pending template was selected for deletion: " + result.eligible());
        for (int i = 0; i < result.deleted().size(); i++) {
            Assert.assertTrue(result.confirmationNames().get(i).equalsIgnoreCase(result.deleted().get(i)),
                    "Confirmation dialog named '" + result.confirmationNames().get(i) + "' for '" + result.deleted().get(i) + "'");
        }
        Assert.assertEquals(result.deleted().size(), 3,
                "Expected to delete 3 Pending templates created by this run, eligible: " + result.eligible());
    }

    @Test(priority = 32, description = "TC_26 - Deleted templates are no longer listed",
            dependsOnMethods = "testTC25_DeleteLatestPendingTemplates")
    public void testTC26_VerifyDeletedTemplatesRemoved() {
        Assert.assertFalse(deletedTemplates.isEmpty(), "No template was deleted in TC_25");
        List<String> stillListed = helper.stillListed(deletedTemplates);
        Assert.assertTrue(stillListed.isEmpty(), "Deleted templates still listed: " + stillListed);
    }

    // ==================== Logout ====================

    @Test(priority = 33, description = "Logout from RCS portal",
            dependsOnMethods = { "testValidateRCSPortalRedirection", "testTC26_VerifyDeletedTemplatesRemoved" }, alwaysRun = true)
    public void testLogoutFromRCSPortal() {
        requireTemplateList();
        helper.logoutFromRCSPortal();
        Assert.assertTrue(helper.isLoggedOut(), "Logout from RCS Portal failed");
        helper.closeRCSPortalAndSwitchBack();
    }

    // ==================== Shared asserts ====================

    private void assertListedAsSubmitted(TemplateRow row, String name, String type, CategorySelection selection) {
        Assert.assertNotNull(row, "Template '" + name + "' not found in the list after submit");
        ExtentReportManager.logInfo("Listed: " + row);
        Assert.assertTrue(row.type().equalsIgnoreCase(type), "Type of '" + name + "': " + row.type());
        Assert.assertTrue(RCSTemplateTestHelper.isPending(row.status()),
                "Status of '" + name + "' after submit: " + row.status() + " (expected Pending / Open)");
        if (selection != null) {
            Assert.assertTrue(row.category().equalsIgnoreCase(selection.category()), "Category of '" + name + "': " + row.category());
            Assert.assertTrue(row.assistant().toLowerCase().contains(selection.assistantName().toLowerCase()),
                    "Assistant of '" + name + "': " + row.assistant());
        }
    }

    private void assertButtons(List<ButtonResult> buttons) {
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(buttons.size(), RCSTemplateTestHelper.BUTTON_TYPE_FIELDS.size(), "Button types checked");
        for (ButtonResult button : buttons) {
            ExtentReportManager.logInfo("Button " + button.card() + " " + button.type() + ": fields " + button.shownFields());
            soft.assertTrue(button.showsExpectedFields(), button.type() + " shows " + button.shownFields()
                    + ", expected " + button.expectedFields());
        }
        soft.assertAll();
    }
}
