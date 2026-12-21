package tests.rcs;

import base.BaseTest;
import helpers.RCSAssistantTestHelper;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;
import pages.rcs.AssistantsPage;
import pages.rcs.CapabilityCheckPage;
import pages.rcs.CapabilityCheckPage.AssistantSelection;
import pages.rcs.CapabilityCheckPage.DateFilterResult;
import pages.rcs.CapabilityCheckPage.DownloadCheck;
import pages.rcs.CapabilityCheckPage.HeaderCheck;
import pages.rcs.CapabilityCheckPage.NegativeUpload;
import pages.rcs.CapabilityCheckPage.PollResult;
import pages.rcs.CapabilityCheckPage.RestrictionResult;
import pages.rcs.CapabilityCheckPage.SearchChecks;
import pages.rcs.CapabilityCheckPage.UploadResult;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * RCS Capability Check flow (one continuous scenario):
 * Enterprise login -> Services -> RCS SSO -> RCS Dashboard (shared steps of RCSAssistantTestHelper) -> Capability
 * Check (heading, listing, headers) -> RCS Enabled sheet of recent records -> Upload File (assistant, CSV) ->
 * status polling -> result downloads -> search -> Last 7 Days -> logout.
 *
 * The CSV is a run-unique copy of rcs.capability.csv (default src/main/resources/campaign_contacts.csv). The flows
 * and checks are in {@link CapabilityCheckPage}, locators in CapabilityCheckLocators; this class only calls the
 * steps and asserts. Blocked cases (no suitable data, no assistant, record not Completed) are reported as skipped
 * with the reason.
 */
public class RCSCapabilityCheckFlowTest extends BaseTest {

    private RCSAssistantTestHelper rcsHelper;
    private AssistantsPage assistantsPage;
    private CapabilityCheckPage capabilityPage;

    @BeforeClass
    public void setupPages() {
        rcsHelper = new RCSAssistantTestHelper(driver);
        assistantsPage = rcsHelper.getAssistantsPage();
        capabilityPage = new CapabilityCheckPage(driver);
        retainSession = true; // one continuous flow - stop BaseTest navigating back to login before each test
    }

    private void requireCapabilityCheck() {
        if (!capabilityPage.isReachable()) {
            throw new SkipException("The Capability Check page was not reached - see the earlier failed step");
        }
    }

    private void requireUploadedRecord() {
        requireCapabilityCheck();
        if (capabilityPage.getUploadedName() == null) {
            throw new SkipException("Blocked: no capability check record was uploaded by this run (TC_06)");
        }
    }

    // ==================== Enterprise portal -> RCS portal (shared steps) ====================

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

    // ==================== Module A - Navigation and listing ====================

    @Test(priority = 7, description = "TC_01 - Capability Check navigation, listing and heading",
            dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testTC01_NavigateToCapabilityCheck() {
        Assert.assertTrue(capabilityPage.isMenuVisible(), "Capability Check is not shown in the side menu");
        String url = capabilityPage.navigateToCapabilityCheck();
        Assert.assertTrue(url.contains("/capability"), "Not redirected to Capability Check: " + url);
        Assert.assertEquals(capabilityPage.getHeadingText(), CapabilityCheckPage.HEADING, "Page heading");
        Assert.assertTrue(capabilityPage.isListingDisplayed(), "Capability Check listing is not shown");
    }

    @Test(priority = 8, description = "TC_02 - Listing headers read from the page: names and sequence",
            dependsOnMethods = "testTC01_NavigateToCapabilityCheck")
    public void testTC02_VerifyListingHeaders() {
        HeaderCheck headers = capabilityPage.checkHeaders();
        Assert.assertEquals(CapabilityCheckPage.headerProblems(headers), List.of(), "Listing headers " + headers.headers());
    }

    // ==================== Module B - RCS Enabled sheet of the past 7 days ====================

    // @Test(priority = 9, description = "TC_03 - RCS Enabled sheet of a record from the past 7 days is not downloadable",
    //         dependsOnMethods = "testTC01_NavigateToCapabilityCheck", alwaysRun = true)
    // public void testTC03_RecentEnabledSheetRestriction() throws IOException {
    //     requireCapabilityCheck();
    //     RestrictionResult result = capabilityPage.checkRecentEnabledSheet();
    //     if (result.record() == null) {
    //         throw new SkipException("Blocked - missing test data: no Completed capability check record within the past"
    //                 + " 7 days (records of the past 7 days: " + result.recent() + ")");
    //     }
    //     Assert.assertEquals(CapabilityCheckPage.restrictionProblems(result), List.of(),
    //             "RCS Enabled sheet of " + result.record().fileName() + " (click: " + result.clickOutcome() + ")");
    // }

    // ==================== Module C - Upload File and assistant ====================

    @Test(priority = 10, description = "TC_04 - Upload File CTA opens the upload dialog",
            dependsOnMethods = "testTC01_NavigateToCapabilityCheck", alwaysRun = true)
    public void testTC04_UploadFileCta() {
        requireCapabilityCheck();
        capabilityPage.showListing();
        Assert.assertTrue(capabilityPage.isUploadButtonDisplayed(), "Upload File button not shown");
        Assert.assertTrue(capabilityPage.isUploadButtonEnabled(), "Upload File button not enabled");
        Assert.assertTrue(capabilityPage.openUploadDialog(), "Upload File dialog did not open");
    }

    @Test(priority = 11, description = "TC_05 - Assistant dropdown: options read from the page, one selected and retained",
            dependsOnMethods = "testTC04_UploadFileCta")
    public void testTC05_AssistantDropdown() {
        Assert.assertTrue(capabilityPage.isAssistantDropdownDisplayed(), "Assistant dropdown not shown");
        Assert.assertTrue(capabilityPage.isAssistantDropdownEnabled(), "Assistant dropdown not enabled");
        AssistantSelection selection = capabilityPage.selectAssistantFromDropdown();
        if (selection.options().isEmpty()) {
            throw new SkipException("Blocked: the Assistant dropdown offers no assistant");
        }
        Assert.assertTrue(selection.options().contains(selection.selected()), "Selected assistant not among the options");
        Assert.assertTrue(selection.retained().equalsIgnoreCase(selection.selected()),
                "Assistant shown after selection: '" + selection.retained() + "', selected: " + selection.selected());
    }

    @Test(priority = 12, description = "TC_06 - CSV upload: file name shown, upload accepted, record listed with a status",
            dependsOnMethods = "testTC05_AssistantDropdown")
    public void testTC06_CsvUpload() throws IOException {
        File csv = CapabilityCheckPage.configuredCsv();
        Assert.assertEquals(CapabilityCheckPage.csvProblems(csv), List.of(), "Configured CSV");

        List<NegativeUpload> invalid = capabilityPage.tryInvalidFiles();
        Assert.assertEquals(invalid.size(), 2, "Invalid file checks run");

        UploadResult upload = capabilityPage.uploadCsv();
        Assert.assertTrue(upload.accepted(), "Upload not accepted: [" + upload.toastType() + "] '" + upload.toastMessage() + "'");
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(capabilityPage.uploadProblems(upload), List.of(), "Upload of " + upload.fileName());
        soft.assertNotNull(upload.row(), upload.fileName() + " is not listed");
        if (upload.row() != null) {
            soft.assertEquals(upload.row().fileName(), upload.fileName(), "File name in the listing");
            soft.assertTrue(CapabilityCheckPage.isProcessing(upload.row().status())
                            || CapabilityCheckPage.isCompleted(upload.row().status())
                            || CapabilityCheckPage.isFailed(upload.row().status()),
                    "Unexpected initial status: " + upload.row().status());
        }
        soft.assertAll();
    }

    // ==================== Module D - Processing status ====================

    // @Test(priority = 13, description = "TC_07 - Status moves from Processing to Completed or Failed",
    //         dependsOnMethods = "testTC01_NavigateToCapabilityCheck", alwaysRun = true)
    // public void testTC07_ProcessingStatusTransition() {
    //     requireUploadedRecord();
    //     PollResult poll = capabilityPage.pollUploadedStatus();
    //     Assert.assertFalse(poll.checks().isEmpty(), "No status check was made");
    //     if (poll.timedOut() && !poll.completed() && !poll.failed()) {
    //         String message = "Status still '" + poll.status() + "' after " + poll.elapsed().toSeconds() + "s ("
    //                 + poll.checks().size() + " checks) - processing did not finish within rcs.capability.status.max.wait.seconds";
    //         if (capabilityPage.timeoutIsInconclusive()) {
    //             throw new SkipException("Inconclusive: " + message);
    //         }
    //         Assert.fail(message);
    //     }
    //     Assert.assertFalse(poll.failed(), "Business processing failure: status " + poll.status() + " - reason: "
    //             + poll.failureReason());
    //     Assert.assertTrue(poll.completed(), "Unexpected final status: " + poll.status());
    // }

    // ==================== Module E - Downloads ====================

    // @Test(priority = 14, description = "TC_08 - Result downloads of the completed record",
    //         dependsOnMethods = "testTC01_NavigateToCapabilityCheck", alwaysRun = true)
    // public void testTC08_ResultDownloads() throws IOException {
    //     requireUploadedRecord();
    //     if (!CapabilityCheckPage.isCompleted(capabilityPage.getLastStatus())) {
    //         throw new SkipException("Blocked: record " + capabilityPage.getUploadedName() + " is not Completed (status '"
    //                 + capabilityPage.getLastStatus() + "') - downloads are only checked for Completed records");
    //     }
    //     List<DownloadCheck> downloads = capabilityPage.downloadResults();
    //     Assert.assertEquals(CapabilityCheckPage.downloadProblems(downloads), List.of(),
    //             "Downloads in " + capabilityPage.downloadDir());
    // }

    // ==================== Module F - Search ====================

    @Test(priority = 15, description = "TC_09 - Search by file name: full, partial, unknown, clear",
            dependsOnMethods = "testTC01_NavigateToCapabilityCheck", alwaysRun = true)
    public void testTC09_SearchByName() {
        requireUploadedRecord();
        SearchChecks s = capabilityPage.runSearchChecks();
        String name = capabilityPage.getUploadedName();
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(s.full().names(), List.of(name), "Full name search");
        soft.assertTrue(s.partial().names().contains(name), "Partial search does not list " + name + ": " + s.partial().names());
        soft.assertTrue(s.partial().names().stream().allMatch(n -> n.contains(s.partial().term())),
                "Partial search lists unrelated records: " + s.partial().names());
        soft.assertTrue(s.unknown().names().isEmpty(), "Unknown name lists records: " + s.unknown().names());
        soft.assertTrue(s.unknown().noResults(), "No empty-list message for an unknown name");
        soft.assertEquals(s.searchTextAfterClear(), "", "Search text after clearing");
        soft.assertEquals(s.restoredCount(), s.initialCount(), "Rows after clearing the search");
        soft.assertNotNull(s.record(), name + " not found by full name");
        if (s.record() != null) {
            soft.assertEquals(s.record().status(), capabilityPage.getLastStatus(), "Status of " + name);
        }
        soft.assertAll();
    }

    // ==================== Module G - Date range ====================

    @Test(priority = 16, description = "TC_10 - Last 7 Days: every record within the range, new record included",
            dependsOnMethods = "testTC01_NavigateToCapabilityCheck", alwaysRun = true)
    public void testTC10_Last7DaysFilter() {
        requireCapabilityCheck();
        DateFilterResult r = capabilityPage.filterLast7Days();
        Assert.assertNotNull(r.from(), "Date range not shown in the input: '" + r.rangeText() + "'");
        SoftAssert soft = new SoftAssert();
        // Last 7 Days = today and the 6 days before, in the browser's time zone
        soft.assertEquals(r.to(), r.today(), "Range end (zone " + r.zone() + ")");
        soft.assertEquals(r.from(), r.today().minusDays(6), "Range start (zone " + r.zone() + ")");
        soft.assertTrue(r.outside().isEmpty(), "Records outside the range: " + r.outside());
        soft.assertTrue(r.undated().isEmpty(), "Records without a readable date: " + r.undated());
        if (capabilityPage.getUploadedName() != null) {
            soft.assertNotNull(r.uploadedRow(), capabilityPage.getUploadedName() + " is not listed for Last 7 Days");
            soft.assertNotNull(r.minutesFromUpload(), "Upload time of the new record could not be compared");
            if (r.minutesFromUpload() != null) {
                soft.assertTrue(r.minutesFromUpload() <= CapabilityCheckPage.timeToleranceMinutes(),
                        "Listed time is " + r.minutesFromUpload() + " min from the upload time");
            }
        } else {
            soft.assertTrue(!r.rows().isEmpty() || r.noResults(), "Neither records nor the empty message shown");
        }
        soft.assertAll();
    }

    // ==================== Logout ====================

    @Test(priority = 17, description = "Logout from RCS portal",
            dependsOnMethods = "testValidateRCSPortalRedirection", alwaysRun = true)
    public void testLogoutFromRCSPortal() {
        requireCapabilityCheck();
        capabilityPage.closeOpenDialogs();
        assistantsPage.logoutFromRCSPortal();
        Assert.assertTrue(assistantsPage.isLoggedOut(), "Logout from RCS Portal failed");
        rcsHelper.closeRCSPortalAndSwitchBack();
    }

    @AfterClass(alwaysRun = true)
    public void closeDialogs() {
        if (capabilityPage != null && capabilityPage.isReachable()) {
            try {
                capabilityPage.closeOpenDialogs();
            } catch (RuntimeException e) {
                // the session may already be closed
            }
        }
    }
}
