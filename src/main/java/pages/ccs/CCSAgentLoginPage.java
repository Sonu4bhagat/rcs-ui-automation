package pages.ccs;

import locators.ccs.CCSAgentLoginPageLocators;
import org.openqa.selenium.*;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;
import utils.ExtentReportManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Page Object for the CCS-Live agent sign-in page (the application root, Username/Password), the agent login
 * configuration form shown after signing in (Select Type, Select Campaign, Submit), and the Agent Live Dashboard
 * (/agent/live-new) it leads to.
 */
public class CCSAgentLoginPage {
    private final WebDriver driver;
    private final WebDriverWait wait;
    private static final int DEFAULT_TIMEOUT = 30;
    private static final int HEADLESS_TIMEOUT = 45;

    public static final String AGENT_DASHBOARD_PATH = "/agent/live-new";

    public CCSAgentLoginPage(WebDriver driver) {
        this.driver = driver;
        int timeout = base.DriverFactory.isHeadlessModeEnabled() ? HEADLESS_TIMEOUT : DEFAULT_TIMEOUT;
        wait = new WebDriverWait(driver, Duration.ofSeconds(timeout));
    }

    // ==================== Agent sign-in ====================

    /** Root of the CCS-Live application (e.g. https://test.smartping.ai/), where agents sign in. */
    public static String getSignInUrl() {
        java.net.URI uri = java.net.URI.create(CCSLivePage.getConfiguredUrl());
        return uri.getScheme() + "://" + uri.getAuthority() + "/";
    }

    /** Opens the agent sign-in page in the current tab; returns true when its Username/Password form is shown. */
    public boolean openSignInPage() {
        ExtentReportManager.logStep("Open the agent sign-in page: " + getSignInUrl());
        driver.get(getSignInUrl());
        try {
            wait.until(ExpectedConditions.visibilityOfElementLocated(CCSAgentLoginPageLocators.SIGN_IN_USERNAME));
            wait.until(ExpectedConditions.visibilityOfElementLocated(CCSAgentLoginPageLocators.SIGN_IN_PASSWORD));
            waitForLoadingOverlay();
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    /** Signs in as the agent. The password is never logged. */
    public void signIn(String username, String password) {
        ExtentReportManager.logStep("Sign in as agent: " + username + " (password from the Users tab, not shown)");
        waitForLoadingOverlay();
        WebElement user = wait.until(d -> firstVisible(CCSAgentLoginPageLocators.SIGN_IN_USERNAME));
        user.clear();
        user.sendKeys(username);
        WebElement pass = wait.until(d -> firstVisible(CCSAgentLoginPageLocators.SIGN_IN_PASSWORD));
        pass.clear();
        pass.sendKeys(password);
        // Use the visible, enabled Login button (the page can hold more than one matching button)
        WebElement login = null;
        try {
            login = new WebDriverWait(driver, Duration.ofSeconds(15)).until(d -> d.findElements(CCSAgentLoginPageLocators.SIGN_IN_BUTTON)
                    .stream().filter(b -> b.isDisplayed() && b.isEnabled()).findFirst().orElse(null));
        } catch (TimeoutException e) {
            System.out.println("[WARN] No visible enabled Login button - submitting with Enter");
        }
        if (login == null) {
            pass.sendKeys(Keys.ENTER);
            return;
        }
        waitForLoadingOverlay();
        try {
            login.click();
        } catch (ElementClickInterceptedException e) {
            // The "Loading" overlay came back over the form - wait for it again, then retry once
            System.out.println("[WARN] Login click intercepted by the loading overlay - waiting and retrying");
            waitForLoadingOverlay();
            try {
                login.click();
            } catch (ElementClickInterceptedException again) {
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", login);
            }
        }
    }

    /** Waits (up to 60s) until the full-page "Loading" overlay of the sign-in page is gone. */
    private void waitForLoadingOverlay() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(60))
                    .until(ExpectedConditions.invisibilityOfElementLocated(CCSAgentLoginPageLocators.LOADING_OVERLAY));
        } catch (TimeoutException e) {
            System.out.println("[WARN] Sign-in page 'Loading' overlay still shown after 60s");
        }
    }

    /** First displayed element matching the locator, or null (so it can be used inside a wait). */
    private WebElement firstVisible(By locator) {
        for (WebElement e : driver.findElements(locator)) {
            try {
                if (e.isDisplayed()) return e;
            } catch (StaleElementReferenceException ignored) { }
        }
        return null;
    }

    /** Waits until the agent login configuration form is shown (it loads after the tab opens). */
    public boolean waitForLoginForm() {
        try {
            wait.until(ExpectedConditions.visibilityOfElementLocated(CCSAgentLoginPageLocators.LOGIN_TYPE_SELECT));
            wait.until(ExpectedConditions.visibilityOfElementLocated(CCSAgentLoginPageLocators.CAMPAIGN_SELECT));
            System.out.println("[INFO] Agent login form loaded: " + CCSLivePage.stripQuery(driver.getCurrentUrl()));
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    public boolean isDisplayed(By locator) {
        List<WebElement> elements = driver.findElements(locator);
        return !elements.isEmpty() && elements.get(0).isDisplayed();
    }

    public List<String> getFormLabels() {
        List<String> labels = new ArrayList<>();
        for (WebElement label : driver.findElements(CCSAgentLoginPageLocators.FORM_LABELS)) {
            if (label.isDisplayed() && !label.getText().trim().isEmpty()) {
                labels.add(label.getText().trim());
            }
        }
        return labels;
    }

    // ==================== Select Type ====================

    public List<String> getLoginTypeOptions() {
        List<String> options = new ArrayList<>();
        for (WebElement option : new Select(driver.findElement(CCSAgentLoginPageLocators.LOGIN_TYPE_SELECT)).getOptions()) {
            options.add(option.getText().trim());
        }
        return options;
    }

    /** Selects the login type whose text matches {@code type} case-insensitively (the option reads "Webrtc"). */
    public void selectLoginType(String type) {
        ExtentReportManager.logStep("Select Type: " + type);
        Select select = new Select(wait.until(ExpectedConditions.elementToBeClickable(CCSAgentLoginPageLocators.LOGIN_TYPE_SELECT)));
        for (WebElement option : select.getOptions()) {
            if (option.getText().trim().equalsIgnoreCase(type)) {
                select.selectByVisibleText(option.getText());
                return;
            }
        }
        throw new NoSuchElementException("Login type not offered: " + type);
    }

    public String getSelectedLoginType() {
        return new Select(driver.findElement(CCSAgentLoginPageLocators.LOGIN_TYPE_SELECT)).getFirstSelectedOption().getText().trim();
    }

    // ==================== Select Campaign (ng-select) ====================

    /** Campaign names offered to the agent (group headers such as "click_to_call_campaign" are left out). */
    public List<String> getCampaignOptions() {
        openCampaignDropdown();
        List<String> campaigns = new ArrayList<>();
        for (WebElement option : driver.findElements(CCSAgentLoginPageLocators.CAMPAIGN_OPTIONS)) {
            String cls = option.getAttribute("class");
            if (!cls.contains("ng-optgroup") && !cls.contains("ng-option-disabled")) {
                campaigns.add(option.getText().trim());
            }
        }
        closeCampaignDropdown();
        return campaigns;
    }

    /** Selects the campaign (case-insensitive - lists show names in Title Case). */
    public void selectCampaign(String campaignName) {
        ExtentReportManager.logStep("Select Campaign: " + campaignName);
        openCampaignDropdown();
        WebElement option = driver.findElements(CCSAgentLoginPageLocators.CAMPAIGN_OPTIONS).stream()
                .filter(o -> o.getText().trim().equalsIgnoreCase(campaignName)).findFirst().orElse(null);
        if (option == null) {
            closeCampaignDropdown();
            throw new NoSuchElementException("Campaign not offered to the agent: " + campaignName);
        }
        option.click();
        wait.until(d -> getSelectedCampaign().equalsIgnoreCase(campaignName));
    }

    public String getSelectedCampaign() {
        List<WebElement> label = driver.findElements(CCSAgentLoginPageLocators.CAMPAIGN_SELECTED_LABEL);
        return label.isEmpty() ? "" : label.get(0).getText().trim();
    }

    // ng-select opens on a real mouse-down (a JavaScript click does not open it)
    private void openCampaignDropdown() {
        WebElement select = wait.until(ExpectedConditions.visibilityOfElementLocated(CCSAgentLoginPageLocators.CAMPAIGN_SELECT));
        new Actions(driver).moveToElement(select).click().perform();
        wait.until(d -> d.findElements(CCSAgentLoginPageLocators.CAMPAIGN_OPTIONS).stream().anyMatch(WebElement::isDisplayed));
    }

    private void closeCampaignDropdown() {
        driver.findElement(CCSAgentLoginPageLocators.CAMPAIGN_SELECT).findElement(By.xpath(".//input")).sendKeys(Keys.ESCAPE);
    }

    // ==================== Submit / Agent Live Dashboard ====================

    public void clickSubmit() {
        ExtentReportManager.logStep("Click Submit");
        ((JavascriptExecutor) driver).executeScript("arguments[0].click();",
                wait.until(ExpectedConditions.presenceOfElementLocated(CCSAgentLoginPageLocators.SUBMIT_BUTTON)));
    }

    /** Waits for the Agent Live Dashboard and its sections; returns false when it does not load. */
    public boolean waitForAgentDashboard() {
        try {
            wait.until(ExpectedConditions.urlContains(AGENT_DASHBOARD_PATH));
            wait.until(ExpectedConditions.visibilityOfElementLocated(CCSAgentLoginPageLocators.SWITCH_CAMPAIGN_BUTTON));
            System.out.println("[INFO] Agent Live Dashboard loaded: " + CCSLivePage.stripQuery(driver.getCurrentUrl()));
            return true;
        } catch (TimeoutException e) {
            System.out.println("[WARN] Agent Live Dashboard not loaded. URL: " + CCSLivePage.stripQuery(driver.getCurrentUrl()));
            return false;
        }
    }

    public List<String> getDashboardHeadings() {
        List<String> headings = new ArrayList<>();
        for (WebElement heading : driver.findElements(CCSAgentLoginPageLocators.DASHBOARD_HEADINGS)) {
            if (heading.isDisplayed() && !heading.getText().trim().isEmpty()) {
                headings.add(heading.getText().trim());
            }
        }
        return headings;
    }
}
