package tests.rcs;

import base.BaseTest;
import helpers.RCSCampaignTestHelper;
import helpers.RCSCampaignTestHelper.CampaignForm;
import helpers.RCSCampaignTestHelper.CategorySelection;
import helpers.RCSCampaignTestHelper.CloneResult;
import helpers.RCSCampaignTestHelper.ContactsCsv;
import helpers.RCSCampaignTestHelper.DateFilterResult;
import helpers.RCSCampaignTestHelper.DownloadResult;
import helpers.RCSCampaignTestHelper.ImportResult;
import helpers.RCSCampaignTestHelper.NameValidation;
import helpers.RCSCampaignTestHelper.SearchResult;
import helpers.RCSCampaignTestHelper.StatusPoll;
import helpers.RCSCampaignTestHelper.TemplateCheck;
import locators.rcs.CampaignPageLocators;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;
import pages.rcs.CampaignPage;
import pages.rcs.CampaignPage.ActionResult;
import pages.rcs.CampaignPage.CampaignRow;
import pages.rcs.CampaignPage.DrawerTemplate;
import pages.rcs.CampaignPage.UploadSummary;
import utils.ExtentReportManager;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * RCS Campaign flow (one continuous scenario):
 * Enterprise login -> Services -> RCS SSO (reused from the Assistant flow) -> Campaign list (headers, search,
 * download, Jio filter) -> Setup Campaign (five-digit name, category / assistant, contacts CSV, approved template,
 * variables, capability check) -> Save Draft -> Edit -> Send -> status polling with Refresh -> Last 7 Days ->
 * View -> Export Campaign Report -> Clone a Completed campaign and send it -> logout.
 *
 * Each run sends two campaigns (TC_18 and TC_24) to the numbers in the contacts CSV.
 *
 * Tests only call steps and assert. Multi-step flows and shared state are in {@link RCSCampaignTestHelper},
 * page actions in {@link CampaignPage}, locators in CampaignPageLocators.
 *
 * Ordering: TestNG orders by dependencies before priority, so every test depends on the one before it. Tests that
 * start a new section use alwaysRun so one failed section does not skip the others; they skip themselves when
 * the Campaign list was never reached.
 */
public class RCSCampaignFlowTest extends BaseTest {

    private static final String OPERATOR = "Jio";

    private RCSCampaignTestHelper helper;
    private CampaignPage campaignPage;

    // Shared across the steps of the flow
    private String existingCampaignName;
    private String campaignName;
    private CategorySelection selection;
    private ContactsCsv contactsCsv;
    private ImportResult importResult;
    private List<DrawerTemplate> offeredTemplates = List.of();
    private DrawerTemplate chosenTemplate;
    private CampaignForm draftForm;
    private CampaignRow draftRow;
    private String sentCampaignName;
    private String sentStatus;
    private boolean viewOpened;

    @BeforeClass
    public void setupPages() {
        helper = new RCSCampaignTestHelper(driver);
        campaignPage = helper.getCampaignPage();
        retainSession = true; // one continuous flow - stop BaseTest navigating back to login before each test
    }

    /** For alwaysRun tests: skip when the Campaign list was never reached (login / SSO / navigation failed). */
    private void requireCampaignList() {
        if (!helper.isCampaignListReachable()) {
            throw new SkipException("The RCS Campaign list was not reached - see the earlier failed step");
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

    // ==================== Module A - Campaign list ====================

    @Test(priority = 7, description = "TC_01 - Campaign tab navigation and 'Campaigns' header",
            dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testTC01_NavigateToCampaigns() {
        helper.navigateToCampaigns();
        Assert.assertTrue(campaignPage.isOnCampaignList(), "Campaign list is not shown");
        Assert.assertEquals(campaignPage.getListHeaderText(), "Campaigns", "Page header");
    }

    @Test(priority = 8, description = "TC_02 - Campaign list table headers and their order",
            dependsOnMethods = "testTC01_NavigateToCampaigns")
    public void testTC02_VerifyTableHeaders() {
        List<String> headers = campaignPage.getTableHeaders();
        ExtentReportManager.logInfo("Headers shown: " + headers);
        Assert.assertEquals(headers, RCSCampaignTestHelper.EXPECTED_LIST_HEADERS, "Campaign list headers / order");
    }

    @Test(priority = 9, description = "TC_03 - Search by an existing campaign name, then clear the search",
            dependsOnMethods = { "testTC01_NavigateToCampaigns", "testTC02_VerifyTableHeaders" }, alwaysRun = true)
    public void testTC03_SearchCampaign() {
        requireCampaignList();
        existingCampaignName = helper.pickListedCampaignName();
        if (existingCampaignName == null) {
            throw new SkipException("No campaign is listed to search for");
        }
        SearchResult result = helper.searchAndClear(existingCampaignName);
        Assert.assertTrue(result.namesListed().stream().anyMatch(n -> n.equalsIgnoreCase(existingCampaignName)),
                "Campaign '" + existingCampaignName + "' not found by its name: " + result.namesListed());
        Assert.assertTrue(result.namesListed().stream()
                        .allMatch(n -> n.toLowerCase().contains(existingCampaignName.toLowerCase())),
                "Unrelated campaigns still listed for '" + existingCampaignName + "': " + result.namesListed());
        Assert.assertEquals(campaignPage.getSearchText(), "", "Search box after clearing");
        Assert.assertEquals(result.rowsAfterClear(), result.rowsFull(), "Rows after clearing the search");
    }

    @Test(priority = 10, description = "TC_04 - Download the campaign list (file saved, not empty, CSV)",
            dependsOnMethods = { "testTC01_NavigateToCampaigns", "testTC03_SearchCampaign" }, alwaysRun = true)
    public void testTC04_DownloadCampaignList() throws Exception {
        requireCampaignList();
        Assert.assertTrue(campaignPage.isDownloadButtonEnabled(), "Download button is not clickable");
        DownloadResult download = helper.downloadCampaignList();
        Assert.assertTrue(download.file().exists(), "Downloaded file not found: " + download.file());
        Assert.assertTrue(download.size() > 0, "Downloaded file is empty: " + download.file());
        Assert.assertTrue(download.file().getName().toLowerCase().endsWith(".csv"),
                "Downloaded file is not a CSV: " + download.file().getName());
        Assert.assertTrue(download.headerColumns().contains("Name") && download.headerColumns().contains("Status"),
                "Downloaded CSV header has no Name / Status column: " + download.headerColumns());
    }

    @Test(priority = 11, description = "TC_05 - Filter: select operator Jio and Apply",
            dependsOnMethods = { "testTC01_NavigateToCampaigns", "testTC04_DownloadCampaignList" }, alwaysRun = true)
    public void testTC05_FilterByOperatorJio() {
        requireCampaignList();
        String applied = helper.applyOperatorFilter(OPERATOR);
        List<String> chips = campaignPage.getAppliedFilterChips();
        Assert.assertTrue(chips.stream().anyMatch(c -> c.toLowerCase().contains(applied.toLowerCase())),
                "No applied-filter chip for '" + applied + "': " + chips);
    }

    @Test(priority = 12, description = "TC_06 - List after the Jio filter: only Jio campaigns, or the empty state",
            dependsOnMethods = "testTC05_FilterByOperatorJio")
    public void testTC06_VerifyJioFilteredList() {
        try {
            List<CampaignRow> rows = campaignPage.getRows();
            if (rows.isEmpty()) {
                Assert.assertTrue(campaignPage.isNoResultsDisplayed(),
                        "Filtered list shows neither rows nor 'No Results Found'");
                ExtentReportManager.logInfo("No campaign for operator " + OPERATOR + " - empty state shown");
                return;
            }
            List<String> operators = rows.stream().map(CampaignRow::operator).toList();
            ExtentReportManager.logInfo(rows.size() + " campaign(s) for " + OPERATOR + ": " + operators);
            Assert.assertTrue(operators.stream().allMatch(o -> o.equalsIgnoreCase(OPERATOR)),
                    "Operator filter '" + OPERATOR + "' listed other operators: " + operators);
        } finally {
            campaignPage.clearAllFiltersIfApplied();
        }
    }

    // ==================== Module B - Setup Campaign ====================

    @Test(priority = 13, description = "TC_07 - Setup Campaign opens 'Setup Campaign'",
            dependsOnMethods = { "testTC01_NavigateToCampaigns", "testTC06_VerifyJioFilteredList" }, alwaysRun = true)
    public void testTC07_OpenSetupCampaign() {
        requireCampaignList();
        // The template check (TC_12) needs the Templates list, which cannot be read once the form is open
        helper.snapshotTemplateList();
        String header = helper.openSetupCampaign();
        Assert.assertTrue(campaignPage.isDisplayed(CampaignPageLocators.SETUP_PAGE_HEADER), "Setup Campaign form is not shown");
        Assert.assertEquals(header, "Setup Campaign", "Setup page header");
    }

    @Test(priority = 14, description = "TC_08 - Campaign name: unique five-digit name, required, duplicate name",
            dependsOnMethods = "testTC07_OpenSetupCampaign")
    public void testTC08_CampaignNameValidation() {
        NameValidation check = helper.validateCampaignNameRules(existingCampaignName);
        campaignName = check.generatedName();
        ExtentReportManager.logInfo("Campaign name: " + campaignName);

        Assert.assertTrue(campaignName.matches("\\d{5}"), "Generated name is not exactly 5 digits: " + campaignName);
        Assert.assertTrue(check.requiredMessages().stream().anyMatch(m -> m.toLowerCase().contains("required")),
                "No 'required' message for an empty campaign name: " + check.requiredMessages());
        if (check.duplicateTried() != null) {
            Assert.assertTrue(check.duplicateRejected(), "Existing name '" + check.duplicateTried()
                    + "' accepted (messages " + check.duplicateMessages() + ")");
            ExtentReportManager.logInfo("Duplicate name rejected: " + check.duplicateMessages());
        } else {
            ExtentReportManager.logWarning("No existing campaign listed - duplicate-name check not run");
        }
        Assert.assertTrue(check.generatedAccepted(),
                "Generated name '" + campaignName + "' not accepted: " + check.generatedErrors());
    }

    @Test(priority = 15, description = "TC_09 - Category Transactional (Promotional when it has no assistant) and assistant",
            dependsOnMethods = "testTC08_CampaignNameValidation")
    public void testTC09_SelectCategoryAndAssistant() {
        selection = helper.selectCategoryAndAssistant();
        if (selection == null) {
            throw new SkipException("No campaign category offers an assistant - the campaign cannot be set up");
        }
        if (!selection.categoriesWithoutAssistant().isEmpty()) {
            ExtentReportManager.logInfo("No assistant for " + selection.categoriesWithoutAssistant() + " - used "
                    + selection.category());
        }
        Assert.assertTrue(campaignPage.getSelectedCategory().equalsIgnoreCase(selection.category()),
                "Selected category: " + campaignPage.getSelectedCategory());
        Assert.assertTrue(campaignPage.getSelectedAssistant().equalsIgnoreCase(selection.assistantOption()),
                "Selected assistant: '" + campaignPage.getSelectedAssistant() + "', expected '"
                        + selection.assistantOption() + "'");
    }

    // ==================== Module C - Contacts ====================

    @Test(priority = 16, description = "TC_10 - Import the contacts CSV and choose the mobile number column",
            dependsOnMethods = "testTC09_SelectCategoryAndAssistant")
    public void testTC10_ImportContacts() {
        contactsCsv = helper.readContactsCsv();
        ExtentReportManager.logInfo("CSV " + contactsCsv.file().getName() + ": columns " + contactsCsv.headers()
                + ", mobile column '" + contactsCsv.mobileHeader() + "', " + contactsCsv.dataRows() + " rows, "
                + contactsCsv.validNumbers() + " valid numbers, invalid " + contactsCsv.invalidMasked());
        if (!contactsCsv.usable()) {
            throw new SkipException("Contacts CSV cannot be used (" + contactsCsv.file() + "): " + contactsCsv.problem());
        }
        importResult = helper.importContacts();
        Assert.assertTrue(importResult.error().isEmpty(), "Column '" + importResult.columnChosen()
                + "' rejected as mobile number column: " + importResult.error());
        Assert.assertTrue(importResult.columnChosen().replaceAll("\\s+", "")
                        .equalsIgnoreCase(contactsCsv.mobileHeader().replaceAll("\\s+", "")),
                "Mobile column chosen '" + importResult.columnChosen() + "', CSV header '" + contactsCsv.mobileHeader() + "'");

        UploadSummary summary = importResult.summary();
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(summary.fileName(), contactsCsv.file().getName(), "Uploaded file shown in the form");
        soft.assertTrue(summary.mobileColumn().equalsIgnoreCase(importResult.columnChosen()),
                "Mobile column shown in the form: " + summary.mobileColumn());
        soft.assertEquals(summary.total(), contactsCsv.dataRows(), "Total Records");
        soft.assertEquals(summary.valid(), contactsCsv.uniqueValidNumbers(), "Valid Records (unique valid numbers in the CSV)");
        soft.assertAll();
    }

    // ==================== Module D - Template ====================

    @Test(priority = 17, description = "TC_11 - Choose Template opens the template list",
            dependsOnMethods = "testTC10_ImportContacts")
    public void testTC11_OpenChooseTemplate() {
        Assert.assertTrue(campaignPage.isChooseTemplateEnabled(),
                "Choose Template is disabled after category, assistant and contacts were set");
        offeredTemplates = helper.openTemplateDrawer();
        Assert.assertTrue(campaignPage.isDisplayed(CampaignPageLocators.OPEN_TEMPLATE_DRAWER)
                        || !offeredTemplates.isEmpty(), "Template list (Insert Template) did not open");
    }

    @Test(priority = 18, description = "TC_12 - Only approved templates of the selected assistant are offered",
            dependsOnMethods = "testTC11_OpenChooseTemplate")
    public void testTC12_OnlyApprovedTemplatesOfAssistant() {
        TemplateCheck check = helper.checkOfferedTemplates(offeredTemplates);
        if (check.offered().isEmpty()) {
            ExtentReportManager.logWarning("No template offered for " + selection.assistantOption());
            return;
        }
        SoftAssert soft = new SoftAssert();
        soft.assertTrue(check.notApproved().isEmpty(), "Templates offered that are not approved: " + check.notApproved());
        soft.assertTrue(check.otherAssistant().isEmpty(),
                "Templates offered of another assistant than " + selection.assistantName() + ": " + check.otherAssistant());
        soft.assertTrue(check.notInTemplateList().isEmpty(),
                "Templates offered that the Templates list does not show: " + check.notInTemplateList());
        soft.assertAll();
    }

    @Test(priority = 19, description = "TC_13 - Select an approved template (Plain Text / Rich Text / Rich Card / Carousel)",
            dependsOnMethods = "testTC12_OnlyApprovedTemplatesOfAssistant")
    public void testTC13_SelectApprovedTemplate() {
        chosenTemplate = helper.chooseApprovedTemplate(offeredTemplates);
        if (chosenTemplate == null) {
            throw new SkipException("No approved template of a supported type for " + selection.assistantOption()
                    + " (offered: " + offeredTemplates + ")");
        }
        ExtentReportManager.logInfo("Template: " + chosenTemplate.name() + " ("
                + RCSCampaignTestHelper.displayType(chosenTemplate.type()) + ")");
        Assert.assertEquals(campaignPage.getSelectedTemplateName(), chosenTemplate.name(), "Template set in the form");
    }

    // ==================== Module E - Mandatory fields and capability check ====================

    @Test(priority = 20, description = "TC_14 - Mandatory fields for the template type: Send only when all are filled",
            dependsOnMethods = "testTC13_SelectApprovedTemplate")
    public void testTC14_MandatoryFields() {
        int variables = campaignPage.getVariableCount();
        ExtentReportManager.logInfo(RCSCampaignTestHelper.displayType(chosenTemplate.type()) + " template '"
                + chosenTemplate.name() + "' - mandatory: Campaign Name, Category, Assistant, Contacts (mobile column), "
                + "Template, " + variables + " variable(s)");
        if (variables > 0) {
            Assert.assertFalse(campaignPage.isSendEnabled(), "Send enabled while template variables are not mapped");
            List<String> mapped = helper.mapTemplateVariables();
            Assert.assertTrue(mapped.stream().noneMatch(String::isEmpty), "Variables left unmapped: " + mapped);
        }
        Assert.assertTrue(campaignPage.isSendEnabled(), "Send disabled with all mandatory fields filled");

        campaignPage.clearCampaignName();
        List<String> errors = campaignPage.waitForCampaignNameErrors(Duration.ofSeconds(5));
        Assert.assertFalse(campaignPage.isSendEnabled(), "Send enabled without a campaign name");
        Assert.assertTrue(errors.stream().anyMatch(e -> e.toLowerCase().contains("required")),
                "No 'required' message for the campaign name: " + errors);
        campaignPage.enterCampaignName(campaignName);
        campaignPage.waitForCampaignNameErrors(Duration.ofSeconds(8));
        Assert.assertTrue(campaignPage.isSendEnabled(), "Send disabled after the campaign name was restored");
    }

    @Test(priority = 21, description = "TC_15 - Check RCS Capability toggle ON", dependsOnMethods = "testTC14_MandatoryFields")
    public void testTC15_EnableCapabilityCheck() {
        String dialog = campaignPage.enableCapabilityCheck();
        if (!dialog.isEmpty()) {
            ExtentReportManager.logInfo("Confirmation: " + dialog);
        }
        Assert.assertTrue(campaignPage.isToggleOn(CampaignPageLocators.TOGGLE_CAPABILITY_CHECK),
                "Check RCS Capability is not ON");
        Assert.assertTrue(campaignPage.isSendEnabled(), "Send disabled after the capability check was enabled");
    }

    // ==================== Module F - Save Draft ====================

    @Test(priority = 22, description = "TC_16 - Save Draft: back to the list, campaign listed as Draft",
            dependsOnMethods = "testTC15_EnableCapabilityCheck")
    public void testTC16_SaveDraft() {
        draftForm = helper.readForm();
        ExtentReportManager.logInfo("Form before Save Draft: " + draftForm);
        ActionResult result = campaignPage.saveDraft();
        Assert.assertTrue(result.success(), "Save Draft failed: " + result.message());
        ExtentReportManager.logInfo("Save Draft: " + result.message());

        draftRow = helper.findInList(campaignName);
        Assert.assertNotNull(draftRow, "Campaign '" + campaignName + "' not listed after Save Draft");
        ExtentReportManager.logInfo("Listed: " + draftRow);
        Assert.assertEquals(draftRow.status(), "Draft", "Status after Save Draft");
        Assert.assertTrue(draftRow.assistant().toLowerCase().contains(selection.assistantName().toLowerCase()),
                "Assistant listed: " + draftRow.assistant());
    }

    // ==================== Module G - Edit and Send ====================

    @Test(priority = 23, description = "TC_17 - Edit (three-dot menu): every value saved is retained",
            dependsOnMethods = "testTC16_SaveDraft")
    public void testTC17_EditRetainsValues() {
        helper.openEdit(campaignName);
        CampaignForm editForm = helper.readForm();
        ExtentReportManager.logInfo("Edit form: " + editForm);
        List<String> differences = RCSCampaignTestHelper.formDifferences(draftForm, editForm, true);
        Assert.assertTrue(differences.isEmpty(), "Values not retained on Edit: " + differences);
    }

    @Test(priority = 24, description = "TC_18 - Send the campaign: no longer Draft in the list",
            dependsOnMethods = "testTC17_EditRetainsValues")
    public void testTC18_SendCampaign() {
        Assert.assertTrue(campaignPage.isSendEnabled(), "Send is disabled on Edit");
        ActionResult result = campaignPage.send();
        Assert.assertTrue(result.success(), "Send failed: " + result.message());
        ExtentReportManager.logInfo("Send: " + result.message());

        CampaignRow row = helper.findInList(campaignName);
        Assert.assertNotNull(row, "Campaign '" + campaignName + "' not listed after Send");
        ExtentReportManager.logInfo("Listed: " + row);
        sentCampaignName = campaignName;
        sentStatus = row.status();
        Assert.assertNotEquals(row.status(), "Draft", "Status after Send");
    }

    // ==================== Module H - Status ====================

    @Test(priority = 25, description = "TC_19 - Status after Send is In Progress / Pending / Failed / Completed",
            dependsOnMethods = "testTC18_SendCampaign")
    public void testTC19_StatusAfterSend() {
        Assert.assertTrue(RCSCampaignTestHelper.isSentStatus(sentStatus),
                "Status after Send: '" + sentStatus + "' (expected one of " + RCSCampaignTestHelper.SENT_STATUSES + ")");
    }

    @Test(priority = 26, description = "TC_20 - Refresh (up to 10 times) until Failed or Completed",
            dependsOnMethods = "testTC19_StatusAfterSend")
    public void testTC20_RefreshUntilFinalStatus() {
        StatusPoll poll = helper.pollUntilFinalStatus(sentCampaignName);
        ExtentReportManager.logInfo("Statuses seen: " + poll.statusesSeen() + " after " + poll.refreshes() + " refresh(es)");
        sentStatus = poll.finalStatus();
        Assert.assertTrue(poll.reachedFinal(), "Campaign '" + sentCampaignName + "' still '" + poll.finalStatus()
                + "' after " + poll.refreshes() + " refreshes");
    }

    // ==================== Module I - Date filter ====================

    @Test(priority = 27, description = "TC_21 - 'Last 7 Days' lists only campaigns of the last 7 days",
            dependsOnMethods = { "testTC01_NavigateToCampaigns", "testTC20_RefreshUntilFinalStatus" }, alwaysRun = true)
    public void testTC21_FilterLast7Days() {
        requireCampaignList();
        DateFilterResult result = helper.filterLast7Days();
        Assert.assertNotNull(result.shownFrom(), "Date range input does not show a readable range");
        Assert.assertEquals(result.shownTo(), result.today(), "Range end (today in " + result.zone() + ")");
        Assert.assertEquals(result.shownFrom(), result.today().minusDays(6), "Range start (today - 6 days)");
        Assert.assertTrue(result.startedBeforeRange().isEmpty(),
                "Campaigns started before " + result.shownFrom() + " listed: " + result.startedBeforeRange());
        if (result.rows().isEmpty()) {
            Assert.assertTrue(campaignPage.isNoResultsDisplayed(), "List shows neither rows nor 'No Results Found'");
            Assert.assertNull(sentCampaignName, "Campaign '" + sentCampaignName + "' sent today is not listed");
        } else if (sentCampaignName != null) {
            Assert.assertTrue(result.rows().stream().anyMatch(r -> r.name().equals(sentCampaignName)),
                    "Campaign '" + sentCampaignName + "' sent today is not listed for Last 7 Days");
        }
    }

    // ==================== Module J - View ====================

    @Test(priority = 28, description = "TC_22 - View: name as listed, Submitted count vs valid numbers in the CSV",
            dependsOnMethods = { "testTC01_NavigateToCampaigns", "testTC21_FilterLast7Days" }, alwaysRun = true)
    public void testTC22_ViewCampaign() {
        requireCampaignList();
        if (sentCampaignName == null) {
            throw new SkipException("No campaign was sent in this run (TC_18) to view");
        }
        CampaignRow row = helper.openView(sentCampaignName);
        Assert.assertNotNull(row, "Campaign '" + sentCampaignName + "' not listed");
        viewOpened = true;
        Map<String, String> info = campaignPage.getViewInfo();
        Map<String, String> analytics = campaignPage.getViewAnalytics();
        ExtentReportManager.logInfo("Overview: " + info);
        ExtentReportManager.logInfo("Analytics: " + analytics + " (Submitted is not Delivered - delivery is reported separately)");

        Assert.assertEquals(info.get("Campaign Name"), row.name(), "Campaign Name on View vs list");
        Assert.assertTrue(analytics.containsKey("Submitted"), "No Submitted count on View: " + analytics);
        int valid = contactsCsv != null ? contactsCsv.uniqueValidNumbers() : -1;
        Assert.assertEquals(Integer.parseInt(analytics.get("Submitted").replaceAll("[^0-9]", "")), valid,
                "Submitted vs valid (unique) numbers in the CSV");
    }

    // ==================== Module K - Export ====================

    @Test(priority = 29, description = "TC_23 - Export Campaign Report opens Create New Report, prefilled",
            dependsOnMethods = "testTC22_ViewCampaign")
    public void testTC23_ExportCampaignReport() {
        Assert.assertTrue(viewOpened, "Campaign View is not open");
        campaignPage.clickExportCampaignReport();
        String header = campaignPage.getReportHeaderText();
        Map<String, String> values = campaignPage.getReportFormValues();
        ExtentReportManager.logInfo("Create New Report: " + values + " | " + campaignPage.getCurrentUrl());
        try {
            Assert.assertEquals(header, "Create New Report", "Report page header");
            SoftAssert soft = new SoftAssert();
            soft.assertTrue(campaignPage.getCurrentUrl().contains("fromCampaignExport=true"),
                    "Not opened from the campaign export: " + campaignPage.getCurrentUrl());
            soft.assertEquals(values.get("Report Type"), "Campaign", "Report Type");
            soft.assertTrue(values.get("Campaign List").contains(sentCampaignName),
                    "Campaign List: '" + values.get("Campaign List") + "'");
            soft.assertTrue(values.get("Category").equalsIgnoreCase(selection.category()),
                    "Category: '" + values.get("Category") + "', campaign category " + selection.category());
            soft.assertTrue(values.get("Operator").equalsIgnoreCase(OPERATOR), "Operator: '" + values.get("Operator") + "'");
            soft.assertFalse(values.get("Date Range").isEmpty(), "Date range is empty");
            soft.assertAll();
        } finally {
            // The report is not saved
            campaignPage.clickCancel();
        }
    }

    // ==================== Module L - Clone ====================

    @Test(priority = 30, description = "TC_24 - Clone a Completed campaign with a new five-digit name and send it",
            dependsOnMethods = { "testTC01_NavigateToCampaigns", "testTC23_ExportCampaignReport" }, alwaysRun = true)
    public void testTC24_CloneCompletedCampaign() {
        requireCampaignList();
        CloneResult clone = helper.cloneCompletedCampaign(sentCampaignName);
        if (clone == null) {
            throw new SkipException("No Completed campaign is listed to clone");
        }
        ExtentReportManager.logInfo("Cloned " + clone.source().name() + " (" + clone.source().status() + ") as "
                + clone.newName());
        Assert.assertEquals(clone.source().status(), "Completed", "Status of the campaign cloned");
        Assert.assertTrue(clone.newName().matches("\\d{5}"), "Clone name is not 5 digits: " + clone.newName());
        Assert.assertNotEquals(clone.newName(), clone.source().name(), "Clone reuses the original name");

        SoftAssert soft = new SoftAssert();
        soft.assertTrue(clone.nameEmptyOnOpen(), "Clone form did not start with an empty name");
        soft.assertTrue(clone.duplicateRejected() && clone.sendDisabledForDuplicate(),
                "Original name accepted on the clone (invalid=" + clone.duplicateRejected() + ", Send disabled="
                        + clone.sendDisabledForDuplicate() + ", messages " + clone.duplicateMessages() + ")");
        CampaignForm form = clone.form();
        soft.assertEquals(form.name(), clone.newName(), "Clone name in the form");
        soft.assertFalse(form.category().isEmpty(), "Category not copied");
        soft.assertFalse(form.assistant().isEmpty(), "Assistant not copied");
        soft.assertTrue(form.validRecords() > 0, "No valid contacts copied (" + form.validRecords() + ")");
        soft.assertFalse(form.template().isEmpty(), "Template not copied");
        soft.assertTrue(form.variables().stream().noneMatch(String::isEmpty), "Variables not copied: " + form.variables());
        if (clone.source().name().equals(sentCampaignName) && draftForm != null) {
            soft.assertEquals(form.capabilityCheck(), draftForm.capabilityCheck(), "Check RCS Capability copied");
        }
        soft.assertAll();

        Assert.assertNotNull(clone.send(), "Send is disabled on the clone form");
        Assert.assertTrue(clone.send().success(), "Sending the clone failed: " + clone.send().message());
        Assert.assertNotNull(clone.listed(), "Clone '" + clone.newName() + "' not listed after Send");
        ExtentReportManager.logInfo("Clone listed: " + clone.listed());
        Assert.assertTrue(RCSCampaignTestHelper.isSentStatus(clone.listed().status()),
                "Clone status: '" + clone.listed().status() + "'");
    }

    // ==================== Logout ====================

    @Test(priority = 31, description = "Logout from RCS portal",
            dependsOnMethods = { "testValidateRCSPortalRedirection", "testTC24_CloneCompletedCampaign" }, alwaysRun = true)
    public void testLogoutFromRCSPortal() {
        requireCampaignList();
        helper.logoutFromRCSPortal();
        Assert.assertTrue(helper.isLoggedOut(), "Logout from RCS Portal failed");
        helper.closeRCSPortalAndSwitchBack();
    }
}
