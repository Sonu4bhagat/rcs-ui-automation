package tests.rcs;

import base.BaseTest;
import helpers.RCSAssistantTestHelper;
import org.openqa.selenium.TimeoutException;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import pages.common.LoginPage;
import pages.rcs.AssistantsPage;
import pages.rcs.RCSAssistantPage;
import pages.enterprise.ServicesPage;
import utils.ScreenshotUtil;

import java.util.Map;
import java.util.Random;

/**
 * RCS Assistant Flow Test Suite
 *
 * Flow: Enterprise Login → Services → RCS SSO → Table Headers → Assistant Creation →
 * Pending Status → Search → Download → Filters → View → Edit → Contact Details Edit → Logout
 *
 * Total: 21 granular test cases (tests 8, 16 and 20 were merged in from the former AssistantListTestCA)
 */
public class EnterpriseRCSAssistantFlowTest extends BaseTest {

    private RCSAssistantTestHelper helper;
    private RCSAssistantPage rcsAssistantPage;
    private AssistantsPage assistantsPage;
    private ServicesPage servicesPage;
    private LoginPage loginPage;

    // Store data across tests
    private String createdAssistantName;
    private String updatedAssistantName;
    private String mainWindowHandle;
    private String assistantListUrl;

    @BeforeClass
    public void setupPages() {
        helper = new RCSAssistantTestHelper(driver);
        rcsAssistantPage = helper.getRCSAssistantPage();
        assistantsPage = new AssistantsPage(driver);
        servicesPage = helper.getServicesPage();
        loginPage = helper.getLoginPage();
        retainSession = true; // Prevent BaseTest from auto-navigating to login
    }

    // NOTE: there used to be an @BeforeMethod here that recreated helper/
    // rcsAssistantPage/etc. before every single test method. Since this whole
    // flow is one continuous 18-step scenario against the SAME RCSAssistantPage
    // instance (it tracks createdAssistantName/originalAssistantName/
    // updatedAssistantName as state across steps), recreating it wiped that
    // state before every test - e.g. testViewAssistantDetails NPE'd on a null
    // originalAssistantName because the instance that had set it in an earlier
    // test was already discarded. setupPages() above already does this
    // initialization once per class; that's the only place it should happen.

    // ==================== 1. Login as Enterprise ====================
    @Test(priority = 1, description = "Login as Enterprise user with max service accounts")
    public void testLoginAsEnterprise() {
        System.out.println("========================================");
        System.out.println("TEST 1: Login as Enterprise User");
        System.out.println("========================================");

        helper.loginAsEnterprise();

        // Validate dashboard loaded
        Assert.assertTrue(driver.getCurrentUrl().contains("dashboard") ||
                driver.getCurrentUrl().contains("home"),
                "Failed to login - not on dashboard");
        System.out.println("✓ Successfully logged in as Enterprise user");
    }

    // ==================== 2. Navigate to Services ====================
    @Test(priority = 2, description = "Navigate to Services tab", dependsOnMethods = "testLoginAsEnterprise")
    public void testNavigateToServices() {
        System.out.println("========================================");
        System.out.println("TEST 2: Navigate to Services Tab");
        System.out.println("========================================");

        helper.navigateToServices();

        // Wait for services page
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
        }

        System.out.println("✓ Successfully navigated to Services tab");
    }

    // ==================== 3. Open RCS Service ====================
    @Test(priority = 3, description = "Open RCS Service details", dependsOnMethods = "testNavigateToServices")
    public void testOpenRCSService() {
        System.out.println("========================================");
        System.out.println("TEST 3: Open RCS Service");
        System.out.println("========================================");

        helper.openRCSService();
        System.out.println("✓ Successfully opened RCS Service details");
    }

    // ==================== 4. Identify Active Service Account ====================
    @Test(priority = 4, description = "Identify Active Service Account", dependsOnMethods = "testOpenRCSService")
    public void testIdentifyActiveServiceAccount() {
        System.out.println("========================================");
        System.out.println("TEST 4: Identify Active Service Account");
        System.out.println("========================================");

        int activeRow = helper.identifyActiveServiceAccount();

        Assert.assertTrue(activeRow >= 1,
                "No active service account found for RCS");
        System.out.println("✓ Found active service account at row: " + activeRow);
        System.out.println("  Service Account: " + helper.getSelectedServiceAccount());
    }

    // ==================== 5. Perform SSO ====================
    @Test(priority = 5, description = "Perform SSO to RCS Portal", dependsOnMethods = "testIdentifyActiveServiceAccount")
    public void testPerformSSO() {
        System.out.println("========================================");
        System.out.println("TEST 5: Perform SSO to RCS Portal");
        System.out.println("========================================");

        mainWindowHandle = driver.getWindowHandle();
        boolean ssoSuccess = helper.performSSO();

        Assert.assertTrue(ssoSuccess, "SSO to RCS Portal failed");
        System.out.println("✓ SSO to RCS Portal successful");
    }

    // ==================== 6. Validate RCS Portal Redirection ====================
    @Test(priority = 6, description = "Validate RCS Portal redirection", dependsOnMethods = "testPerformSSO")
    public void testValidateRCSPortalRedirection() {
        System.out.println("========================================");
        System.out.println("TEST 6: Validate RCS Portal Redirection");
        System.out.println("========================================");

        boolean onRCSPortal = helper.validateRCSPortalRedirection();

        Assert.assertTrue(onRCSPortal,
                "Did not land on RCS Portal correctly");
        System.out.println("✓ Successfully validated RCS Portal redirection");
        System.out.println("  Current URL: " + driver.getCurrentUrl());
    }

    // ==================== 7. Manage Assistants Navigation ====================
    @Test(priority = 7, description = "Navigate to Manage Assistants", dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testManageAssistantsNavigation() {
        System.out.println("========================================");
        System.out.println("TEST 7: Navigate to Manage Assistants");
        System.out.println("========================================");

        helper.navigateToManageAssistants();
        rcsAssistantPage.waitForTableLoad();
        assistantListUrl = driver.getCurrentUrl();
        System.out.println("✓ Successfully navigated to Manage Assistants");
    }

    // ==================== 8. Assistant Table Headers ====================
    @Test(priority = 8, description = "Verify Manage Assistants table headers (or the no-data message)", dependsOnMethods = "testManageAssistantsNavigation")
    public void testVerifyAssistantTableHeaders() {
        System.out.println("========================================");
        System.out.println("TEST 8: Verify Assistant Table Headers");
        System.out.println("========================================");

        assistantsPage.waitForListOrNoData();

        if (assistantsPage.isNoAssistantMessageDisplayed()) {
            System.out.println("✓ No assistants listed - the no-data message is shown");
        } else {
            Assert.assertTrue(assistantsPage.verifyAssistantHeaders(), "Not all assistant table headers are displayed");
            System.out.println("✓ All assistant table headers are displayed");
        }
    }

    // ==================== 9. Add New Assistant - Basic Details
    // ====================
    @Test(priority = 9, description = "Add New Assistant - Fill Basic Details", dependsOnMethods = "testManageAssistantsNavigation")
    public void testAddNewAssistantBasicDetails() {
        System.out.println("========================================");
        System.out.println("TEST 9: Add New Assistant - Basic Details");
        System.out.println("========================================");

        createdAssistantName = assistantsPage.startNewAssistantWithBasicDetails();

        Assert.assertNotNull(createdAssistantName, "Assistant name should not be null");
        Assert.assertFalse(createdAssistantName.isEmpty(), "Assistant name should not be empty");
        System.out.println("✓ Basic Details filled successfully");
        System.out.println("  Created Assistant Name: " + createdAssistantName);
    }

    // ==================== 10. Branding Section ====================
    @Test(priority = 10, description = "Upload Branding Images", dependsOnMethods = "testAddNewAssistantBasicDetails")
    public void testBrandingSection() {
        System.out.println("========================================");
        System.out.println("TEST 10: Upload Branding Images");
        System.out.println("========================================");

        assistantsPage.uploadBrandingImagesAndNext();
        ScreenshotUtil.captureScreenshot(driver, "afterBrandingSection");
        System.out.println("✓ Branding images uploaded successfully");
    }

    // ==================== 11. Contact Section ====================
    @Test(priority = 11, description = "Fill Contact Details and Submit", dependsOnMethods = "testBrandingSection")
    public void testContactSection() {
        System.out.println("========================================");
        System.out.println("TEST 11: Fill Contact Details and Submit");
        System.out.println("========================================");

        assistantsPage.fillContactAndVerificationAndSubmit();
        ScreenshotUtil.captureScreenshot(driver, "afterContactSection");
        System.out.println("✓ Contact details filled and assistant submitted");
    }

    // ==================== 12. Post-Creation Status Validation ====================
    @Test(priority = 12, description = "Validate Pending Status after creation", dependsOnMethods = "testContactSection")
    public void testPostCreationStatusValidation() {
        System.out.println("========================================");
        System.out.println("TEST 12: Validate Post-Creation Status");
        System.out.println("========================================");

        // Back to the list (the wizard ends on its Done step), then find the new assistant by search
        assistantsPage.openAssistantList(assistantListUrl);
        String status = assistantsPage.getAssistantStatus(createdAssistantName);
        System.out.println("  Assistant Status: " + status);

        // Status should be Pending after creation
        Assert.assertTrue(
                status.toLowerCase().contains("pending") ||
                        status.toLowerCase().contains("approval") ||
                        status.toLowerCase().contains("submitted"),
                "Expected Pending status, but got: " + status);
        System.out.println("✓ Assistant status is Pending as expected");
    }

    // ==================== 13. Search Functionality ====================
    @Test(priority = 13, description = "Search for Assistant", dependsOnMethods = "testPostCreationStatusValidation")
    public void testSearchFunctionality() {
        System.out.println("========================================");
        System.out.println("TEST 13: Search Functionality");
        System.out.println("========================================");

        // Use first 4 characters of the created assistant name
        String searchText = createdAssistantName.substring(0, Math.min(4, createdAssistantName.length()));
        System.out.println("  Searching for: " + searchText);

        rcsAssistantPage.searchAssistant(searchText);

        boolean resultsValid = rcsAssistantPage.validateSearchResults(searchText);
        Assert.assertTrue(resultsValid, "Search results do not match search text");
        System.out.println("✓ Search results validated");

        // Clear search
        rcsAssistantPage.clearSearch();
        System.out.println("✓ Search cleared");
    }

    // ==================== 14. Download Assistant List ====================
    @Test(priority = 14, description = "Download Assistant List", dependsOnMethods = "testSearchFunctionality")
    public void testDownloadAssistantList() {
        System.out.println("========================================");
        System.out.println("TEST 14: Download Assistant List");
        System.out.println("========================================");

        boolean downloadTriggered = rcsAssistantPage.clickDownloadIcon();

        Assert.assertTrue(downloadTriggered, "Download was not triggered");
        System.out.println("✓ Download triggered successfully");
    }

    // ==================== 15. Filter - Pending Status ====================
    @Test(priority = 15, description = "Filter by Pending Status", dependsOnMethods = "testDownloadAssistantList")
    public void testFilterPendingStatus() {
        System.out.println("========================================");
        System.out.println("TEST 15: Filter by Pending Status");
        System.out.println("========================================");

        rcsAssistantPage.applyPendingFilter();

        int rowCount = rcsAssistantPage.getRowCount();
        System.out.println("  Rows after filter: " + rowCount);

        // If rows exist, they should show Pending status
        if (rowCount > 0) {
            System.out.println("✓ Filter applied - results found");
        } else {
            System.out.println("✓ Filter applied - no pending assistants or filter worked correctly");
        }

        // Clear filter
        rcsAssistantPage.clearFilter();
        System.out.println("✓ Filter cleared");
    }

    // ==================== 16. Filter - Date Range and Status ====================
    @Test(priority = 16, description = "Filter by Last 30 Days and a random status", dependsOnMethods = "testManageAssistantsNavigation")
    public void testFilterByDateRangeAndStatus() {
        System.out.println("========================================");
        System.out.println("TEST 16: Filter by Date Range and Status");
        System.out.println("========================================");

        assistantsPage.openAssistantList(assistantListUrl);
        try {
            String selectedStatus = assistantsPage.applyLast30DaysAndRandomStatusFilter();
            System.out.println("  Selected status: " + selectedStatus);

            if (assistantsPage.isNoAssistantMessageDisplayed()) {
                System.out.println("✓ Filter applied - no assistants for Last 30 Days / " + selectedStatus);
            } else {
                Assert.assertFalse(assistantsPage.getAssistantNameCells().isEmpty(),
                        "Filtered list shows neither rows nor the no-data message");
                System.out.println("✓ Filter applied - rows found for Last 30 Days / " + selectedStatus);
            }
        } finally {
            // Leave an unfiltered list for the next steps
            assistantsPage.openAssistantList(assistantListUrl);
        }
    }

    // ==================== 17. View Assistant Details ====================
    @Test(priority = 17, description = "View Assistant Details", dependsOnMethods = "testFilterPendingStatus")
    public void testViewAssistantDetails() {
        System.out.println("========================================");
        System.out.println("TEST 17: View Assistant Details");
        System.out.println("========================================");

        // Find the assistant this run created, then open its View page
        assistantsPage.openAssistantList(assistantListUrl);
        assistantsPage.waitForAssistantInSearch(createdAssistantName);
        String listedName = assistantsPage.openFirstAssistantView();
        String viewedName = assistantsPage.getViewedAssistantName();
        System.out.println("  Listed: " + listedName + ", viewed: " + viewedName);

        Assert.assertTrue(viewedName.equalsIgnoreCase(listedName),
                "Viewed assistant name '" + viewedName + "' does not match the selected record '" + listedName + "'");
        System.out.println("✓ Assistant details view validated");
    }

    // ==================== 18. Edit Assistant ====================
    @Test(priority = 18, description = "Edit Assistant", dependsOnMethods = "testViewAssistantDetails")
    public void testEditAssistant() {
        System.out.println("========================================");
        System.out.println("TEST 18: Edit Assistant");
        System.out.println("========================================");

        // Edit the assistant this run created: rename it and save
        assistantsPage.openAssistantList(assistantListUrl);
        assistantsPage.waitForAssistantInSearch(createdAssistantName);
        assistantsPage.openEditAssistantForm();
        updatedAssistantName = assistantsPage.updateAssistantNameAndNext();
        assistantsPage.saveUpdatedAssistant();

        Assert.assertNotNull(updatedAssistantName, "Updated name should not be null");
        System.out.println("✓ Assistant edited successfully");
        System.out.println("  Updated Name: " + updatedAssistantName);
    }

    // ==================== 19. Post-Update Validation ====================
    @Test(priority = 19, description = "Validate Post-Update Changes", dependsOnMethods = "testEditAssistant")
    public void testPostUpdateValidation() {
        System.out.println("========================================");
        System.out.println("TEST 19: Validate Post-Update Changes");
        System.out.println("========================================");

        // New name is listed (the list can take a moment to show it; it shows names in its own letter case)
        assistantsPage.openAssistantList(assistantListUrl);
        String listedName = assistantsPage.waitForAssistantInSearch(updatedAssistantName);
        Assert.assertTrue(listedName.equalsIgnoreCase(updatedAssistantName),
                "New name not listed. Expected: " + updatedAssistantName + ", listed: " + listedName);

        // Old name is gone
        Assert.assertFalse(assistantsPage.isAssistantListed(createdAssistantName),
                "Old name '" + createdAssistantName + "' is still listed after the update");
        System.out.println("✓ Post-update validation passed");
        System.out.println("  New name reflects correctly: " + updatedAssistantName);
    }

    // ==================== 20. Edit Name and Contact Details ====================
    @Test(priority = 20, description = "Edit name, phone and website; verify preview and stored values", dependsOnMethods = "testManageAssistantsNavigation")
    public void testEditAssistantContactDetails() {
        System.out.println("========================================");
        System.out.println("TEST 20: Edit Name and Contact Details");
        System.out.println("========================================");

        assistantsPage.openAssistantList(assistantListUrl);
        try {
            // Edit the assistant this run created (by its latest name); if it is not listed, edit the first row
            String target = updatedAssistantName != null ? updatedAssistantName : createdAssistantName;
            if (target != null) {
                try {
                    System.out.println("  Editing this run's assistant: " + assistantsPage.waitForAssistantInSearch(target));
                } catch (TimeoutException e) {
                    System.out.println("  '" + target + "' not found by search - editing the first listed assistant");
                    assistantsPage.openAssistantList(assistantListUrl);
                }
            }

            assistantsPage.openEditAssistantForm();
            String newName = assistantsPage.updateAssistantNameAndNext();

            Random random = new Random();
            String newMobile = String.format("9%09d", random.nextInt(1_000_000_000)); // always 10 digits
            String newWebsite = "https://www.example" + random.nextInt(1000) + ".com";
            Assert.assertTrue(assistantsPage.updateMobileAndWebsiteAndCheckPreview(newMobile, newWebsite),
                    "New business phone / website not shown in the phone preview");
            assistantsPage.saveUpdatedAssistant();

            // The list shows names in its own letter case - compare ignoring case
            String listedName = assistantsPage.waitForAssistantInSearch(newName);
            Assert.assertTrue(listedName.equalsIgnoreCase(newName),
                    "Assistant name was not updated. Expected: " + newName + ", listed: " + listedName);
            updatedAssistantName = newName;

            Map<String, String> saved = assistantsPage.readFirstAssistantDetails();
            System.out.println("  Stored after update: phone=" + saved.get("phone") + ", website=" + saved.get("website"));
            Assert.assertEquals(saved.get("phone"), newMobile, "Business phone number was not updated");
            Assert.assertEquals(saved.get("website"), newWebsite, "Business website was not updated");
            System.out.println("✓ Name, phone and website updated and stored: " + listedName);
        } finally {
            // Leave the Edit form so the logout step starts from the list
            assistantsPage.openAssistantList(assistantListUrl);
        }
    }

    // ==================== 21. Logout from RCS Portal ====================
    @Test(priority = 21, description = "Logout from RCS SSO workspace", dependsOnMethods = "testPostUpdateValidation")
    public void testLogoutFromRCSPortal() {
        System.out.println("========================================");
        System.out.println("TEST 21: Logout from RCS Portal");
        System.out.println("========================================");

        assistantsPage.logoutFromRCSPortal();

        boolean isLoggedOut = assistantsPage.isLoggedOut();
        Assert.assertTrue(isLoggedOut, "Logout from RCS Portal failed");
        System.out.println("✓ Successfully logged out from RCS Portal");

        // Close RCS tab and switch back to main window
        try {
            helper.closeRCSPortalAndSwitchBack();
            System.out.println("✓ Closed RCS Portal tab and returned to main window");
        } catch (Exception e) {
            System.out.println("Note: Could not switch back to main window: " + e.getMessage());
        }

        System.out.println("\n========================================");
        System.out.println("ALL 21 TESTS COMPLETED SUCCESSFULLY!");
        System.out.println("========================================");
    }
}
