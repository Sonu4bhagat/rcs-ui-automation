package tests.rcs;

import base.BaseTest;
import helpers.RCSAssistantTestHelper;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;
import pages.rcs.AssistantsPage;
import pages.rcs.RCSReportsPage;
import pages.rcs.RCSReportsPage.CreateResult;
import pages.rcs.RCSReportsPage.DownloadResult;
import pages.rcs.RCSReportsPage.ReportRow;
import pages.rcs.RCSReportsPage.SearchResult;
import pages.rcs.RCSReportsPage.StatusPoll;
import pages.rcs.RCSReportsPage.TabCheck;

import java.io.IOException;
import java.util.List;

/**
 * RCS Reports flow (one continuous scenario):
 * Enterprise login -> Services -> RCS SSO -> RCS Dashboard (shared steps of RCSAssistantTestHelper) -> Reports
 * navigation -> the three tabs -> Create New Report -> create and save a report (four-letter name, Last 30 Days,
 * Campaign / Engagement, Promotional then Transactional, Select All campaigns and parameters) -> search -> row details
 * -> download -> logout.
 *
 * The flows and checks are in {@link RCSReportsPage}, locators in RCSReportsLocators; this class only calls the steps
 * and asserts. Each run saves one report on the account (reports cannot be deleted from the UI).
 */
public class RCSReportsFlowTest extends BaseTest {

    private RCSAssistantTestHelper rcsHelper;
    private AssistantsPage assistantsPage;
    private RCSReportsPage reportsPage;

    @BeforeClass
    public void setupPages() {
        rcsHelper = new RCSAssistantTestHelper(driver);
        assistantsPage = rcsHelper.getAssistantsPage();
        reportsPage = new RCSReportsPage(driver);
        retainSession = true; // one continuous flow - stop BaseTest navigating back to login before each test
    }

    private void requireReports() {
        if (!reportsPage.isReachable()) {
            throw new SkipException("The Reports page was not reached - see the earlier failed step");
        }
    }

    private CreateResult requireCreatedReport() {
        requireReports();
        CreateResult created = reportsPage.getCreated();
        if (created == null || !created.accepted()) {
            throw new SkipException("Blocked: no report was created by this run (TC04)");
        }
        return created;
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

    @Test(priority = 6, description = "Validate redirection to the RCS Dashboard", dependsOnMethods = "testPerformSSO")
    public void testValidateRCSPortalRedirection() {
        Assert.assertTrue(rcsHelper.validateRCSPortalRedirection(), "Did not land on RCS Portal correctly");
        String url = driver.getCurrentUrl();
        Assert.assertTrue(url.contains("/rcs/") && url.contains("/dashboard"), "RCS Dashboard not shown: " + url);
    }

    // ==================== TC01 - Reports navigation ====================

    @Test(priority = 7, description = "TC01 - Reports tab redirects to the Reports page and its sections are shown",
            dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testTC01_ReportsNavigation() {
        Assert.assertTrue(reportsPage.isMenuVisible(), "Reports not shown in the side menu");
        Assert.assertTrue(reportsPage.isMenuClickable(), "Reports is not clickable");
        String url = reportsPage.navigateToReports();
        SoftAssert soft = new SoftAssert();
        soft.assertTrue(url.contains("/rcs/") && url.endsWith("/reports"), "Not redirected to Reports: " + url);
        soft.assertEquals(reportsPage.getHeadingText(), RCSReportsPage.HEADING, "Page heading");
        soft.assertTrue(reportsPage.isMenuActive(), "Reports is not the active menu entry");
        soft.assertEquals(reportsPage.getTabLabels(), RCSReportsPage.TABS, "Report tabs");
        soft.assertTrue(reportsPage.isCreateButtonClickable(), "Create New Report not shown on Reports Logs");
        soft.assertEquals(reportsPage.getErrorMessages(), List.of(), "Error messages on Reports");
        soft.assertAll();
    }

    // ==================== TC02 - The three report tabs ====================

    @Test(priority = 8, description = "TC02 - Reports Logs, Report Templates and Summary Reports open without errors",
            dependsOnMethods = "testTC01_ReportsNavigation")
    public void testTC02_AllReportTabs() {
        List<TabCheck> tabs = reportsPage.checkAllTabs();
        List<String> problems = RCSReportsPage.tabProblems(tabs);
        Assert.assertTrue(problems.isEmpty(), "Report tabs: " + problems);
        Assert.assertEquals(reportsPage.getHeadingText(), RCSReportsPage.HEADING, "Reports page after switching tabs");
        Assert.assertEquals(reportsPage.selectedTab(), RCSReportsPage.LOGS, "Tab selected after switching back");
    }

    // ==================== TC03 - Create New Report navigation ====================

    @Test(priority = 9, description = "TC03 - Create New Report opens the report creation form",
            dependsOnMethods = "testTC01_ReportsNavigation", alwaysRun = true)
    public void testTC03_CreateNewReportNavigation() {
        requireReports();
        String url = reportsPage.openCreateNewReport();
        Assert.assertTrue(url.contains("/reports/create-new-report"), "Not redirected to Create New Report: " + url);
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(reportsPage.getCreateHeading(), RCSReportsPage.CREATE_HEADING, "Page heading");
        soft.assertEquals(reportsPage.missingCreateControls(), List.of(), "Report creation controls not shown");
        soft.assertEquals(reportsPage.getErrorMessages(), List.of(), "Error messages on Create New Report");
        soft.assertAll();
    }

    // ==================== TC04 - Create and save a report ====================

    @Test(priority = 10, description = "TC04 - Create a report (Last 30 Days, Campaign / Engagement, Select All campaigns"
            + " and parameters), save it and find it in Reports Logs",
            dependsOnMethods = "testTC01_ReportsNavigation", alwaysRun = true)
    public void testTC04_CreateAndSaveReport() {
        requireReports();
        CreateResult created = reportsPage.createReport();
        if (created.blocked() != null) {
            throw new SkipException("Blocked - missing test data: " + created.blocked());
        }
        List<String> problems = RCSReportsPage.createProblems(created);
        Assert.assertTrue(problems.isEmpty(), "Report " + created.name() + " (" + created.reportType() + " / "
                + created.category() + "): " + problems);
        Assert.assertTrue(created.backOnLogs(), "Not back on Reports Logs after saving");
        ReportRow row = reportsPage.findCreatedReport();
        Assert.assertNotNull(row, created.name() + " is not listed in Reports Logs after saving");
    }

    // ==================== TC05 - Search ====================

    @Test(priority = 11, description = "TC05 - Search by the created report's name, then clear the search",
            dependsOnMethods = "testTC01_ReportsNavigation", alwaysRun = true)
    public void testTC05_SearchCreatedReport() {
        CreateResult created = requireCreatedReport();
        SearchResult s = reportsPage.searchCreatedReport();
        SoftAssert soft = new SoftAssert();
        soft.assertTrue(s.names().contains(created.name()), "Search for " + created.name() + " lists " + s.names());
        soft.assertTrue(s.names().stream().allMatch(n -> n.toLowerCase().contains(created.name().toLowerCase())),
                "Search lists unrelated reports: " + s.names());
        soft.assertFalse(s.emptyState(), "Empty-state message shown for an existing report");
        soft.assertEquals(s.searchTextAfterClear(), "", "Search text after clearing");
        soft.assertEquals(s.restoredCount(), s.initialCount(), "Rows after clearing the search");
        soft.assertAll();
    }

    // ==================== TC06 - Created report details ====================

    @Test(priority = 12, description = "TC06 - Row of the created report: name, Created On, Date Range, Type, Category, Status",
            dependsOnMethods = "testTC01_ReportsNavigation", alwaysRun = true)
    public void testTC06_CreatedReportDetails() {
        CreateResult created = requireCreatedReport();
        StatusPoll poll = reportsPage.pollCreatedStatus();
        Assert.assertNotNull(poll.row(), created.name() + " is not listed in Reports Logs");
        List<String> problems = RCSReportsPage.rowProblems(poll.row(), created, reportsPage.browserToday());
        Assert.assertTrue(problems.isEmpty(), "Row of " + created.name() + " " + poll.row().cells() + ": " + problems);
        Assert.assertFalse(poll.timedOut(), "Status still '" + poll.row().status() + "' after " + poll.elapsed().toSeconds()
                + "s (statuses seen " + poll.statuses() + ")");
    }

    // ==================== TC07 - Download ====================

    @Test(priority = 13, description = "TC07 - Download Report icon downloads the created report",
            dependsOnMethods = "testTC01_ReportsNavigation", alwaysRun = true)
    public void testTC07_DownloadReport() throws IOException {
        CreateResult created = requireCreatedReport();
        ReportRow row = reportsPage.getCreatedRow() != null ? reportsPage.getCreatedRow() : reportsPage.findCreatedReport();
        Assert.assertNotNull(row, created.name() + " is not listed in Reports Logs");
        if (!RCSReportsPage.isCompleted(row.status())) {
            throw new SkipException("Blocked: " + created.name() + " is '" + row.status()
                    + "' - the report can be downloaded only when Completed");
        }
        Assert.assertTrue(row.downloadShown(), "Download Report icon not shown for " + created.name());
        Assert.assertTrue(row.downloadEnabled(), "Download Report icon not enabled for " + created.name());
        DownloadResult download = reportsPage.downloadCreatedReport();
        List<String> problems = RCSReportsPage.downloadProblems(download, created.name());
        Assert.assertTrue(problems.isEmpty(), "Download of " + created.name() + " in " + reportsPage.downloadDir() + ": "
                + problems);
    }

    // ==================== Logout ====================

    // Depends on every test case so it can only run after all of them (a single early dependency let TestNG run the
    // logout straight after it)
    @Test(priority = 14, description = "Logout from RCS portal", alwaysRun = true,
            dependsOnMethods = { "testValidateRCSPortalRedirection", "testTC01_ReportsNavigation", "testTC02_AllReportTabs",
                    "testTC03_CreateNewReportNavigation", "testTC04_CreateAndSaveReport", "testTC05_SearchCreatedReport",
                    "testTC06_CreatedReportDetails", "testTC07_DownloadReport" })
    public void testLogoutFromRCSPortal() {
        if (!assistantsPage.isOnRCSPortal()) {
            throw new SkipException("Not on the RCS portal - nothing to log out from");
        }
        reportsPage.closeMenus();
        assistantsPage.logoutFromRCSPortal();
        Assert.assertTrue(assistantsPage.isLoggedOut(), "Logout from RCS Portal failed");
        rcsHelper.closeRCSPortalAndSwitchBack();
    }
}
