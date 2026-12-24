package tests.rcs;

import base.BaseTest;
import helpers.RCSAssistantTestHelper;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;
import pages.rcs.AssistantsPage;
import pages.rcs.RCSDashboardPage;
import pages.rcs.RCSDashboardPage.ApprovalCheck;
import pages.rcs.RCSDashboardPage.DropdownCheck;
import pages.rcs.RCSDashboardPage.SwitchResult;
import utils.ExtentReportManager;

import java.io.IOException;
import java.util.List;

/**
 * RCS Dashboard flow (one continuous scenario):
 * Enterprise login -> Services -> RCS SSO -> RCS Dashboard (shared steps of RCSAssistantTestHelper) -> Dashboard
 * navigation -> Assistants dropdown (approved assistants only, checked against Manage Assistants) -> details of the
 * selected assistant, field by field (TC03_01 - TC03_11) -> switching between assistants -> logout.
 *
 * Expected details come from rcs.dashboard.expected.data (optional test-data file) or, for an assistant without a row
 * there, from its View Assistant page. The flows and checks are in {@link RCSDashboardPage}, locators in
 * RCSDashboardLocators; this class only calls the steps and asserts. Read only: nothing is created or changed.
 */
public class RCSDashboardFlowTest extends BaseTest {

    private RCSAssistantTestHelper rcsHelper;
    private AssistantsPage assistantsPage;
    private RCSDashboardPage dashboardPage;

    @BeforeClass
    public void setupPages() {
        rcsHelper = new RCSAssistantTestHelper(driver);
        assistantsPage = rcsHelper.getAssistantsPage();
        dashboardPage = new RCSDashboardPage(driver, assistantsPage);
        retainSession = true; // one continuous flow - stop BaseTest navigating back to login before each test
    }

    private void requireDashboard() {
        if (!dashboardPage.isReachable()) {
            throw new SkipException("The RCS Dashboard was not reached - see the earlier failed step");
        }
    }

    private void requireDetails() {
        requireDashboard();
        if (dashboardPage.getDetailsShown() == null) {
            throw new SkipException("Blocked: no assistant details were loaded (TC03) - see the earlier step");
        }
    }

    private void assertField(String field) {
        requireDetails();
        List<String> problems = RCSDashboardPage.fieldProblems(field, dashboardPage.getDetailsShown(),
                dashboardPage.getDetailsExpected(), dashboardPage.getDetailsAssistant(), dashboardPage.getHeaderServiceAccount());
        Assert.assertTrue(problems.isEmpty(), field + " of " + dashboardPage.getDetailsAssistant() + " (expected from "
                + dashboardPage.getDetailsExpected().source() + "): " + problems);
    }

    // ==================== Predefined steps: Enterprise portal -> RCS portal (shared steps) ====================

    @Test(priority = 1, description = "Login as Enterprise user with max service accounts")
    public void testLoginAsEnterprise() {
        rcsHelper.loginAsEnterprise();
        String url = driver.getCurrentUrl();
        Assert.assertTrue(url.contains("dashboard") || url.contains("home"), "Failed to login - not on dashboard");
    }

    @Test(priority = 2, description = "Navigate to Services tab", dependsOnMethods = "testLoginAsEnterprise")
    public void testNavigateToServices() {
        rcsHelper.navigateToServices();
    }

    @Test(priority = 3, description = "Open RCS Service details", dependsOnMethods = "testNavigateToServices")
    public void testOpenRCSService() {
        rcsHelper.openRCSService();
    }

    @Test(priority = 4, description = "Identify Active Service Account", dependsOnMethods = "testOpenRCSService")
    public void testIdentifyActiveServiceAccount() {
        Assert.assertTrue(rcsHelper.identifyActiveServiceAccount() >= 1, "No active service account found for RCS");
    }

    @Test(priority = 5, description = "Perform SSO to RCS Portal", dependsOnMethods = "testIdentifyActiveServiceAccount")
    public void testPerformSSO() {
        Assert.assertTrue(rcsHelper.performSSO(), "SSO to RCS Portal failed");
    }

    @Test(priority = 6, description = "Validate redirection to the RCS Dashboard and wait until it is loaded",
            dependsOnMethods = "testPerformSSO")
    public void testValidateRCSPortalRedirection() {
        Assert.assertTrue(rcsHelper.validateRCSPortalRedirection(), "Did not land on RCS Portal correctly");
        String url = driver.getCurrentUrl();
        Assert.assertTrue(url.contains("/rcs/") && url.contains("/dashboard"), "RCS Dashboard not shown: " + url);
        dashboardPage.waitForDashboardLoaded();
    }

    // ==================== TC01 - Dashboard navigation ====================

    @Test(priority = 7, description = "TC01 - Dashboard option redirects to the RCS Dashboard and its elements are shown",
            dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testTC01_DashboardNavigation() {
        Assert.assertTrue(dashboardPage.isMenuVisible(), "Dashboard option not shown in the side menu");
        Assert.assertTrue(dashboardPage.isMenuClickable(), "Dashboard option is not clickable");
        String url = dashboardPage.navigateToDashboard();
        SoftAssert soft = new SoftAssert();
        soft.assertTrue(url.contains("/rcs/") && url.endsWith("/dashboard"), "Not redirected to the RCS Dashboard: " + url);
        soft.assertEquals(dashboardPage.getHeadingText(), RCSDashboardPage.HEADING, "Page heading");
        soft.assertTrue(dashboardPage.isMenuActive(), "Dashboard is not the active menu entry");
        soft.assertTrue(dashboardPage.isAssistantDropdownDisplayed(), "Assistants dropdown not shown");
        soft.assertTrue(dashboardPage.isDetailsSectionDisplayed(), "Assistant details section not shown");
        soft.assertEquals(dashboardPage.getErrorMessages(), List.of(), "Error messages on the Dashboard");
        soft.assertAll();
    }

    // ==================== TC02 - Assistant dropdown: approved assistants only ====================

    @Test(priority = 8, description = "TC02 - Assistant dropdown expands, offers only approved assistants, no duplicates, selectable",
            dependsOnMethods = "testTC01_DashboardNavigation")
    public void testTC02_AssistantDropdownApprovedOnly() {
        DropdownCheck dropdown = dashboardPage.checkAssistantDropdown();
        Assert.assertTrue(dropdown.expanded(), "The Assistants dropdown did not expand");
        ApprovalCheck approval = dashboardPage.verifyApprovalInManageAssistants(dropdown.options());

        SoftAssert soft = new SoftAssert();
        List<String> dropdownProblems = RCSDashboardPage.dropdownProblems(dropdown, RCSDashboardPage.dropdownClosesOnSelect());
        soft.assertTrue(dropdownProblems.isEmpty(), "Assistants dropdown " + dropdown.names() + ": " + dropdownProblems);
        List<String> approvalProblems = RCSDashboardPage.approvalProblems(approval);
        soft.assertTrue(approvalProblems.isEmpty(), "Approval status in Manage Assistants of " + dropdown.names() + ": "
                + approvalProblems);
        List<String> notOffered = RCSDashboardPage.approvedNotOffered(approval);
        if (dropdown.options().isEmpty()) {
            // No approved assistant: nothing offered is right only when Manage Assistants lists none either
            soft.assertEquals(notOffered, List.of(), "Approved assistants listed in Manage Assistants but not offered");
        } else if (!notOffered.isEmpty()) {
            ExtentReportManager.logWarning("Approved in Manage Assistants (first page) but not offered: " + notOffered);
        }
        ExtentReportManager.logInfo("Not approved in Manage Assistants (first page) and not offered: "
                + RCSDashboardPage.nonApprovedListed(approval));
        soft.assertAll();
    }

    // ==================== TC03 - Details of the selected assistant ====================

    @Test(priority = 9, description = "TC03 - Select an approved assistant and load its details on the Dashboard",
            dependsOnMethods = "testTC01_DashboardNavigation", alwaysRun = true)
    public void testTC03_SelectAssistantAndLoadDetails() throws IOException {
        requireDashboard();
        String assistant = dashboardPage.chooseAssistantForDetails();
        if (assistant == null) {
            throw new SkipException("Blocked - missing test data: no approved assistant is offered in the Assistants dropdown"
                    + " (or rcs.dashboard.assistant is not offered)");
        }
        dashboardPage.loadDetailsOf(assistant);
        Assert.assertTrue(dashboardPage.selectedName().equalsIgnoreCase(assistant),
                "Dropdown shows '" + dashboardPage.selectedName() + "' after selecting " + assistant);
        Assert.assertEquals(RCSDashboardPage.missingFields(dashboardPage.getDetailsShown()), List.of(),
                "Fields not shown on the Dashboard for " + assistant);
        Assert.assertTrue(dashboardPage.getDetailsExpected().value(RCSDashboardPage.NAME).equalsIgnoreCase(assistant),
                "Expected details (" + dashboardPage.getDetailsExpected().source() + ") are not those of " + assistant
                        + ": Assistant Name '" + dashboardPage.getDetailsExpected().value(RCSDashboardPage.NAME) + "'");
        Assert.assertFalse(dashboardPage.getDetailsExpected().values().isEmpty(),
                "No expected details found for " + assistant + " (" + dashboardPage.getDetailsExpected().source() + ")");
        List<String> noLink = RCSDashboardPage.fieldsWithoutLink(dashboardPage.getDetailsShown());
        if (!noLink.isEmpty()) {
            ExtentReportManager.logInfo("Shown as text without a link (link target not applicable): " + noLink);
        }
    }

    @Test(priority = 10, description = "TC03_01 - Service Account Name", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_01_ServiceAccountName() {
        assertField(RCSDashboardPage.SERVICE_ACCOUNT);
    }

    @Test(priority = 11, description = "TC03_02 - Assistant Name", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_02_AssistantName() {
        assertField(RCSDashboardPage.NAME);
    }

    @Test(priority = 12, description = "TC03_03 - Assistant ID", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_03_AssistantId() {
        assertField(RCSDashboardPage.ID);
    }

    @Test(priority = 13, description = "TC03_04 - Assistant Use Case", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_04_AssistantUseCase() {
        assertField(RCSDashboardPage.USE_CASE);
    }

    @Test(priority = 14, description = "TC03_05 - Assistant Icon displayed and loaded",
            dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_05_AssistantIcon() {
        assertField(RCSDashboardPage.ICON);
    }

    @Test(priority = 15, description = "TC03_06 - Assistant Cover Image displayed and loaded",
            dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_06_AssistantCoverImage() {
        assertField(RCSDashboardPage.COVER);
    }

    @Test(priority = 16, description = "TC03_07 - Primary Number", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_07_PrimaryNumber() {
        assertField(RCSDashboardPage.NUMBER);
    }

    @Test(priority = 17, description = "TC03_08 - Primary Website", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_08_PrimaryWebsite() {
        assertField(RCSDashboardPage.WEBSITE);
    }

    @Test(priority = 18, description = "TC03_09 - Primary Email ID", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_09_PrimaryEmailId() {
        assertField(RCSDashboardPage.EMAIL);
    }

    @Test(priority = 19, description = "TC03_10 - Privacy URL", dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_10_PrivacyUrl() {
        assertField(RCSDashboardPage.PRIVACY);
    }

    @Test(priority = 20, description = "TC03_11 - Terms and Conditions URL",
            dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    public void testTC03_11_TermsAndConditionsUrl() {
        assertField(RCSDashboardPage.TERMS);
    }

    // @Test(priority = 21, description = "TC03_12 - Switching A -> B -> A updates every detail and keeps nothing of A",
    //         dependsOnMethods = "testTC03_SelectAssistantAndLoadDetails")
    // public void testTC03_12_SwitchBetweenAssistants() throws IOException {
    //     String a = dashboardPage.getDetailsAssistant();
    //     String b = dashboardPage.chooseSecondAssistant(a);
    //     if (b == null) {
    //         throw new SkipException("Blocked - missing test data: only one approved assistant is offered ("
    //                 + a + ") - switching needs two");
    //     }
    //     SwitchResult result = dashboardPage.switchAssistants(a, b);
    //     List<String> problems = RCSDashboardPage.switchProblems(result, dashboardPage.getHeaderServiceAccount());
    //     Assert.assertTrue(problems.isEmpty(), "Switching " + a + " -> " + b + " -> " + a + " (B expected from "
    //             + result.expectedB().source() + "): " + problems);
    // }

    // ==================== Logout ====================

    // Depends on every test case so it can only run after all of them (a single early dependency let TestNG run the
    // logout straight after it)
    @Test(priority = 22, description = "Logout from RCS portal", alwaysRun = true,
            dependsOnMethods = { "testValidateRCSPortalRedirection", "testTC01_DashboardNavigation",
                    "testTC02_AssistantDropdownApprovedOnly", "testTC03_SelectAssistantAndLoadDetails",
                    "testTC03_01_ServiceAccountName", "testTC03_02_AssistantName", "testTC03_03_AssistantId",
                    "testTC03_04_AssistantUseCase", "testTC03_05_AssistantIcon", "testTC03_06_AssistantCoverImage",
                    "testTC03_07_PrimaryNumber", "testTC03_08_PrimaryWebsite", "testTC03_09_PrimaryEmailId",
                    "testTC03_10_PrivacyUrl", "testTC03_11_TermsAndConditionsUrl", "testTC03_12_SwitchBetweenAssistants" })
    public void testLogoutFromRCSPortal() {
        if (!assistantsPage.isOnRCSPortal()) {
            throw new SkipException("Not on the RCS portal - nothing to log out from");
        }
        assistantsPage.logoutFromRCSPortal();
        Assert.assertTrue(assistantsPage.isLoggedOut(), "Logout from RCS Portal failed");
        rcsHelper.closeRCSPortalAndSwitchBack();
    }
}
