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
import pages.rcs.MediaLibraryPage;
import pages.rcs.MediaLibraryPage.Category;
import pages.rcs.MediaLibraryPage.CategoryUploadResult;
import pages.rcs.MediaLibraryPage.DateFilterResult;
import pages.rcs.MediaLibraryPage.SearchChecks;
import pages.rcs.MediaLibraryPage.SearchResult;
import pages.rcs.MediaLibraryPage.UploadResult;
import pages.rcs.MediaLibraryPage.UploadRules;
import utils.ExtentReportManager;

import java.io.IOException;
import java.util.List;

/**
 * RCS Media Library flow (one continuous scenario):
 * Enterprise login -> Services -> RCS SSO -> RCS Dashboard (shared steps of RCSAssistantTestHelper) -> Media Library
 * (heading, listing, category tabs) -> uploads from All Files / Documents / Images / Videos, with files of other
 * categories tried from each tab -> search -> Last 7 Days -> delete every file this run uploaded -> logout.
 *
 * Files uploaded are copies of existing resources (src/main/resources) under run-unique names; supported formats
 * and size limits are read from the Upload dialog itself. The flows and checks are in {@link MediaLibraryPage},
 * locators in MediaLibraryLocators; this class only calls the steps and asserts.
 *
 * Ordering: every test depends on the one before it. Tests that start a new section use alwaysRun so one failed
 * section does not skip the others; they skip themselves when the Media Library was never reached. TC_09 (delete)
 * always runs, and anything still left is deleted again before logout / when the class ends.
 */
public class RCSMediaLibraryFlowTest extends BaseTest {

    private RCSAssistantTestHelper rcsHelper;
    private AssistantsPage assistantsPage;
    private MediaLibraryPage mediaPage;

    @BeforeClass
    public void setupPages() {
        rcsHelper = new RCSAssistantTestHelper(driver);
        assistantsPage = rcsHelper.getAssistantsPage();
        mediaPage = new MediaLibraryPage(driver);
        retainSession = true; // one continuous flow - stop BaseTest navigating back to login before each test
    }

    /** For alwaysRun tests: skip when the Media Library was never reached (login / SSO / navigation failed). */
    private void requireMediaLibrary() {
        if (!mediaPage.isMediaLibraryReachable()) {
            throw new SkipException("The RCS Media Library was not reached - see the earlier failed step");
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

    // ==================== Module A - Navigation and category tabs ====================

    @Test(priority = 7, description = "TC_01 - Media Library navigation, 'Media Library' heading and media listing",
            dependsOnMethods = "testValidateRCSPortalRedirection")
    public void testTC01_NavigateToMediaLibrary() {
        Assert.assertTrue(mediaPage.isMediaLibraryMenuVisible(), "Media Library is not shown in the side menu");
        String url = mediaPage.navigateToMediaLibrary();
        Assert.assertTrue(url.contains("/media/"), "Not redirected to the Media Library: " + url);
        Assert.assertEquals(mediaPage.getHeadingText(), "Media Library", "Page heading");
        Assert.assertTrue(mediaPage.isListingDisplayed(), "Media listing section is not shown");
    }

    @Test(priority = 8, description = "TC_02 - Category tabs All Files / Documents / Images / Videos",
            dependsOnMethods = "testTC01_NavigateToMediaLibrary")
    public void testTC02_VerifyCategoryTabs() {
        Assert.assertEquals(mediaPage.getTabNames(), MediaLibraryPage.EXPECTED_TABS, "Tabs shown / order");
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(mediaPage.tabProblems(mediaPage.checkTab("Documents")), List.of(), "Documents tab");
        soft.assertEquals(mediaPage.tabProblems(mediaPage.checkTab("Images")), List.of(), "Images tab");
        soft.assertEquals(mediaPage.tabProblems(mediaPage.checkTab("Videos")), List.of(), "Videos tab");
        soft.assertEquals(mediaPage.tabProblems(mediaPage.checkTab(MediaLibraryPage.ALL_FILES)), List.of(),
                "All Files tab");
        soft.assertAll();
    }

    // ==================== Module B - Upload from All Files ====================

    @Test(priority = 9, description = "TC_03 - Upload Media from All Files: every supported resource, one at a time",
            dependsOnMethods = { "testTC01_NavigateToMediaLibrary", "testTC02_VerifyCategoryTabs" }, alwaysRun = true)
    public void testTC03_UploadFromAllFiles() throws IOException {
        requireMediaLibrary();
        mediaPage.showTab(MediaLibraryPage.ALL_FILES);
        Assert.assertTrue(mediaPage.isUploadButtonDisplayed(), "Upload Media button not shown");
        Assert.assertTrue(mediaPage.isUploadButtonEnabled(), "Upload Media button not enabled");

        UploadRules rules = mediaPage.readUploadRules(MediaLibraryPage.ALL_FILES);
        Assert.assertFalse(rules.listed(Category.DOCUMENTS).isEmpty(), "No document formats listed: " + rules.lines());
        Assert.assertFalse(rules.listed(Category.IMAGES).isEmpty(), "No image formats listed: " + rules.lines());
        Assert.assertFalse(rules.listed(Category.VIDEOS).isEmpty(), "No video formats listed: " + rules.lines());

        List<UploadResult> uploads = mediaPage.uploadResources(MediaLibraryPage.ALL_FILES, "all",
                List.of(Category.values()));
        Assert.assertEquals(MediaLibraryPage.uploadProblems(uploads, MediaLibraryPage.ALL_FILES), List.of(),
                "Uploads from All Files");

        UploadResult unsupported = mediaPage.uploadUnsupportedFile();
        Assert.assertEquals(MediaLibraryPage.unsupportedProblems(unsupported), List.of(), "Unsupported file type");
    }

    // ==================== Modules C, D, E - Category uploads ====================

    @Test(priority = 10, description = "TC_04 - Document upload from Documents tab; image / video refused there",
            dependsOnMethods = { "testTC01_NavigateToMediaLibrary", "testTC03_UploadFromAllFiles" }, alwaysRun = true)
    public void testTC04_DocumentUpload() throws IOException {
        verifyCategoryUpload(Category.DOCUMENTS);
    }

    @Test(priority = 11, description = "TC_05 - Image upload from Images tab (thumbnail / preview); document / video refused there",
            dependsOnMethods = { "testTC01_NavigateToMediaLibrary", "testTC04_DocumentUpload" }, alwaysRun = true)
    public void testTC05_ImageUpload() throws IOException {
        verifyCategoryUpload(Category.IMAGES);
    }

    @Test(priority = 12, description = "TC_06 - Video upload from Videos tab; document / image refused there",
            dependsOnMethods = { "testTC01_NavigateToMediaLibrary", "testTC05_ImageUpload" }, alwaysRun = true)
    public void testTC06_VideoUpload() throws IOException {
        verifyCategoryUpload(Category.VIDEOS);
    }

    /** Shared steps and assertions of TC_04 - TC_06. */
    private void verifyCategoryUpload(Category tab) throws IOException {
        requireMediaLibrary();
        CategoryUploadResult result = mediaPage.uploadInCategoryTab(tab);
        Assert.assertFalse(result.rules().listed(tab).isEmpty(),
                tab.tab + " dialog lists no supported formats: " + result.rules().lines());
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(MediaLibraryPage.uploadProblems(result.uploads(), tab.tab), List.of(),
                "Uploads from " + tab.tab);
        soft.assertEquals(mediaPage.negativeProblems(result.negatives()), List.of(),
                "Files of other categories from " + tab.tab);
        soft.assertAll();
    }

    // ==================== Module F - Search ====================

    @Test(priority = 13, description = "TC_07 - Search by Name: full, partial and unknown name, clear, per category",
            dependsOnMethods = { "testTC01_NavigateToMediaLibrary", "testTC06_VideoUpload" }, alwaysRun = true)
    public void testTC07_SearchByName() {
        requireMediaLibrary();
        if (mediaPage.getUploaded().isEmpty()) {
            throw new SkipException("No file of this run is in the Media Library to search for");
        }
        SearchChecks s = mediaPage.runSearchChecks();
        String prefix = mediaPage.getRunPrefix();

        SoftAssert soft = new SoftAssert();
        soft.assertTrue(s.exact().names().contains(s.fullName()), "Full name search does not list " + s.fullName());
        soft.assertTrue(s.exact().names().stream().allMatch(n -> n.contains(s.fullName())),
                "Unrelated files listed for '" + s.fullName() + "': " + s.exact().names());
        soft.assertTrue(s.partial().names().stream().allMatch(n -> n.startsWith(prefix)),
                "Partial search lists other files: " + s.partial().names());
        soft.assertTrue(s.partialCoversRun(), "Partial search misses files of this run: " + s.partial().names());
        soft.assertTrue(s.unknown().names().isEmpty(), "Unknown name lists files: " + s.unknown().names());
        soft.assertTrue(s.unknown().emptyShown(), "No empty-list message for an unknown name");
        soft.assertEquals(s.unknown().emptyMessage(), MediaLibraryPage.EMPTY_MESSAGE, "Empty-list message");
        soft.assertEquals(s.searchTextAfterClear(), "", "Search text after clearing");
        soft.assertEquals(s.listAfterClear(), s.listBefore(), "List after clearing the search");
        soft.assertEquals(MediaLibraryPage.categorySearchProblems(s.categories()), List.of(),
                "Search in the category tabs");
        soft.assertAll();
    }

    // ==================== Module G - Date range ====================

    @Test(priority = 14, description = "TC_08 - Last 7 Days: every card uploaded within the range, new upload included",
            dependsOnMethods = { "testTC01_NavigateToMediaLibrary", "testTC07_SearchByName" }, alwaysRun = true)
    public void testTC08_Last7DaysFilter() throws IOException {
        requireMediaLibrary();
        DateFilterResult result = mediaPage.filterLast7Days();
        Assert.assertTrue(result.newUpload().uploaded(), "Test file for the date filter was not uploaded: "
                + result.newUpload().outcome());
        Assert.assertNotNull(result.shownFrom(), "Date range not shown in the input: '" + mediaPage.getDateRangeText() + "'");

        SoftAssert soft = new SoftAssert();
        // Last 7 Days = today and the 6 days before, in the browser's time zone
        soft.assertEquals(result.shownTo(), result.today(), "Range end (zone " + result.zone() + ")");
        soft.assertEquals(result.shownFrom(), result.today().minusDays(6), "Range start (zone " + result.zone() + ")");
        soft.assertFalse(result.cards().isEmpty(), "No media listed for Last 7 Days, though a file was uploaded today");
        soft.assertTrue(result.outside().isEmpty(), "Cards uploaded outside the range: " + result.outside());
        soft.assertTrue(result.undated().isEmpty(), "Cards without a readable upload date: " + result.undated());
        soft.assertTrue(result.newFileListed(), "New upload " + result.newUpload().uploadedName()
                + " is not listed for Last 7 Days");
        soft.assertAll();
    }

    // ==================== Module H - Delete this run's uploads ====================

    @Test(priority = 15, description = "TC_09 - Delete every file uploaded by this run (only those) and verify",
            dependsOnMethods = { "testTC01_NavigateToMediaLibrary", "testTC08_Last7DaysFilter" }, alwaysRun = true)
    public void testTC09_DeleteUploadedMedia() {
        requireMediaLibrary();
        if (mediaPage.getUploaded().isEmpty()) {
            throw new SkipException("No file of this run to delete");
        }
        SoftAssert soft = new SoftAssert();
        soft.assertEquals(MediaLibraryPage.deleteProblems(mediaPage.deleteUploadedFiles()), List.of(),
                "Deletion of this run's files");
        SearchResult leftover = mediaPage.searchInTab(MediaLibraryPage.ALL_FILES, mediaPage.getRunPrefix());
        soft.assertTrue(leftover.names().isEmpty(), "Files of this run still listed: " + leftover.names());
        mediaPage.clearSearchAndList();
        soft.assertAll();
    }

    // ==================== Logout ====================

    @Test(priority = 16, description = "Logout from RCS portal",
            dependsOnMethods = { "testValidateRCSPortalRedirection", "testTC09_DeleteUploadedMedia" }, alwaysRun = true)
    public void testLogoutFromRCSPortal() {
        requireMediaLibrary();
        List<String> left = mediaPage.deleteRemainingQuietly(); // in case TC_09 did not finish
        if (!left.isEmpty()) {
            ExtentReportManager.logWarning("Files of this run that could not be deleted: " + left);
        }
        assistantsPage.logoutFromRCSPortal();
        Assert.assertTrue(assistantsPage.isLoggedOut(), "Logout from RCS Portal failed");
        rcsHelper.closeRCSPortalAndSwitchBack();
    }

    /** Last resort when the flow stopped before logout: delete what this run still has in the library. */
    @AfterClass(alwaysRun = true)
    public void cleanUpUploadedMedia() {
        if (mediaPage != null && !mediaPage.getUploaded().isEmpty()) {
            mediaPage.deleteRemainingQuietly();
        }
    }
}
