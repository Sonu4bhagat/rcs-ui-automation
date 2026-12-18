package base;

import utils.ConfigReader;
import base.DriverFactory;
import enums.UserRole;
import pages.common.LoginPage;
import org.openqa.selenium.WebDriver;
import org.testng.ITestResult;
import org.testng.annotations.*;
import utils.ExtentReportManager;
import com.aventstack.extentreports.ExtentReports;
import com.aventstack.extentreports.ExtentTest;
import utils.RetryAnalyzer;
import utils.ScreenshotUtil;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class BaseTest {

    protected WebDriver driver;
    protected ExtentReports extent;
    protected ExtentTest test;
    protected boolean retainSession = false; // Flag to skip auto-navigation to login
    // Optional (use with retainSession): role this class logs in as. When set, a test that unexpectedly
    // lands on the login page (browser crash, session ended elsewhere) logs in again as this role and
    // returns to the last page, instead of every remaining test in the class failing.
    protected UserRole sessionRole = null;
    private String lastAppUrl; // last non-login page seen after a test, used for session recovery
    /** ITestResult attribute: attempt number of this run of the test (1 = first run, 2+ = retry). */
    public static final String ATTEMPT_ATTRIBUTE = "retry.attempt";
    // Where each test's first attempt started (key: RetryAnalyzer.keyOf), used to start a retry from the same place
    private final Map<String, AttemptStart> attemptStarts = new ConcurrentHashMap<>();

    @BeforeSuite
    public void setupReport() {
        extent = ExtentReportManager.getExtentReports();
    }

    @BeforeClass
    public void setUpDriverOnce() {
        DriverFactory.initializeDriver();
        driver = DriverFactory.getDriver();
        // Initial navigation
        try {
            driver.get(ConfigReader.get("url"));
        } catch (RuntimeException e) {
            // TestNG skips @AfterClass when @BeforeClass fails, so close the browser here - otherwise every
            // failed start (e.g. network down) leaves a Chrome and chromedriver running for good
            DriverFactory.quitDriver();
            throw e;
        }
    }

    @BeforeMethod
    public void beforeEachTest(Method method, ITestResult result) {
        String description = result.getMethod().getDescription();
        test = (description == null || description.isEmpty())
                ? ExtentReportManager.createTest(ExtentReportManager.displayName(result))
                : ExtentReportManager.createTest(ExtentReportManager.displayName(result), description);
        // Role/class categories are assigned in ExtentReportManager.reconcileWithTestNG, only to final
        // results - Extent keeps a removed (retried) test in its category views if it was categorised.
        // Lets ExtentReportManager.reconcileWithTestNG drop this entry if the attempt is later retried
        result.setAttribute(ExtentReportManager.RESULT_ATTRIBUTE, test);
        ExtentReportManager.resetStepCounter(); // Reset step counter for each new test

        // Robust Session Check & Self-Healing
        try {
            if (driver == null) {
                System.out.println("[WARN] Driver is null. Re-initializing for test: " + method.getName());
                DriverFactory.initializeDriver();
                driver = DriverFactory.getDriver();
                driver.get(ConfigReader.get("url"));
            } else {
                // Check if session is alive (triggers exception if session is lost)
                driver.getCurrentUrl();
            }
        } catch (Exception e) {
            System.err.println(
                    "[CRITICAL] Driver session lost/crashed for test " + method.getName() + ". Restarting driver...");
            try {
                DriverFactory.quitDriver();
            } catch (Exception ex) {
                /* Ignore cleanup errors */ }
            DriverFactory.initializeDriver();
            driver = DriverFactory.getDriver();
            driver.get(ConfigReader.get("url"));
        }

        if (driver != null) {
            String currentUrl = driver.getCurrentUrl();
            String targetUrl = ConfigReader.get("url"); // Login URL

            // Extract hosts to ensure we only redirect if we are on the WRONG page of the
            // SAME system
            String currentHost = "";
            String targetHost = "";
            try {
                currentHost = new java.net.URL(currentUrl).getHost();
                targetHost = new java.net.URL(targetUrl).getHost();
            } catch (Exception e) {
                // Ignore parsing errors
            }

            boolean isSameHost = currentHost.equals(targetHost);
            boolean isOnLoginPage = (currentUrl.contains("login") || currentUrl.equals(targetUrl)) && isSameHost;

            System.out.println(
                    "[DEBUG] Test=" + method.getName() + " URL=" + currentUrl + " HostMatch=" + isSameHost
                            + " RetainSession=" + retainSession);

            if (retainSession) {
                // If we want to retain session, but we are back on login page of the SAME host
                if (isOnLoginPage && sessionRole != null && lastAppUrl != null && !LoginPage.wasLoggedOutByTest()) {
                    restoreSession(method.getName(), currentUrl, targetUrl);
                } else if (isOnLoginPage) {
                    System.out.println(
                            "[WARN] retainSession=true but on Login page of " + targetHost
                                    + ". Forcing navigation to Login to allow re-login.");

                    if (!currentUrl.equals(targetUrl)) {
                        driver.get(targetUrl);
                    }
                }
            } else {
                // !retainSession => Ensure we are at Login Page of the target host
                if (!isOnLoginPage) {
                    System.out.println("[INFO] Navigating to login page for test: " + method.getName());
                    driver.get(targetUrl);
                }
            }
        }

        // Retry handling: the first attempt records where it started; a retry starts from the same place
        int attempt = RetryAnalyzer.consumePendingRetry(result);
        result.setAttribute(ATTEMPT_ATTRIBUTE, attempt);
        if (attempt == 1) {
            rememberAttemptStart(result);
        } else {
            prepareRetry(method.getName(), attempt, result);
        }
    }

    /** Remembers the page and browser windows the first attempt of a test started with. */
    private void rememberAttemptStart(ITestResult result) {
        try {
            attemptStarts.put(RetryAnalyzer.keyOf(result),
                    new AttemptStart(driver.getCurrentUrl(), driver.getWindowHandle(), driver.getWindowHandles()));
        } catch (Exception e) {
            attemptStarts.remove(RetryAnalyzer.keyOf(result)); // no usable browser state; retry runs as is
        }
    }

    /**
     * Puts the browser back in the state the first attempt started from, so a retry is a fair re-check:
     * short pause, closes windows/tabs the failed attempt opened, dismisses a leftover alert and opens the
     * start page again. Never throws - if the state cannot be restored the retry runs from where it is.
     */
    private void prepareRetry(String testName, int attempt, ITestResult result) {
        AttemptStart start = attemptStarts.get(RetryAnalyzer.keyOf(result));
        System.out.println("[RETRY] " + testName + " attempt " + attempt + ": restoring start page "
                + (start != null ? start.url : "(unknown)"));
        test.info("<b>Retry attempt " + attempt + "</b> - the previous attempt failed; the test is run again "
                + "from the page it started on to confirm the failure.");
        try {
            long delay = RetryAnalyzer.retryDelayMs();
            if (delay > 0) {
                Thread.sleep(delay); // one configurable pause before a retry, lets a slow page/backend settle
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (start == null || driver == null) {
            return;
        }
        try {
            try {
                driver.switchTo().alert().dismiss();
            } catch (Exception ignored) {
                // no alert open
            }
            if (driver.getWindowHandles().contains(start.windowHandle)) {
                for (String handle : driver.getWindowHandles()) {
                    if (!start.windowHandles.contains(handle)) {
                        driver.switchTo().window(handle);
                        driver.close(); // window/tab opened by the failed attempt
                    }
                }
                driver.switchTo().window(start.windowHandle);
            }
            if (start.url.equals(driver.getCurrentUrl())) {
                return; // already on the start page - no refresh
            }
            if (start.url.toLowerCase().contains("token")) {
                // one-time SSO/login link: opening it again could end the session instead of restoring it
                System.out.println("[RETRY] Start page is a one-time link; " + testName + " retries from the current page");
                return;
            }
            driver.navigate().to(start.url);
            new WebDriverWait(driver, Duration.ofSeconds(30)).until(d -> "complete".equals(
                    String.valueOf(((JavascriptExecutor) d).executeScript("return document.readyState"))));
        } catch (Exception e) {
            System.err.println("[RETRY] Could not restore the start page for " + testName + ": " + e.getMessage());
        }
    }

    /** Page and windows a test's first attempt started with. */
    private static final class AttemptStart {
        final String url;
        final String windowHandle;
        final Set<String> windowHandles;

        AttemptStart(String url, String windowHandle, Set<String> windowHandles) {
            this.url = url;
            this.windowHandle = windowHandle;
            this.windowHandles = new HashSet<>(windowHandles);
        }
    }

    /**
     * Logs in again as {@link #sessionRole} and returns to the last page the class was on.
     * Only used when the session was lost unexpectedly (not after a test's own logout).
     */
    private void restoreSession(String testName, String currentUrl, String loginUrl) {
        System.out.println("[RECOVERY] Session lost before " + testName + ". Logging in again as " + sessionRole
                + " and returning to " + lastAppUrl);
        test.warning("Session was lost (browser crash or session ended). Logged in again as " + sessionRole
                + " and returned to the previous page.");
        try {
            if (!currentUrl.equals(loginUrl)) {
                driver.get(loginUrl);
            }
            loginAgain(new LoginPage(driver));
            driver.get(lastAppUrl);
        } catch (Exception e) {
            System.err.println("[RECOVERY] Re-login failed: " + e.getMessage());
        }
    }

    /**
     * Logs in as {@link #sessionRole} during session recovery. Override when the class logs in
     * differently (e.g. a specific wallet) or keeps page objects that must use the current driver.
     */
    protected void loginAgain(LoginPage loginPage) {
        switch (sessionRole) {
            case SUPERADMIN:
                loginPage.loginWithSuperAdminCredentials();
                break;
            case ENTERPRISE:
                loginPage.loginWithEnterpriseCredentials();
                break;
            case RESELLER:
                loginPage.loginWithResellerCredentials();
                break;
        }
    }

    /** Remembers the current page if it is inside the app (not the login page). */
    private void rememberLastAppUrl() {
        try {
            String url = driver.getCurrentUrl();
            String appHost = new java.net.URL(ConfigReader.get("url")).getHost();
            // Only pages of the app itself (not external SSO/service-node sites opened from it)
            if (new java.net.URL(url).getHost().equals(appHost)
                    && !url.contains("login") && !url.equals(ConfigReader.get("url"))) {
                lastAppUrl = url;
                LoginPage.clearLoggedOutByTest(); // logged in again since any earlier deliberate logout
            }
        } catch (Exception e) {
            // Browser crashed during the test - keep the previous page for recovery
        }
    }

    @AfterMethod
    public void afterEachTest(ITestResult result) {
        rememberLastAppUrl();
        if (result.getStatus() == ITestResult.FAILURE) {
            // Log the failure with exception details
            test.fail("<b><font color='red'>Test Failed:</font></b> " + result.getName());
            test.fail(result.getThrowable());

            // Capture and embed screenshot as Base64
            String base64Screenshot = ScreenshotUtil.captureScreenshotAsBase64(driver);
            if (base64Screenshot != null) {
                test.addScreenCaptureFromBase64String(base64Screenshot, "Failure Screenshot");
                System.out.println("[INFO] Screenshot captured for failed test: " + result.getName());
            } else {
                test.info("Could not capture screenshot for this failure");
            }
        } else if (result.getStatus() == ITestResult.SUCCESS) {
            Object attempt = result.getAttribute(ATTEMPT_ATTRIBUTE);
            if (attempt instanceof Integer && (Integer) attempt > 1) {
                // Logged as info so the test still counts as passed; the earlier failed attempts are kept in the console log
                test.info("<b><font color='orange'>Flaky:</font></b> passed on attempt " + attempt
                        + " after " + ((Integer) attempt - 1) + " failed attempt(s).");
                System.out.println("[RETRY] " + result.getName() + " passed on attempt " + attempt + " (flaky)");
            }
            test.pass("<b><font color='green'>Test Passed:</font></b> " + result.getName());
        } else if (result.getStatus() == ITestResult.SKIP) {
            test.skip("<b><font color='orange'>Test Skipped:</font></b> " + result.getName());
            if (result.getThrowable() != null) {
                test.skip(result.getThrowable());
            }
        }

        ExtentReportManager.removeTest();
    }

    @AfterClass
    public void tearDownDriverOnce() {
        DriverFactory.quitDriver();
    }

    @AfterSuite
    public void tearDownReport() {
        // Email summary is sent by utils.EmailReportSender (TestNG reporter) after the suite completes
        ExtentReportManager.getExtentReports().flush();
    }
}
