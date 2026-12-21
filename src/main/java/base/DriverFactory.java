package base;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import io.github.bonigarcia.wdm.WebDriverManager;
import utils.ConfigReader;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public class DriverFactory {

    private static final ThreadLocal<WebDriver> driver = new ThreadLocal<>();

    // chromedriver only needs resolving once per run, not for every test class
    private static volatile boolean driverBinaryResolved = false;

    // java.util.logging keeps loggers only weakly: without these references the levels set in initializeDriver()
    // can be garbage-collected, and Selenium then prints "Unable to find CDP implementation matching ..." for
    // browsers newer than its CDP bindings (harmless: the raw CDP commands the tests use still work)
    private static final Logger[] QUIET_LOGGERS = {
            Logger.getLogger("org.openqa.selenium"),
            Logger.getLogger("org.openqa.selenium.devtools"),
            Logger.getLogger("org.openqa.selenium.devtools.CdpVersionFinder"),
            Logger.getLogger("org.openqa.selenium.chromium.ChromiumDriver") };

    // Selenium's default page load timeout is 300s. A tab that never finishes loading (e.g. Swagger UI or an
    // external SSO site) then blocks every command for minutes and has stalled single tests for hours in CI.
    private static final int PAGE_LOAD_TIMEOUT_SECONDS = 60;
    private static final int SCRIPT_TIMEOUT_SECONDS = 30;

    /**
     * Initializes the WebDriver with configurable headless mode.
     * 
     * Headless mode priority:
     * 1. System property: -Dbrowser.headless=true (for CI/CD override)
     * 2. Config file: browser.headless property
     * 3. Default: false (GUI mode for manual testing)
     */
    public static void initializeDriver() {
        // Suppress Selenium CDP Warnings
        for (Logger logger : QUIET_LOGGERS) {
            logger.setLevel(Level.SEVERE);
        }

        if (!driverBinaryResolved) {
            // Role suites start their browsers at the same time - resolve (and download) chromedriver only once
            synchronized (DriverFactory.class) {
                if (!driverBinaryResolved) {
                    WebDriverManager.chromedriver().setup();
                    driverBinaryResolved = true;
                }
            }
        }

        ChromeOptions options = new ChromeOptions();

        // Common options for both modes
        options.addArguments("--disable-blink-features=AutomationControlled");
        options.setExperimentalOption("excludeSwitches", new String[] { "enable-automation" });

        // Global: suppress Chrome's native "Save password?" bubble after every
        // login. This is a browser-chrome-level UI element, not part of the page
        // DOM, so it can't be located/closed via Selenium locators after the
        // fact - disabling the password manager here is the only reliable way
        // to prevent it from ever appearing, for every test in the suite.
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("credentials_enable_service", false);
        prefs.put("profile.password_manager_enabled", false);
        prefs.put("profile.password_manager_leak_detection", false);
        options.setExperimentalOption("prefs", prefs);

        // Check if headless mode is enabled
        if (isHeadlessMode()) {
            options.addArguments("--headless=new");
            options.addArguments("--disable-gpu");
            options.addArguments("--window-size=1920,1080");
            options.addArguments("--no-sandbox");
            options.addArguments("--disable-notifications");
            options.addArguments("--ignore-certificate-errors");
            options.addArguments("--remote-allow-origins=*");

            // Stability & Performance options for CI/CD
            options.addArguments("--disable-dev-shm-usage");
            options.addArguments("--disable-features=VizDisplayCompositor");
            options.addArguments("--dns-prefetch-disable");
            options.addArguments("--silent");
            options.addArguments("--log-level=3");
            options.addArguments(
                    "--user-agent=Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36");
            System.out.println("[DriverFactory] INITIALIZING IN HEADLESS MODE");
        } else {
            System.out.println("[DriverFactory] INITIALIZING IN GUI MODE");
        }

        driver.set(new ChromeDriver(options));
        System.out.println("[DriverFactory] Browser: Chrome "
                + ((ChromeDriver) driver.get()).getCapabilities().getBrowserVersion());
        if (isHeadlessMode()) {
            // maximize() in headless Chrome shrinks the window to the 800x600 virtual screen,
            // which hides overflowing tabs/elements (e.g. the RCS service tab on Analytics)
            driver.get().manage().window().setSize(new org.openqa.selenium.Dimension(1920, 1080));
        } else {
            driver.get().manage().window().maximize();
        }

        // Reduce implicit wait to avoid conflicts with explicit waits and speed up
        // execution
        int implicitWait = 2;
        driver.get().manage().timeouts().implicitlyWait(java.time.Duration.ofSeconds(implicitWait));
        driver.get().manage().timeouts().pageLoadTimeout(java.time.Duration.ofSeconds(PAGE_LOAD_TIMEOUT_SECONDS));
        driver.get().manage().timeouts().scriptTimeout(java.time.Duration.ofSeconds(SCRIPT_TIMEOUT_SECONDS));
        System.out.println("[DriverFactory] Driver initialized with " + implicitWait + "s implicit wait, "
                + PAGE_LOAD_TIMEOUT_SECONDS + "s page load timeout.");
    }

    // Store headless mode state for access by other classes
    private static volatile boolean headlessModeEnabled = false;

    /**
     * Determines if headless mode should be enabled.
     * System property takes precedence over config file.
     */
    private static boolean isHeadlessMode() {
        // Priority 1: System property (for CI/CD override via -Dbrowser.headless=true)
        String systemProp = System.getProperty("browser.headless");
        if (systemProp != null) {
            headlessModeEnabled = Boolean.parseBoolean(systemProp);
            return headlessModeEnabled;
        }

        // Priority 2: Config file property
        try {
            String configProp = ConfigReader.get("browser.headless");
            if (configProp != null) {
                headlessModeEnabled = Boolean.parseBoolean(configProp);
                return headlessModeEnabled;
            }
        } catch (Exception e) {
            // Config not available, use default
        }

        // Default: GUI mode (false)
        headlessModeEnabled = false;
        return false;
    }

    /**
     * Public method to check if running in headless mode.
     * Useful for tests that need to adjust wait times for CI/CD.
     */
    public static boolean isHeadlessModeEnabled() {
        return headlessModeEnabled;
    }

    public static WebDriver getDriver() {
        return driver.get();
    }

    public static void quitDriver() {
        if (driver.get() != null) {
            driver.get().quit();
            driver.remove();
        }
    }
}
