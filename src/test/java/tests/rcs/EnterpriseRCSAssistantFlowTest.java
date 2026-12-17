package tests.rcs;

import base.BaseTest;
import helpers.RCSAssistantTestHelper;
import helpers.RCSAssistantTestHelper.ContactEditResult;
import helpers.RCSAssistantTestHelper.FilterResult;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import pages.rcs.AssistantsPage;
import utils.ScreenshotUtil;

/**
 * RCS Assistant flow (one continuous scenario, 21 tests):
 * Enterprise login -> Services -> RCS SSO -> list headers -> create assistant -> Pending status -> search ->
 * download -> filters -> view -> edit -> edit contact details -> logout.
 *
 * Tests only call steps and assert. Multi-step flows and shared state are in {@link RCSAssistantTestHelper},
 * page actions in {@link AssistantsPage}, locators in AssistantsPageLocators.
 */
public class EnterpriseRCSAssistantFlowTest extends BaseTest {

    private RCSAssistantTestHelper helper;
    private AssistantsPage assistantsPage;

    // Shared across the steps of the flow
    private String createdAssistantName;
    private String updatedAssistantName;

    @BeforeClass
    public void setupPages() {
        helper = new RCSAssistantTestHelper(driver);
        assistantsPage = helper.getAssistantsPage();
        retainSession = true; // one continuous flow - stop BaseTest navigating back to login before each test
    }

    // ==================== Enterprise portal -> RCS portal ====================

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
        int activeRow = helper.identifyActiveServiceAccount();
        Assert.assertTrue(activeRow >= 1, "No active service account found for RCS");
    }

    @Test(priority = 5, description = "Perform SSO to RCS Portal", dependsOnMethods = "testIdentifyActiveServiceAccount")
    public void testPerformSSO() {
        Assert.assertTrue(helper.performSSO(), "SSO to RCS Portal failed");
    }

    @Test(priority = 6, description = "Validate RCS Portal redirection", dependsOnMethods = "testPerformSSO")
    public void testValidateRCSPortalRedirection() {
        Assert.assertTrue(helper.validateRCSPortalRedirection(), "Did not land on RCS Portal correctly");
    }

    // ==================== Manage Assistants list ====================

    @Test(priority = 7, description = "Navigate to Manage Assistants", dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testManageAssistantsNavigation() {
        helper.navigateToManageAssistants();
        Assert.assertTrue(assistantsPage.isOnAssistantList(), "Manage Assistants list is not shown");
    }

    @Test(priority = 8, description = "Verify Manage Assistants table headers (or the no-data message)", dependsOnMethods = "testManageAssistantsNavigation")
    public void testVerifyAssistantTableHeaders() {
        assistantsPage.waitForListOrNoData();
        if (!assistantsPage.isNoAssistantMessageDisplayed()) {
            Assert.assertTrue(assistantsPage.verifyAssistantHeaders(), "Not all assistant table headers are displayed");
        }
    }

    // ==================== Add New Assistant ====================

    @Test(priority = 9, description = "Add New Assistant - Fill Basic Details", dependsOnMethods = "testManageAssistantsNavigation")
    public void testAddNewAssistantBasicDetails() {
        createdAssistantName = assistantsPage.startNewAssistantWithBasicDetails();
        Assert.assertFalse(createdAssistantName == null || createdAssistantName.isEmpty(),
                "Assistant name should not be empty");
    }

    @Test(priority = 10, description = "Upload Branding Images", dependsOnMethods = "testAddNewAssistantBasicDetails")
    public void testBrandingSection() {
        assistantsPage.uploadBrandingImagesAndNext();
        ScreenshotUtil.captureScreenshot(driver, "afterBrandingSection");
    }

    @Test(priority = 11, description = "Fill Contact Details and Submit", dependsOnMethods = "testBrandingSection")
    public void testContactSection() {
        assistantsPage.fillContactAndVerificationAndSubmit(); // waits for the Done step's success message
        ScreenshotUtil.captureScreenshot(driver, "afterContactSection");
    }

    @Test(priority = 12, description = "Validate Pending Status after creation", dependsOnMethods = "testContactSection")
    public void testPostCreationStatusValidation() {
        String status = helper.getAssistantStatus(createdAssistantName).toLowerCase();
        Assert.assertTrue(status.contains("pending") || status.contains("approval") || status.contains("submitted"),
                "Expected Pending status, but got: " + status);
    }

    // ==================== Search, download, filters ====================

    @Test(priority = 13, description = "Search for Assistant", dependsOnMethods = "testPostCreationStatusValidation")
    public void testSearchFunctionality() {
        Assert.assertTrue(helper.searchByNamePrefixAndValidate(createdAssistantName),
                "Search results do not match search text");
    }

    @Test(priority = 14, description = "Download Assistant List", dependsOnMethods = "testSearchFunctionality")
    public void testDownloadAssistantList() {
        Assert.assertTrue(assistantsPage.downloadAssistantList(), "Download was not triggered");
    }

    @Test(priority = 15, description = "Filter by Pending Status", dependsOnMethods = "testDownloadAssistantList")
    public void testFilterPendingStatus() {
        FilterResult result = helper.filterByStatus("Pending");
        Assert.assertTrue(result.rowCount() > 0 || result.noDataShown(),
                "Filtered list shows neither rows nor the no-data message");
        Assert.assertTrue(result.statuses().stream().allMatch(s -> s.toLowerCase().contains("pending")),
                "Pending filter listed other statuses: " + result.statuses());
    }

    // TestNG orders by dependencies before priority: depending only on testManageAssistantsNavigation let this
    // run in the middle of the Add New Assistant wizard (between Basic Details and Branding), and its return to the
    // list threw the half-filled form away - Branding then failed on #coverImg. Depending on testFilterPendingStatus
    // keeps it in its place; alwaysRun keeps it running when the creation chain fails, as before.
    @Test(priority = 16, description = "Filter by Last 30 Days and a random status", dependsOnMethods = {
            "testManageAssistantsNavigation", "testFilterPendingStatus" }, alwaysRun = true)
    public void testFilterByDateRangeAndStatus() {
        FilterResult result = helper.filterByLast30DaysAndRandomStatus();
        Assert.assertTrue(result.rowCount() > 0 || result.noDataShown(),
                "Filtered list (Last 30 Days / " + result.status() + ") shows neither rows nor the no-data message");
    }

    // ==================== View / Edit ====================

    @Test(priority = 17, description = "View Assistant Details", dependsOnMethods = "testFilterPendingStatus")
    public void testViewAssistantDetails() {
        String listedName = helper.openAssistantView(createdAssistantName);
        String viewedName = assistantsPage.getViewedAssistantName();
        Assert.assertTrue(viewedName.equalsIgnoreCase(listedName),
                "Viewed assistant name '" + viewedName + "' does not match the selected record '" + listedName + "'");
    }

    @Test(priority = 18, description = "Edit Assistant", dependsOnMethods = "testViewAssistantDetails")
    public void testEditAssistant() {
        updatedAssistantName = helper.renameAssistant(createdAssistantName);
        Assert.assertNotNull(updatedAssistantName, "Updated name should not be null");
    }

    @Test(priority = 19, description = "Validate Post-Update Changes", dependsOnMethods = "testEditAssistant")
    public void testPostUpdateValidation() {
        // The list shows names in its own letter case - compare ignoring case
        String listedName = helper.waitForAssistantListed(updatedAssistantName);
        Assert.assertTrue(listedName.equalsIgnoreCase(updatedAssistantName),
                "New name not listed. Expected: " + updatedAssistantName + ", listed: " + listedName);
        Assert.assertFalse(assistantsPage.isAssistantListed(createdAssistantName),
                "Old name '" + createdAssistantName + "' is still listed after the update");
    }

    // Same reason as testFilterByDateRangeAndStatus: run after the main edit chain, not inside the create wizard.
    // alwaysRun keeps it running when that chain fails (it then edits the first listed assistant).
    @Test(priority = 20, description = "Edit name, phone and website; verify preview and stored values", dependsOnMethods = {
            "testManageAssistantsNavigation", "testPostUpdateValidation" }, alwaysRun = true)
    public void testEditAssistantContactDetails() {
        String target = updatedAssistantName != null ? updatedAssistantName : createdAssistantName;
        ContactEditResult result = helper.editNameAndContactDetails(target);
        updatedAssistantName = result.newName();

        Assert.assertTrue(result.previewShown(), "New business phone / website not shown in the phone preview");
        Assert.assertTrue(result.listedName().equalsIgnoreCase(result.newName()),
                "Assistant name was not updated. Expected: " + result.newName() + ", listed: " + result.listedName());
        Assert.assertEquals(result.storedPhone(), result.mobile(), "Business phone number was not updated");
        Assert.assertEquals(result.storedWebsite(), result.website(), "Business website was not updated");
    }

    // ==================== Logout ====================

    // Also waits for testEditAssistantContactDetails, so the logout can never run before it
    @Test(priority = 21, description = "Logout from RCS SSO workspace", dependsOnMethods = {
            "testPostUpdateValidation", "testEditAssistantContactDetails" })
    public void testLogoutFromRCSPortal() {
        assistantsPage.logoutFromRCSPortal();
        Assert.assertTrue(assistantsPage.isLoggedOut(), "Logout from RCS Portal failed");
        helper.closeRCSPortalAndSwitchBack();
    }
}
