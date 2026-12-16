package tests.rcs;

import base.BaseTest;
import enums.UserRole;
import helpers.MediaLibraryTestHelper;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import pages.rcs.MediaLibraryPage;

public class MediaLibraryTest extends BaseTest {

    MediaLibraryTestHelper helper;
    MediaLibraryPage mediaLibraryPage;

    @BeforeClass
    public void setupOnceForAllTests() {
        helper = new MediaLibraryTestHelper(driver);
        mediaLibraryPage = new MediaLibraryPage(driver);
        // Both tests check the RCS Media Library page opened once below - without this, BaseTest sends the
        // browser back to the Vault login page before every test
        retainSession = true;
        sessionRole = UserRole.ENTERPRISE;

        // Login and navigate to Media Library
        helper.loginAndNavigateToMediaLibrary();
    }

    @Test(priority = 1)
    public void verifyMediaLibraryPageLoaded() {
        Assert.assertTrue(mediaLibraryPage.isMediaLibraryPageLoaded(),
                "Media Library page did not load correctly");
        System.out.println("Media Library page loaded successfully");
    }

    @Test(priority = 2)
    public void verifyMediaLibraryTabVisible() {
        Assert.assertTrue(mediaLibraryPage.isMediaLibraryTabVisible(),
                "Media Library tab is not visible");
        System.out.println("Media Library tab is visible");
    }
}
