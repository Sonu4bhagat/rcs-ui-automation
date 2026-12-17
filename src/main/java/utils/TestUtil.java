package utils;

import java.util.Random;

public class TestUtil {

    public static String getRandomName(int length) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        StringBuilder sb = new StringBuilder();
        Random random = new Random();
        for (int i = 0; i < length; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /**
     * Random lowercase alphanumeric text of the given length that starts with a letter (e.g. "k3x9qa").
     * Suits fields that accept only lowercase letters, numbers and underscores, such as RCS template names.
     */
    public static String getRandomLowercaseAlphanumeric(int length) {
        String letters = "abcdefghijklmnopqrstuvwxyz";
        String chars = letters + "0123456789";
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        StringBuilder sb = new StringBuilder(length);
        sb.append(letters.charAt(random.nextInt(letters.length())));
        for (int i = 1; i < length; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /**
     * Random number of exactly {@code length} digits, without a leading zero (e.g. 5 -> "58204").
     */
    public static String getRandomDigits(int length) {
        if (length < 1 || length > 18) {
            throw new IllegalArgumentException("length must be 1-18: " + length);
        }
        long min = (long) Math.pow(10, length - 1);
        long max = (long) Math.pow(10, length);
        return String.valueOf(java.util.concurrent.ThreadLocalRandom.current().nextLong(min, max));
    }

    /** Random five-digit number (10000-99999), e.g. for RCS campaign names. */
    public static String getRandomFiveDigitNumber() {
        return getRandomDigits(5);
    }

    public static String getRandomPhoneNumber() {
        Random random = new Random();
        long number = 1000000000L + (long)(random.nextDouble() * 8999999999L);
        return "9" + String.valueOf(number).substring(1);  // Ensure 12-digit
    }

    public static String getRandomEmail() {
        return getRandomName(5) + "@example.com";
    }

    /**
     * Builds a plus-alias of {@code email} with a 6-digit random tag, e.g.
     * qa.user@example.com -> qa.user+123456@example.com (any existing +tag is replaced).
     */
    public static String getUniqueAliasEmail(String email) {
        String[] parts = email.split("@", 2);
        String localPart = parts[0].split("\\+", 2)[0];
        String tag = String.format("%06d", java.util.concurrent.ThreadLocalRandom.current().nextInt(1_000_000));
        return localPart + "+" + tag + "@" + parts[1];
    }

    public static String getRandomUrl() {
        return "https://" + getRandomName(5).toLowerCase() + ".com";
    }

    /** Index of the first entry equal to {@code value} ignoring case, or -1 when there is none. */
    public static int indexOfIgnoreCase(java.util.List<String> list, String value) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).equalsIgnoreCase(value)) {
                return i;
            }
        }
        return -1;
    }
}
