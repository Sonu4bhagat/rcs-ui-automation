package helpers;

import org.openqa.selenium.WebDriver;
import pages.common.LoginPage;
import pages.rcs.NavigationPage;

public class MediaLibraryTestHelper {
    WebDriver driver;

    public MediaLibraryTestHelper(WebDriver driver) {
        this.driver = driver;
    }

    public void loginAndNavigateToMediaLibrary() {
        LoginPage loginPage = new LoginPage(driver);
        NavigationPage navigationPage = new NavigationPage(driver);

        // This Enterprise login has several wallets and their order on the selection screen is not fixed - the
        // first one is sometimes a wallet without RCS (e.g. Chat Bot only). Open the wallet with the most services
        // (the one with RCS), as EnterpriseRCSAssistantFlowTest does.
        loginPage.loginWithEnterpriseMaxServices();
        navigationPage.navigateToMediaLibrary();
    }
}
