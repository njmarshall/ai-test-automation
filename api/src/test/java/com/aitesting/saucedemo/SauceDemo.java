package com.aitesting.saucedemo;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SauceDemo: site constants and parsing shared by the Selenium and Playwright
 * SauceDemo suites, so both tools drive the same users and URLs.
 *
 * https://www.saucedemo.com is a public demo shop built for test automation
 * practice. Its users all share the password "secret_sauce".
 */
public final class SauceDemo {

    public static final String BASE_URL =
        System.getenv().getOrDefault("SAUCEDEMO_URL", "https://www.saucedemo.com");

    public static final String STANDARD_USER  = "standard_user";
    public static final String LOCKED_OUT_USER = "locked_out_user";
    public static final String PASSWORD       = "secret_sauce";

    /** TestNG group for suites that hit a third-party live site. */
    public static final String GROUP = "ui-live";

    private static final Pattern DOLLARS = Pattern.compile("\\$(\\d+\\.\\d{2})");

    /**
     * Parses the first "$12.34" amount in text, for example "Tax: $2.40" or "$29.99".
     *
     * @throws IllegalArgumentException if text has no dollar amount
     */
    public static BigDecimal dollars(String text) {
        Matcher m = DOLLARS.matcher(text);
        if (!m.find()) {
            throw new IllegalArgumentException("No $ amount in: '" + text + "'");
        }
        return new BigDecimal(m.group(1));
    }

    private SauceDemo() {}
}
