package utils;

import com.aventstack.extentreports.ExtentReports;
import com.aventstack.extentreports.ExtentTest;
import com.aventstack.extentreports.Status;
import com.aventstack.extentreports.reporter.ExtentSparkReporter;
import com.aventstack.extentreports.reporter.configuration.Theme;
import com.aventstack.extentreports.reporter.configuration.ViewName;
import org.testng.ISuite;
import org.testng.ISuiteResult;
import org.testng.ITestContext;
import org.testng.ITestResult;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class ExtentReportManager {

    private static ExtentReports extent;
    private static ThreadLocal<ExtentTest> test = new ThreadLocal<>();
    private static final String REPORT_PATH = "test-output/ExtentReport.html";

    public synchronized static ExtentReports getExtentReports() {
        if (extent == null) {
            // Ensure report directory exists
            new File("test-output").mkdirs();

            // Create Spark Reporter (HTML file)
            ExtentSparkReporter sparkReporter = new ExtentSparkReporter(REPORT_PATH);

            // Configure theme and appearance for professional management-friendly reports
            sparkReporter.config().setDocumentTitle("RCS Automation Test Report");
            sparkReporter.config().setReportName("RCS Automation Execution Summary");
            sparkReporter.config().setTheme(Theme.DARK); // Dark theme for premium appearance
            sparkReporter.config().setTimeStampFormat("MMM dd, yyyy hh:mm:ss a");
            sparkReporter.config().setEncoding("UTF-8");

            // Online mode: styles/scripts load from a CDN, so the report is one self-contained HTML file
            // that can be emailed (Gmail blocks the .js files offline mode writes into test-output/spark)
            sparkReporter.config().setOfflineMode(false);

            // Configure view order for better management visibility
            // Dashboard first, then tests, then exceptions
            // Configure view order for better management visibility
            // Dashboard first, then tests, then exceptions
            sparkReporter.viewConfigurer()
                    .viewOrder()
                    .as(new ViewName[] {
                            ViewName.DASHBOARD,
                            ViewName.TEST,
                            ViewName.CATEGORY,
                            ViewName.EXCEPTION
                    })
                    .apply();

            // Custom CSS for enhanced dashboard charts and images
            String customCSS =
                    // Dashboard charts - make them larger and more visible
                    ".dashboard-view .card { min-height: 250px !important; margin-bottom: 20px; }" +
                            ".dashboard-view canvas { min-height: 220px !important; }" +
                            ".dashboard-view .card-header { font-size: 16px; font-weight: bold; }" +

                            // Test list items - better visibility and hover effects
                            ".test-list .test-item { padding: 12px !important; margin: 4px 0; border-radius: 6px; transition: all 0.2s; }"
                            +
                            ".test-list .test-item:hover { background: rgba(255,255,255,0.1) !important; transform: translateX(5px); }"
                            +

                            // Screenshots - visible and clickable
                            ".test-content img, .media img { max-width: 100%; height: auto; cursor: pointer; border: 2px solid #555; border-radius: 6px; margin: 10px 0; }"
                            +
                            ".test-content img:hover, .media img:hover { border-color: #00aaff; box-shadow: 0 0 15px rgba(0,170,255,0.6); }"
                            +

                            // Pass/Fail badges - more prominent
                            ".badge-success, .pass-bg { background-color: #28a745 !important; font-size: 13px !important; padding: 5px 10px !important; }"
                            +
                            ".badge-danger, .fail-bg { background-color: #dc3545 !important; font-size: 13px !important; padding: 5px 10px !important; }"
                            +
                            ".badge-warning, .skip-bg { background-color: #ffc107 !important; font-size: 13px !important; padding: 5px 10px !important; }"
                            +

                            // Step logs - better readability
                            ".test-steps .log { padding: 8px 15px !important; margin: 3px 0; border-radius: 4px; }" +

                            // Navigation - better visibility
                            ".side-nav .nav-link { padding: 12px 20px !important; font-size: 14px !important; }" +
                            ".side-nav .nav-link:hover { background: rgba(255,255,255,0.15) !important; }" +
                            ".side-nav .nav-link.active { background: #007bff !important; }" +

                            // Cards and containers
                            ".card { box-shadow: 0 4px 12px rgba(0,0,0,0.4) !important; border: none !important; }" +
                            ".card-body { padding: 20px !important; }" +

                            // System info table
                            ".sysenv-container .table td { font-size: 14px; padding: 10px !important; }" +
                            ".sysenv-container .table { margin-bottom: 0; }" +

                            // Report title - more prominent
                            ".report-name { font-size: 24px !important; font-weight: bold !important; }";

            sparkReporter.config().setCss(customCSS);

            // Custom JS for image lightbox and better interactivity
            String customJS = "document.addEventListener('click', function(e) {" +
                    "  if(e.target.tagName === 'IMG' && (e.target.closest('.test-content') || e.target.closest('.media'))) {"
                    +
                    "    window.open(e.target.src, '_blank');" +
                    "  }" +
                    "});" +
                    // Expand all test details by default for better visibility
                    "setTimeout(function() {" +
                    "  document.querySelectorAll('.test-item.has-log').forEach(function(el) {" +
                    "    el.classList.add('expanded');" +
                    "  });" +
                    "}, 500);";
            sparkReporter.config().setJs(customJS);

            // Attach reporter to ExtentReports instance
            extent = new ExtentReports();
            extent.attachReporter(sparkReporter);

            // System/environment info for management context
            extent.setSystemInfo("Project", "RCS Automation Framework");
            extent.setSystemInfo("Application", "RCS Platform");
            extent.setSystemInfo("Environment", getEnvironment());
            extent.setSystemInfo("Execution Date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
            extent.setSystemInfo("OS", System.getProperty("os.name") + " " + System.getProperty("os.version"));
            extent.setSystemInfo("Java Version", System.getProperty("java.version"));
            extent.setSystemInfo("Browser", getBrowserInfo());
            extent.setSystemInfo("Tester", System.getProperty("user.name"));
        }
        return extent;
    }

    public static ExtentTest createTest(String testName) {
        ExtentTest extentTest = getExtentReports().createTest(testName);
        test.set(extentTest);
        return extentTest;
    }

    public static ExtentTest createTest(String testName, String description) {
        ExtentTest extentTest = getExtentReports().createTest(testName, description);
        test.set(extentTest);
        return extentTest;
    }

    public static ExtentTest getTest() {
        return test.get();
    }

    public static void removeTest() {
        test.remove();
    }

    /** ITestResult attribute holding the ExtentTest created for that result in BaseTest. */
    public static final String RESULT_ATTRIBUTE = "extent.test";

    /**
     * User role a test class belongs to, derived from its folder (package) under tests/:
     * tests.enterprise -> "Enterprise", tests.reseller -> "Reseller",
     * tests.superadmin -> "Super Admin", tests.common -> "Common", tests.ccs -> "CCS", tests.rcs -> "RCS".
     */
    public static String roleOf(Class<?> testClass) {
        String pkg = testClass.getPackage() != null ? testClass.getPackage().getName() : "";
        String folder = pkg.substring(pkg.lastIndexOf('.') + 1);
        switch (folder) {
            case "enterprise": return "Enterprise";
            case "reseller": return "Reseller";
            case "superadmin": return "Super Admin";
            case "common": return "Common";
            case "ccs": return "CCS";
            case "rcs": return "RCS";
            default: return "Other";
        }
    }

    /** Report name used for a test, e.g. "LoginTest :: verifyValidLogin". */
    public static String displayName(ITestResult result) {
        return result.getTestClass().getRealClass().getSimpleName() + " :: " + result.getMethod().getMethodName();
    }

    /**
     * Makes the Extent report match TestNG's final results. Called once after all suites finish:
     * - removes entries for attempts that RetryAnalyzer re-ran (only the final attempt is kept)
     * - adds entries for tests that never reached @BeforeMethod/@AfterMethod (e.g. skipped
     *   because @BeforeClass failed), so the report shows every test with its reason
     * - adds an entry for each failed setup/teardown method
     */
    public static synchronized void reconcileWithTestNG(List<ISuite> suites) {
        ExtentReports reports = getExtentReports();
        for (ISuite suite : suites) {
            for (ISuiteResult suiteResult : suite.getResults().values()) {
                ITestContext ctx = suiteResult.getTestContext();
                List<ITestResult> results = new ArrayList<>();
                results.addAll(ctx.getPassedTests().getAllResults());
                results.addAll(ctx.getFailedTests().getAllResults());
                results.addAll(ctx.getFailedButWithinSuccessPercentageTests().getAllResults());
                results.addAll(ctx.getSkippedTests().getAllResults());

                for (ITestResult r : results) {
                    Object logged = r.getAttribute(RESULT_ATTRIBUTE);
                    if (r.wasRetried()) {
                        if (logged instanceof ExtentTest) {
                            reports.removeTest((ExtentTest) logged);
                        }
                        continue;
                    }
                    if (logged instanceof ExtentTest) {
                        // Final attempt logged by BaseTest: categorise it now (see BaseTest.beforeEachTest)
                        ((ExtentTest) logged).assignCategory(roleOf(r.getTestClass().getRealClass()),
                                r.getTestClass().getRealClass().getSimpleName());
                    } else if (logged == null) {
                        ExtentTest t = reports.createTest(displayName(r))
                                .assignCategory(roleOf(r.getTestClass().getRealClass()), r.getTestClass().getRealClass().getSimpleName());
                        Status status = r.getStatus() == ITestResult.SUCCESS ? Status.PASS
                                : r.getStatus() == ITestResult.SKIP ? Status.SKIP : Status.FAIL;
                        t.log(status, "Test " + status.toString().toLowerCase() + " (no test steps were executed)");
                        if (r.getThrowable() != null) {
                            t.log(status, r.getThrowable());
                        }
                    }
                }

                for (ITestResult r : ctx.getFailedConfigurations().getAllResults()) {
                    ExtentTest t = reports.createTest("[Setup/Teardown] " + displayName(r))
                            .assignCategory(roleOf(r.getTestClass().getRealClass()), r.getTestClass().getRealClass().getSimpleName());
                    t.fail("Configuration method failed; dependent tests were skipped.");
                    if (r.getThrowable() != null) {
                        t.fail(r.getThrowable());
                    }
                }
            }
        }
    }

    /**
     * Flushes the report - should be called at the end of test suite
     */
    public static void flushReports() {
        if (extent != null) {
            extent.flush();
        }
    }

    /**
     * Get environment from config or default to Staging
     */
    private static String getEnvironment() {
        try {
            return ConfigReader.get("environment") != null ? ConfigReader.get("environment") : "Staging";
        } catch (Exception e) {
            return "Staging";
        }
    }

    /**
     * Get browser info from config or default
     */
    private static String getBrowserInfo() {
        try {
            String browser = ConfigReader.get("browser");
            return browser != null ? browser : "Chrome (Default)";
        } catch (Exception e) {
            return "Chrome (Default)";
        }
    }

    // ==================== STEP LOGGING METHODS ====================
    // These methods can be called from page objects to log test steps
    // They do NOT require any changes to existing test cases

    private static ThreadLocal<Integer> stepCounter = ThreadLocal.withInitial(() -> 0);

    /**
     * Logs a test step with automatic numbering.
     * Call this from page object methods to track what actions are being performed.
     * 
     * @param stepDescription Description of the step being executed
     */
    public static void logStep(String stepDescription) {
        ExtentTest currentTest = getTest();
        if (currentTest != null) {
            int currentStep = stepCounter.get() + 1;
            stepCounter.set(currentStep);
            currentTest.info("<b>Step " + currentStep + ":</b> " + stepDescription);
        }
    }

    /**
     * Logs an informational message in the report.
     * 
     * @param message The message to log
     */
    public static void logInfo(String message) {
        ExtentTest currentTest = getTest();
        if (currentTest != null) {
            currentTest.info(message);
        }
    }

    /**
     * Logs a warning message in the report.
     * 
     * @param message The warning message
     */
    public static void logWarning(String message) {
        ExtentTest currentTest = getTest();
        if (currentTest != null) {
            currentTest.warning("<font color='orange'>" + message + "</font>");
        }
    }

    /**
     * Logs a successful action/verification in the report.
     * 
     * @param message The success message
     */
    public static void logPass(String message) {
        ExtentTest currentTest = getTest();
        if (currentTest != null) {
            currentTest.pass("<font color='green'>✓ " + message + "</font>");
        }
    }

    /**
     * Resets the step counter. Called automatically at the start of each test.
     */
    public static void resetStepCounter() {
        stepCounter.set(0);
    }
}
