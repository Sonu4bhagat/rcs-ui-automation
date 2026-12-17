package helpers;

import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.SkipException;
import pages.common.LoginPage;
import pages.enterprise.ServicesPage;
import pages.rcs.AssistantsPage;
import utils.ExtentReportManager;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Helper for EnterpriseRCSAssistantFlowTest: the multi-step parts of the flow (login, SSO into the RCS portal,
 * list / filter / edit sequences) and the state they share across tests (windows, list URL).
 * Single page actions and checks stay in {@link AssistantsPage}; locators stay in AssistantsPageLocators.
 */
public class RCSAssistantTestHelper {

    private final WebDriver driver;
    private final LoginPage loginPage;
    private final ServicesPage servicesPage;
    private final AssistantsPage assistantsPage;

    private String mainWindowHandle;
    private String rcsWindowHandle;
    private int selectedServiceRow = -1;
    private String selectedServiceAccount;
    private String assistantListUrl;

    /** Outcome of a list filter: the status chosen and whether the list then showed rows or the no-data message. */
    public record FilterResult(String status, int rowCount, boolean noDataShown, List<String> statuses) {
    }

    /** Values entered in the Edit form and what the portal showed / stored afterwards. */
    public record ContactEditResult(String newName, String listedName, String mobile, String website,
            boolean previewShown, String storedPhone, String storedWebsite) {
    }

    public RCSAssistantTestHelper(WebDriver driver) {
        this.driver = driver;
        this.loginPage = new LoginPage(driver);
        this.servicesPage = new ServicesPage(driver);
        this.assistantsPage = new AssistantsPage(driver);
    }

    // ==================== Enterprise portal -> RCS portal ====================

    /** Logs in as Enterprise and opens the wallet with the most services (the one with RCS). */
    public void loginAsEnterprise() {
        ExtentReportManager.logStep("Login as Enterprise user");
        loginPage.loginWithEnterpriseMaxServices();
        ExtentReportManager.logPass("Successfully logged in as Enterprise");
    }

    /** Opens the Services tab once the dashboard has loaded. */
    public void navigateToServices() {
        ExtentReportManager.logStep("Navigate to Services tab");
        try {
            new WebDriverWait(driver, Duration.ofSeconds(15)).until(ExpectedConditions.urlContains("dashboard"));
            Thread.sleep(3000); // let the dashboard widgets finish loading before leaving the page
        } catch (TimeoutException e) {
            System.out.println("Dashboard URL not seen within 15s - opening Services anyway");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        servicesPage.clickServicesTab();
        ExtentReportManager.logPass("Navigated to Services tab");
    }

    /** Opens the RCS service details page. */
    public void openRCSService() {
        ExtentReportManager.logStep("Open RCS Service details");
        servicesPage.clickServiceCardViewDetails("RCS");
        servicesPage.waitForServiceDetailsPageLoad();
        ExtentReportManager.logPass("Navigated to RCS Service details");
    }

    /**
     * Finds the first active RCS service account and remembers it for the SSO step.
     *
     * @return row of the account, or -1 when none is found
     */
    public int identifyActiveServiceAccount() {
        ExtentReportManager.logStep("Identify Active Service Account");
        servicesPage.applyActiveFilter();

        if (servicesPage.getRowCount() == 0) {
            selectedServiceRow = servicesPage.findFirstNonFailedServiceRow();
        } else {
            selectedServiceRow = servicesPage.findFirstActiveServiceRow();
            if (selectedServiceRow == -1) {
                selectedServiceRow = 1;
            }
        }

        if (selectedServiceRow > 0) {
            selectedServiceAccount = servicesPage.getServiceName(selectedServiceRow);
            ExtentReportManager.logInfo(
                    "Found Active Service Account: " + selectedServiceAccount + " at row " + selectedServiceRow);
        } else {
            ExtentReportManager.logWarning("No active service account found");
        }
        return selectedServiceRow;
    }

    /**
     * Clicks the SSO icon of the selected account and switches to the RCS portal tab.
     *
     * @return true when the RCS portal tab opened
     */
    public boolean performSSO() {
        ExtentReportManager.logStep("Perform SSO to RCS Portal");
        if (selectedServiceRow <= 0) {
            selectedServiceRow = 1;
        }

        mainWindowHandle = driver.getWindowHandle();
        // Only active accounts offer SSO - a suspended RCS account shows just the View icon
        if (!servicesPage.isSSOIconAvailable(selectedServiceRow)) {
            throw new SkipException("No SSO icon for the RCS service account in row " + selectedServiceRow
                    + " (the account is likely not Active) - the RCS Assistant flow needs an active RCS account");
        }
        servicesPage.clickSSOIcon(selectedServiceRow);

        try {
            Thread.sleep(2000);
            servicesPage.switchToNewTab();
            rcsWindowHandle = driver.getWindowHandle();

            if (driver.getCurrentUrl().contains("page-not-found")) {
                ExtentReportManager.logWarning("Landed on Page-Not-Found, refreshing...");
                driver.navigate().refresh();
                Thread.sleep(2000);
            }
            ExtentReportManager.logPass("SSO to RCS Portal successful");
            return true;
        } catch (Exception e) {
            ExtentReportManager.logWarning("SSO failed: " + e.getMessage());
            return false;
        }
    }

    /** True when the RCS portal is shown after SSO. */
    public boolean validateRCSPortalRedirection() {
        ExtentReportManager.logStep("Validate RCS Portal redirection");
        boolean onRCSPortal = assistantsPage.isOnRCSPortal();
        if (onRCSPortal) {
            ExtentReportManager.logPass("Successfully redirected to RCS Portal");
        } else {
            ExtentReportManager.logWarning("Not on RCS Portal");
        }
        return onRCSPortal;
    }

    // ==================== Manage Assistants list ====================

    /** Opens Manage Assistants and remembers the list URL for the later steps. */
    public void navigateToManageAssistants() {
        ExtentReportManager.logStep("Navigate to Manage Assistants");
        assistantListUrl = assistantsPage.navigateToManageAssistants();
        ExtentReportManager.logPass("Manage Assistants opened");
    }

    /** Reloads the Manage Assistants list (leaves any wizard and clears search / filters). */
    public void backToAssistantList() {
        assistantsPage.openAssistantList(assistantListUrl);
    }

    /** Status shown in the list for the assistant (waits for it to be listed). */
    public String getAssistantStatus(String assistantName) {
        backToAssistantList();
        return assistantsPage.getAssistantStatus(assistantName);
    }

    /**
     * Searches the list for the first 4 characters of the name, checks every listed name contains them, then
     * clears the search.
     *
     * @return true when the search results match
     */
    public boolean searchByNamePrefixAndValidate(String assistantName) {
        String searchText = assistantName.substring(0, Math.min(4, assistantName.length()));
        ExtentReportManager.logStep("Search assistants for: " + searchText);
        assistantsPage.searchAssistants(searchText);
        boolean matching = assistantsPage.doListedNamesContain(searchText);
        assistantsPage.clearSearch();
        return matching;
    }

    /** Filters the list by the given status, reads the result, then reloads the unfiltered list. */
    public FilterResult filterByStatus(String status) {
        ExtentReportManager.logStep("Filter assistants by status: " + status);
        try {
            String selected = assistantsPage.applyStatusFilter(status);
            return readFilterResult(selected);
        } finally {
            backToAssistantList();
        }
    }

    /** Filters the list by Last 30 Days and a random status, reads the result, then reloads the unfiltered list. */
    public FilterResult filterByLast30DaysAndRandomStatus() {
        ExtentReportManager.logStep("Filter assistants by Last 30 Days and a random status");
        backToAssistantList();
        try {
            String selected = assistantsPage.applyLast30DaysAndRandomStatusFilter();
            return readFilterResult(selected);
        } finally {
            backToAssistantList();
        }
    }

    private FilterResult readFilterResult(String selectedStatus) {
        List<String> statuses = assistantsPage.getListedStatuses();
        return new FilterResult(selectedStatus, assistantsPage.getAssistantNameCells().size(),
                assistantsPage.isNoAssistantMessageDisplayed(), statuses);
    }

    // ==================== View / Edit ====================

    /** Finds the assistant in the list and opens its View page. Returns the name the list showed. */
    public String openAssistantView(String assistantName) {
        backToAssistantList();
        assistantsPage.waitForAssistantInSearch(assistantName);
        return assistantsPage.openFirstAssistantView();
    }

    /** Finds the assistant, renames it to a random name and saves. Returns the new name. */
    public String renameAssistant(String assistantName) {
        ExtentReportManager.logStep("Rename assistant: " + assistantName);
        backToAssistantList();
        assistantsPage.waitForAssistantInSearch(assistantName);
        assistantsPage.openEditAssistantForm();
        String newName = assistantsPage.updateAssistantNameAndNext();
        assistantsPage.saveUpdatedAssistant();
        return newName;
    }

    /** Waits until the assistant is listed (the list can lag behind a change). Returns the name the list shows. */
    public String waitForAssistantListed(String assistantName) {
        backToAssistantList();
        return assistantsPage.waitForAssistantInSearch(assistantName);
    }

    /**
     * Edits the assistant's name, business phone and website, saves, then reads back what was stored.
     * When the assistant is not found by search, the first listed assistant is edited instead.
     */
    public ContactEditResult editNameAndContactDetails(String assistantName) {
        ExtentReportManager.logStep("Edit name, phone and website of: " + assistantName);
        backToAssistantList();
        try {
            if (assistantName != null) {
                try {
                    assistantsPage.waitForAssistantInSearch(assistantName);
                } catch (TimeoutException e) {
                    ExtentReportManager.logWarning("'" + assistantName
                            + "' not found by search - editing the first listed assistant");
                    backToAssistantList();
                }
            }

            assistantsPage.openEditAssistantForm();
            String newName = assistantsPage.updateAssistantNameAndNext();

            Random random = new Random();
            String mobile = String.format("9%09d", random.nextInt(1_000_000_000)); // always 10 digits
            String website = "https://www.example" + random.nextInt(1000) + ".com";
            boolean previewShown = assistantsPage.updateMobileAndWebsiteAndCheckPreview(mobile, website);
            assistantsPage.saveUpdatedAssistant();

            String listedName = assistantsPage.waitForAssistantInSearch(newName);
            Map<String, String> stored = assistantsPage.readFirstAssistantDetails();
            return new ContactEditResult(newName, listedName, mobile, website, previewShown,
                    stored.get("phone"), stored.get("website"));
        } finally {
            // Leave the Edit form so the next step starts from the list
            backToAssistantList();
        }
    }

    // ==================== Windows ====================

    /** Closes the RCS portal tab and switches back to the Enterprise portal. */
    public void closeRCSPortalAndSwitchBack() {
        ExtentReportManager.logStep("Close RCS Portal and switch back");
        if (rcsWindowHandle != null && !rcsWindowHandle.equals(mainWindowHandle)) {
            driver.switchTo().window(rcsWindowHandle);
            driver.close();
        }
        if (mainWindowHandle != null) {
            driver.switchTo().window(mainWindowHandle);
        }
    }

    public void switchBackToMainWindow() {
        if (mainWindowHandle != null) {
            driver.switchTo().window(mainWindowHandle);
        }
    }

    /**
     * Complete flow: Login -> Services -> RCS -> SSO -> Manage Assistants.
     *
     * @return true when the whole navigation succeeded
     */
    public boolean completeNavigationToRCSAssistants() {
        try {
            loginAsEnterprise();
            navigateToServices();
            openRCSService();
            if (identifyActiveServiceAccount() <= 0) {
                ExtentReportManager.logWarning("No active service account found, using first row");
            }
            if (!performSSO() || !validateRCSPortalRedirection()) {
                return false;
            }
            navigateToManageAssistants();
            return true;
        } catch (Exception e) {
            ExtentReportManager.logWarning("Navigation failed: " + e.getMessage());
            return false;
        }
    }

    // ==================== Getters ====================

    public AssistantsPage getAssistantsPage() {
        return assistantsPage;
    }

    public ServicesPage getServicesPage() {
        return servicesPage;
    }

    public LoginPage getLoginPage() {
        return loginPage;
    }

    public String getMainWindowHandle() {
        return mainWindowHandle;
    }

    public String getRCSWindowHandle() {
        return rcsWindowHandle;
    }

    public String getSelectedServiceAccount() {
        return selectedServiceAccount;
    }

    public int getSelectedServiceRow() {
        return selectedServiceRow;
    }

    public String getAssistantListUrl() {
        return assistantListUrl;
    }
}
