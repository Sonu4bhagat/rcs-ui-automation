package utils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

public class ConfigReader {
    /** Committed, non-secret settings. Credential keys are left empty in this file. */
    private static final String SHARED_CONFIG = "src/test/resources/config.properties";
    /** Git-ignored, per-machine file holding real credentials for local runs. Never committed. */
    private static final String LOCAL_CONFIG = "config.local.properties";

    private static final Properties properties = new Properties();
    private static final Properties localProperties = new Properties();

    static {
        load(SHARED_CONFIG, properties, true);
        load(LOCAL_CONFIG, localProperties, false);
    }

    private static void load(String path, Properties target, boolean required) {
        File file = new File(path);
        if (!file.exists()) {
            if (required) {
                throw new RuntimeException("Failed to load " + path);
            }
            return;
        }
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            target.load(reader);
        } catch (IOException e) {
            throw new RuntimeException("Failed to load " + path, e);
        }
    }

    /**
     * Resolution order:
     * 1. JVM system property (e.g. -Demail.recipients=... passed from Jenkins)
     * 2. Environment variable, key upper-cased with dots as underscores
     *    (e.g. EMAIL_PASSWORD injected by Jenkins withCredentials)
     * 3. config.local.properties in the project root (git-ignored, local runs only)
     * 4. src/test/resources/config.properties (committed, no secrets)
     */
    public static String get(String key) {
        String value = System.getProperty(key);
        if (isSet(value)) {
            return value.trim();
        }
        value = System.getenv(key.toUpperCase().replace('.', '_'));
        if (isSet(value)) {
            return value.trim();
        }
        value = localProperties.getProperty(key);
        if (isSet(value)) {
            return value.trim();
        }
        value = properties.getProperty(key);
        return value != null ? value.trim() : null;
    }

    /**
     * Like {@link #get(String)} but fails fast with a clear message when the value is missing,
     * instead of letting a test run with an empty credential. The message names the key only,
     * never a value.
     */
    public static String getRequired(String key) {
        String value = get(key);
        if (!isSet(value)) {
            throw new IllegalStateException("Missing required setting '" + key + "'. Set environment variable "
                    + key.toUpperCase().replace('.', '_') + " (Jenkins credentials) or add it to "
                    + LOCAL_CONFIG + " for local runs.");
        }
        return value;
    }

    private static boolean isSet(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
