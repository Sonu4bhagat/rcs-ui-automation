package tests.ccs;

import base.CCSBaseTest;
import helpers.CCSTestHelper;
import locators.ccs.CCSAgentLoginPageLocators;
import locators.ccs.CCSUsersPageLocators;
import org.openqa.selenium.WindowType;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import pages.ccs.CCSAgentLoginPage;
import pages.ccs.CCSCampaignPage;
import pages.ccs.CCSLivePage;
import pages.ccs.CCSUsersPage;
import utils.ConfigReader;
import utils.ExtentReportManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * CCS Part E - Agent tab: read the Part B agent's Username and Password from the Users list, sign the agent in at
 * the CCS-Live sign-in page (new tab), choose WebRTC and the Part D campaign, and verify the Agent Live Dashboard. The test data is deleted afterwards by CCSCleanup, which
 * runs only when all tests of this class passed.
 * Starts on the CCS-Live dashboard: the class setup logs in with the CCS credentials and SSOs into CCS-Live
 * (the flow verified in Part A, reused through CCSTestHelper - not re-tested here). No user, queue or campaign is
 * created here. Tests run as one chain in the written order.
 */
public class CCSEnterpriseAgentTab extends CCSBaseTest {

    private static final String LOGIN_TYPE = "Webrtc";
    private static final List<String> EXPECTED_DASHBOARD_SECTIONS = List.of("Incoming Calls", "Outgoing Calls",
            "Agent Status Summary", "Call History");

    private CCSTestHelper ccsHelper;
    private CCSLivePage ccsLivePage;
    private CCSUsersPage usersPage;
    private CCSAgentLoginPage agentLoginPage;

    // Agent from Part B and campaign from Part D (null when missing)
    private String agentName;
    private String agentEmail;
    private String agentPassword; // read from the Users tab in TC-30; never printed
    private String campaignName;
    private String adminTab;
    private int agentRow = -1;

    @BeforeClass
    public void openCCSLiveDashboard() {
        ccsHelper = new CCSTestHelper(driver);
        ccsLivePage = new CCSLivePage(driver);
        usersPage = new CCSUsersPage(driver);
        agentLoginPage = new CCSAgentLoginPage(driver);
        retainSession = true; // stay on the CCS-Live tab between tests
        adminTab = openCCSLiveDashboard(ccsHelper::openCCSLiveDashboard, ccsLivePage);
        agentName = ccsHelper.getPartBAgentName(usersPage, ConfigReader.get("ccs.users.email"));
        agentEmail = CCSTestHelper.getCreatedAgentEmail(); // known only when Part B ran in this execution
        campaignName = ccsHelper.getPartDCampaignName(new CCSCampaignPage(driver), "CCS Campaign");
    }

    // ==================== TC-28 / TC-29: Users list and the Part B agent ====================

    @Test(priority = 1, description = "TC-28: Users tab opens the Users listing")
    public void testNavigateToUsers() {
        driver.switchTo().window(adminTab);
        usersPage.openUsersTab();
        Assert.assertTrue(usersPage.isOnUsersList(), "Users list not opened: " + ccsLivePage.getSafeCurrentUrl());
        List<String> headers = usersPage.getTableHeaders();
        Assert.assertTrue(headers.containsAll(List.of(CCSUsersPageLocators.COL_NAME, CCSUsersPageLocators.COL_USERNAME,
                CCSUsersPageLocators.COL_ROLE, CCSUsersPageLocators.COL_ACTION)), "Users list columns missing. Found: " + headers);
        // An empty list is valid (e.g. after a cleanup) - the agent itself is checked in TC-29
        System.out.println("Users listed: " + usersPage.getRowCount());
    }

    @Test(priority = 2, description = "TC-29: The agent created in Part B is found with its details", dependsOnMethods = "testNavigateToUsers")
    public void testFindPartBAgent() {
        if (agentName == null) {
            throw new SkipException("Prerequisite missing: no agent created by Part B (CCSEnterpriseUsers) - run Part B first");
        }
        int rows = usersPage.searchUsers(CCSUsersPageLocators.SEARCH_BY_NAME, agentName);
        for (int row = 1; row <= rows; row++) {
            if (usersPage.getCellText(row, CCSUsersPageLocators.COL_NAME).equalsIgnoreCase(agentName)) {
                agentRow = row;
                break;
            }
        }
        Assert.assertTrue(agentRow != -1, "Part B agent not listed: " + agentName);
        System.out.println("Part B agent " + agentName + " at row " + agentRow + ": "
                + usersPage.getCellText(agentRow, CCSUsersPageLocators.COL_USERNAME));
        Assert.assertEquals(usersPage.getCellText(agentRow, CCSUsersPageLocators.COL_ROLE), "Agent", "Role");
        Assert.assertTrue(usersPage.getCellText(agentRow, CCSUsersPageLocators.COL_AGENT_TYPE).equalsIgnoreCase("Webrtc"), "Agent Type");
        Assert.assertEquals(usersPage.getCellText(agentRow, CCSUsersPageLocators.COL_STATUS), "Active", "Status");
        if (agentEmail != null) {
            Assert.assertEquals(usersPage.getCellText(agentRow, CCSUsersPageLocators.COL_USERNAME), agentEmail, "Username");
        } else {
            agentEmail = usersPage.getCellText(agentRow, CCSUsersPageLocators.COL_USERNAME); // agent from an earlier run
        }
    }

    // ==================== TC-30 / TC-31 / TC-32: Agent sign-in ====================
    // The admin "Login" row action was removed: agents now sign in themselves at the CCS-Live root URL with the
    // Username and Password shown in the Users tab.

    @Test(priority = 3, description = "TC-30: The agent's Username and Password are available in the Users tab", dependsOnMethods = "testFindPartBAgent")
    public void testOpenAgentActions() {
        String username = usersPage.getCellText(agentRow, CCSUsersPageLocators.COL_USERNAME);
        Assert.assertEquals(username, agentEmail, "Username in the Users tab");
        agentPassword = usersPage.getRowPassword(agentRow); // credential: kept in memory only, never logged
        Assert.assertFalse(agentPassword.isEmpty(), "Password not shown for the agent in the Users tab");
        System.out.println("Agent credentials read from the Users tab for " + username + " (password not shown)");
    }

    @Test(priority = 4, description = "TC-31: The agent signs in at the CCS-Live sign-in page in a new tab ('Agent Already Logged In' is confirmed with 'Yes, proceed!')", dependsOnMethods = "testOpenAgentActions")
    public void testClickLoginCta() {
        Set<String> tabsBefore = new HashSet<>(driver.getWindowHandles());
        driver.switchTo().newWindow(WindowType.TAB);
        Assert.assertEquals(driver.getWindowHandles().size(), tabsBefore.size() + 1, "A new tab should open for the agent");
        Assert.assertTrue(agentLoginPage.openSignInPage(),
                "Agent sign-in form not shown at " + CCSAgentLoginPage.getSignInUrl() + ". URL: " + ccsLivePage.getSafeCurrentUrl());
        agentLoginPage.signIn(agentEmail, agentPassword);
        // When the agent still has a session, the app may ask "Agent Already Logged In ... proceed?"
        String dialog = usersPage.confirmDialog(5);
        if (!dialog.isEmpty()) {
            ExtentReportManager.logInfo("Confirmed: " + dialog);
        }
    }

    @Test(priority = 5, description = "TC-32: The agent login page shows the login configuration form", dependsOnMethods = "testClickLoginCta")
    public void testAgentLoginPage() {
        Assert.assertTrue(agentLoginPage.waitForLoginForm(), "Agent login form not shown. URL: " + ccsLivePage.getSafeCurrentUrl());
        Assert.assertEquals(CCSLivePage.hostOf(driver.getCurrentUrl()), CCSLivePage.hostOf(CCSLivePage.getConfiguredUrl()),
                "Agent login opened on a different application");
        Assert.assertTrue(agentLoginPage.getFormLabels().containsAll(List.of("Select Type", "Select Campaign")),
                "Form labels: " + agentLoginPage.getFormLabels());
        Assert.assertTrue(agentLoginPage.isDisplayed(CCSAgentLoginPageLocators.SUBMIT_BUTTON), "Submit not displayed");
    }

    // ==================== TC-33 / TC-34 / TC-35: Configuration ====================

    @Test(priority = 6, description = "TC-33: Select Type is pre-filled with WebRTC", dependsOnMethods = "testAgentLoginPage")
    public void testSelectWebRTC() {
        List<String> types = agentLoginPage.getLoginTypeOptions();
        Assert.assertTrue(types.stream().anyMatch(t -> t.equalsIgnoreCase(LOGIN_TYPE)), "WebRTC not offered. Offered: " + types);
        // The first field comes pre-filled with the agent's type (WebRTC) - verify it without changing it
        String preselected = agentLoginPage.getSelectedLoginType();
        System.out.println("Select Type pre-filled with: " + preselected);
        Assert.assertTrue(preselected.equalsIgnoreCase(LOGIN_TYPE), "Select Type is not pre-filled with WebRTC. Shown: " + preselected);
    }

    @Test(priority = 7, description = "TC-34: The campaign created in Part D is selected", dependsOnMethods = "testSelectWebRTC")
    public void testSelectPartDCampaign() {
        if (campaignName == null) {
            throw new SkipException("Prerequisite missing: no Running campaign created by Part D (CCSEnterpriseCampaign) - run Part D first");
        }
        List<String> campaigns = agentLoginPage.getCampaignOptions();
        System.out.println("Campaigns offered to the agent: " + campaigns);
        Assert.assertFalse(campaigns.isEmpty(), "No campaign is offered to agent '" + agentName + "'. The agent must be in the queue"
                + " of a Running campaign: run Part B, Part C and Part D together so the new agent, its queue and campaign are linked"
                + " (latest Part D campaign: '" + campaignName + "')");
        Assert.assertTrue(campaigns.stream().anyMatch(c -> c.equalsIgnoreCase(campaignName)),
                "Part D campaign '" + campaignName + "' not offered to the agent. Offered: " + campaigns);
        agentLoginPage.selectCampaign(campaignName);
        Assert.assertTrue(agentLoginPage.getSelectedCampaign().equalsIgnoreCase(campaignName),
                "Selected campaign: " + agentLoginPage.getSelectedCampaign());
    }

    @Test(priority = 8, description = "TC-35: Submit is accepted", dependsOnMethods = "testSelectPartDCampaign")
    public void testSubmitConfiguration() {
        Assert.assertTrue(agentLoginPage.getSelectedLoginType().equalsIgnoreCase(LOGIN_TYPE), "WebRTC not retained");
        Assert.assertTrue(agentLoginPage.getSelectedCampaign().equalsIgnoreCase(campaignName), "Campaign not retained");
        agentLoginPage.clickSubmit();
        Assert.assertTrue(agentLoginPage.waitForAgentDashboard(), "Submit was not accepted. URL: " + ccsLivePage.getSafeCurrentUrl()
                + " Message: [" + usersPage.getNotifications() + "]");
        String message = usersPage.getNotifications();
        System.out.println("Submit message: [" + message + "]");
        Assert.assertFalse(message.toLowerCase().matches(".*(error|fail|invalid).*"), "Submit reported a problem: " + message);
    }

    // ==================== TC-36: Agent Live Dashboard ====================

    @Test(priority = 9, description = "TC-36: The Agent Live Dashboard is loaded with its sections", dependsOnMethods = "testSubmitConfiguration")
    public void testAgentLiveDashboard() {
        Assert.assertTrue(driver.getCurrentUrl().contains(CCSAgentLoginPage.AGENT_DASHBOARD_PATH), "Not on the Agent Live Dashboard: " + ccsLivePage.getSafeCurrentUrl());
        List<String> headings = agentLoginPage.getDashboardHeadings();
        System.out.println("Agent Live Dashboard sections: " + headings);
        Assert.assertTrue(headings.containsAll(EXPECTED_DASHBOARD_SECTIONS), "Agent dashboard sections missing. Found: " + headings);
        Assert.assertTrue(agentLoginPage.isDisplayed(CCSAgentLoginPageLocators.SWITCH_CAMPAIGN_BUTTON), "Switch Campaign not displayed");
        Assert.assertNull(ccsLivePage.findErrorPageText(), "Error page shown on the Agent Live Dashboard");
        // Reached only when TC-28 to TC-35 passed (one dependency chain): CCSCleanup may now delete the test data
        CCSTestHelper.markAgentTabCompleted();
    }
}
