package utils;

import org.testng.IRetryAnalyzer;
import org.testng.ITestResult;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Re-runs a failed test so that only failures that repeat are reported as failures.
 *
 * Number of retries: retry.max.attempts (system property, env RETRY_MAX_ATTEMPTS or config.properties),
 * default 2. 0 turns retries off. Before each retry base.BaseTest puts the browser back on the page the
 * first attempt started from (see {@link #consumePendingRetry(ITestResult)}), so the retry is a fair re-check
 * and not a run from whatever page the failed attempt left behind.
 *
 * Only the final attempt is counted in the Extent report, the email and the Excel reports; a test that
 * passed on a retry is marked as flaky in the Extent report.
 */
public class RetryAnalyzer implements IRetryAnalyzer {

    private static final int DEFAULT_MAX_RETRY = 2;
    private static final int MAX_ALLOWED_RETRY = 5; // keeps a wrong setting from multiplying the run time

    /** Retries announced by retry() and not yet picked up by the next attempt's @BeforeMethod (key -> attempt no.). */
    private static final Map<String, Integer> PENDING_RETRIES = new ConcurrentHashMap<>();

    private int count = 0;

    @Override
    public boolean retry(ITestResult result) {
        if (!result.isSuccess() && count < maxRetries()) {
            count++;
            int nextAttempt = count + 1;
            PENDING_RETRIES.put(keyOf(result), nextAttempt);
            Throwable cause = result.getThrowable();
            System.out.println("Retrying test: " + result.getName() + " [Attempt " + count + "]"
                    + " (run " + nextAttempt + " of " + (maxRetries() + 1) + ")"
                    + (cause != null ? " - previous attempt failed: " + firstLine(cause) : ""));
            return true;
        }
        return false;
    }

    /**
     * Returns the attempt number (2, 3, ...) when this invocation is a retry, and forgets it; 1 otherwise.
     */
    public static int consumePendingRetry(ITestResult result) {
        Integer attempt = PENDING_RETRIES.remove(keyOf(result));
        return attempt != null ? attempt : 1;
    }

    /** Configured number of retries after the first failed attempt. */
    public static int maxRetries() {
        String value = ConfigReader.get("retry.max.attempts");
        if (value == null || value.isEmpty()) {
            return DEFAULT_MAX_RETRY;
        }
        try {
            return Math.max(0, Math.min(MAX_ALLOWED_RETRY, Integer.parseInt(value.trim())));
        } catch (NumberFormatException e) {
            System.err.println("[WARN] retry.max.attempts='" + value + "' is not a number. Using " + DEFAULT_MAX_RETRY);
            return DEFAULT_MAX_RETRY;
        }
    }

    /** Pause before a retry, in ms (retry.delay.ms, default 2000), so a slow page or backend can settle. */
    public static long retryDelayMs() {
        String value = ConfigReader.get("retry.delay.ms");
        try {
            return value == null || value.isEmpty() ? 2000L : Math.max(0L, Math.min(30000L, Long.parseLong(value.trim())));
        } catch (NumberFormatException e) {
            return 2000L;
        }
    }

    /** Same test method and same data-provider row, on the same test instance. */
    public static String keyOf(ITestResult result) {
        return result.getMethod().getQualifiedName()
                + Arrays.deepToString(result.getParameters())
                + "@" + System.identityHashCode(result.getInstance());
    }

    private static String firstLine(Throwable t) {
        String msg = t.getClass().getSimpleName() + (t.getMessage() != null ? ": " + t.getMessage() : "");
        int nl = msg.indexOf('\n');
        msg = nl >= 0 ? msg.substring(0, nl) : msg;
        return msg.length() > 200 ? msg.substring(0, 200) + "..." : msg;
    }
}
