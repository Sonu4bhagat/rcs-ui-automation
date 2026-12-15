package tests.ccs;

import base.CCSBaseTest;
import helpers.CCSTestHelper;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import pages.ccs.CCSCampaignPage;
import pages.ccs.CCSLivePage;
import pages.ccs.CCSQueuePage;
import pages.ccs.CCSUsersPage;
import utils.ConfigReader;
import utils.ExtentReportManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CCS cleanup - deletes CCS automation test data, in dependency order: campaign (uses the queue), queue (holds the
 * agent), agent. Each deletion is verified (CCSTestHelper).
 * <ul>
 * <li><b>Suite run</b> (Parts B-D created records in this execution): deletes exactly those records, identified by
 * the names / email the parts recorded. Runs after CCSEnterpriseAgentTab (ccs.xml order) and only when all its
 * tests passed; set -Dccs.cleanup.onFailure=true to clean up after a failed run as well.</li>
 * <li><b>Standalone run</b> (nothing created in this execution): deletes leftover automation records from earlier
 * runs - only records matching the exact patterns the CCS tests create (see CCSTestHelper.findLeftover*).</li>
 * </ul>
 */
public class CCSCleanup extends CCSBaseTest {

    private CCSTestHelper ccsHelper;
    private CCSLivePage ccsLivePage;
    private CCSUsersPage usersPage;

    // Outcome per record, printed as the cleanup report at the end
    private final Map<String, String> report = new LinkedHashMap<>();
    private boolean campaignRemoved = true;
    private boolean queueRemoved = true;
    private boolean leftoverMode;

    @BeforeClass
    public void openCCSLiveDashboard() {
        boolean createdThisRun = CCSTestHelper.getCreatedCampaignName() != null || CCSTestHelper.getCreatedQueueName() != null
                || CCSTestHelper.getCreatedAgentEmail() != null;
        leftoverMode = !createdThisRun;
        boolean failureRecovery = Boolean.parseBoolean(ConfigReader.get("ccs.cleanup.onFailure"));
        if (createdThisRun && !CCSTestHelper.isAgentTabCompleted() && !failureRecovery) {
            report.put("Cleanup", "NOT RUN - CCSEnterpriseAgentTab did not complete successfully in this execution;"
                    + " its test data is kept for investigation (use -Dccs.cleanup.onFailure=true to clean up anyway)");
            throw new SkipException(report.get("Cleanup"));
        }
        if (leftoverMode) {
            System.out.println("[INFO] No CCS test data created in this execution - cleaning up leftover automation records");
            ExtentReportManager.logInfo("Standalone cleanup: deleting leftover CCS automation records from earlier runs");
        }
        ccsHelper = new CCSTestHelper(driver);
        ccsLivePage = new CCSLivePage(driver);
        usersPage = new CCSUsersPage(driver);
        retainSession = true; // stay on the CCS-Live tab between tests
        String ccsTab = openCCSLiveDashboard(ccsHelper::openCCSLiveDashboard, ccsLivePage);
        closeAgentTabs(ccsTab);
    }

    // ==================== 1. Campaign (uses the queue) ====================

    @Test(priority = 1, description = "Cleanup 1/3: Delete the CCS automation campaign(s)")
    public void testDeleteCampaign() {
        CCSCampaignPage campaignPage = new CCSCampaignPage(driver);
        campaignPage.openCampaignTab();
        if (leftoverMode) {
            campaignRemoved = recordLeftovers("Campaign", ccsHelper.deleteLeftovers(
                    () -> ccsHelper.findLeftoverCampaigns(campaignPage), name -> ccsHelper.deleteCampaignVerified(campaignPage, name)));
            Assert.assertTrue(campaignRemoved, "Leftover campaigns not deleted - see the cleanup report");
            return;
        }
        String name = CCSTestHelper.getCreatedCampaignName();
        if (name == null) {
            report.put("Campaign", "SKIPPED - none created in this execution");
            throw new SkipException("No campaign was created by Part D in this execution - nothing to delete");
        }
        campaignRemoved = false;
        String outcome = ccsHelper.deleteCampaignVerified(campaignPage, name);
        report.put("Campaign " + name, outcome);
        Assert.assertEquals(outcome, CCSTestHelper.DELETED, "Campaign " + name);
        campaignRemoved = true;
    }

    // ==================== 2. Queue (holds the agent) ====================

    @Test(priority = 2, description = "Cleanup 2/3: Delete the CCS automation queue(s)", dependsOnMethods = "testDeleteCampaign", alwaysRun = true)
    public void testDeleteQueue() {
        CCSQueuePage queuePage = new CCSQueuePage(driver);
        if (leftoverMode) {
            queuePage.openCallFlow();
            queuePage.openQueueTab();
            queueRemoved = recordLeftovers("Queue", ccsHelper.deleteLeftovers(
                    () -> ccsHelper.findLeftoverQueues(queuePage), name -> ccsHelper.deleteQueueVerified(queuePage, name)));
            Assert.assertTrue(queueRemoved, "Leftover queues not deleted (a campaign may still use them) - see the cleanup report");
            return;
        }
        String name = CCSTestHelper.getCreatedQueueName();
        if (name == null) {
            report.put("Queue", "SKIPPED - none created in this execution");
            throw new SkipException("No queue was created by Part C in this execution - nothing to delete");
        }
        if (!campaignRemoved) {
            queueRemoved = false;
            report.put("Queue " + name, "NOT DELETED - this execution's campaign still exists and uses it");
            throw new SkipException("Queue " + name + " kept: the campaign using it could not be deleted");
        }
        queueRemoved = false;
        queuePage.openCallFlow();
        queuePage.openQueueTab();
        String outcome = ccsHelper.deleteQueueVerified(queuePage, name);
        report.put("Queue " + name, outcome);
        Assert.assertEquals(outcome, CCSTestHelper.DELETED, "Queue " + name);
        queueRemoved = true;
    }

    // ==================== 3. Agent ====================

    @Test(priority = 3, description = "Cleanup 3/3: Delete the CCS automation agent(s)", dependsOnMethods = "testDeleteQueue", alwaysRun = true)
    public void testDeleteAgent() {
        if (leftoverMode) {
            String automationEmail = ConfigReader.get("ccs.users.email");
            if (automationEmail == null || !automationEmail.contains("@")) {
                report.put("Agents", "SKIPPED - ccs.users.email is not configured, so automation agents cannot be identified");
                throw new SkipException(report.get("Agents"));
            }
            usersPage.openUsersTab();
            boolean removed = recordLeftovers("Agent", ccsHelper.deleteLeftovers(
                    () -> ccsHelper.findLeftoverAgents(usersPage, automationEmail), email -> ccsHelper.deleteAgentVerified(usersPage, email)));
            Assert.assertTrue(removed, "Leftover agents not deleted (a queue may still hold them) - see the cleanup report");
            return;
        }
        String email = CCSTestHelper.getCreatedAgentEmail();
        if (email == null) {
            report.put("Agent", "SKIPPED - none created in this execution");
            throw new SkipException("No agent was created by Part B in this execution - nothing to delete");
        }
        if (!queueRemoved) {
            report.put("Agent " + email, "NOT DELETED - this execution's queue still exists and holds it");
            throw new SkipException("Agent " + email + " kept: the queue holding it could not be deleted");
        }
        usersPage.openUsersTab();
        String outcome = ccsHelper.deleteAgentVerified(usersPage, email);
        report.put("Agent " + email, outcome);
        Assert.assertEquals(outcome, CCSTestHelper.DELETED, "Agent " + email);
    }

    // ==================== Report ====================

    /** Adds the leftover outcomes of one record type to the report; true when every leftover was deleted. */
    private boolean recordLeftovers(String type, Map<String, String> outcomes) {
        if (outcomes.isEmpty()) {
            report.put(type + "s", "NONE - no leftover automation " + type.toLowerCase() + " found");
        }
        outcomes.forEach((record, outcome) -> report.put(type + " " + record, outcome));
        return outcomes.values().stream().allMatch(CCSTestHelper.DELETED::equals);
    }

    @AfterClass(alwaysRun = true)
    public void printCleanupReport() {
        System.out.println("\n========== CCS CLEANUP REPORT ==========");
        if (report.isEmpty()) {
            System.out.println("Cleanup did not run");
        }
        report.forEach((record, outcome) -> System.out.println(record + ": " + outcome));
        System.out.println("========================================\n");
    }

    /** Closes the Agent Live Dashboard tab(s) Part E opened and returns to the CCS-Live admin tab. */
    private void closeAgentTabs(String ccsTab) {
        List<String> handles = new java.util.ArrayList<>(driver.getWindowHandles());
        try {
            for (String handle : handles) {
                if (!handle.equals(ccsTab) && driver.switchTo().window(handle).getCurrentUrl().contains("/agent/")) {
                    driver.close();
                }
            }
        } finally {
            driver.switchTo().window(ccsTab);
        }
    }
}
