package com.aitesting.ui.selenium;

import com.aitesting.ui.UIConfig;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.firefox.FirefoxDriver;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Map;

/**
 * DriverFactory: manages the Selenium WebDriver lifecycle.
 *
 * Browser: -Dbrowser=chrome|firefox (system property, default chrome).
 * Surefire passes -D properties from the mvn command line to the test JVM.
 *
 * Selenium counterpart of PlaywrightFactory. Differences worth knowing:
 *   - Selenium has no Browser/Context split, so each test gets a whole new
 *     WebDriver (a fresh browser process) instead of a fresh context.
 *   - The driver is held in a ThreadLocal so TestNG parallel runs never
 *     share a browser between threads.
 *   - Driver binaries are resolved by Selenium Manager (built into 4.6+),
 *     so no WebDriverManager dependency is needed.
 *
 * Headless when CI=true or HEADLESS=true. Timeouts and viewport come from
 * UIConfig so both frameworks run with the same settings.
 *
 * Usage:
 *   @BeforeMethod  WebDriver driver = DriverFactory.create();
 *   @AfterMethod   DriverFactory.quit();
 */
public final class DriverFactory {

    private static final Logger log =
        LoggerFactory.getLogger(DriverFactory.class);

    private static final ThreadLocal<WebDriver> DRIVER = new ThreadLocal<>();

    /**
     * Creates a driver for the browser named by -Dbrowser (default chrome)
     * for the current thread and returns it.
     * Quits any driver this thread already holds first.
     *
     * @throws IllegalArgumentException for a browser other than chrome or firefox
     */
    public static WebDriver create() {
        quit();

        String browser = browserName();
        WebDriver driver = switch (browser) {
            case "chrome"  -> newChrome();
            case "firefox" -> newFirefox();
            default -> throw new IllegalArgumentException(
                "Unsupported -Dbrowser=" + browser + " (use chrome or firefox)");
        };
        // Explicit waits only: implicit wait stays at its default of 0.
        driver.manage().timeouts().pageLoadTimeout(
            Duration.ofMillis((long) UIConfig.getPageLoadTimeoutMs()));

        DRIVER.set(driver);
        log.info("{} driver started, headless: {}", browser, isHeadless());
        return driver;
    }

    /**
     * Browser from the "browser" system property, lower-cased; chrome when unset or blank.
     */
    public static String browserName() {
        String value = System.getProperty("browser", "").trim().toLowerCase();
        return value.isEmpty() ? "chrome" : value;
    }

    private static WebDriver newChrome() {
        ChromeOptions options = new ChromeOptions();
        if (isHeadless()) {
            options.addArguments("--headless=new");
        }
        options.addArguments(
            "--window-size=" + UIConfig.getViewportWidth()
                + "," + UIConfig.getViewportHeight(),
            "--no-sandbox",
            "--disable-dev-shm-usage"
        );
        // Turn off Chrome's password manager and leak check. A login with a
        // well-known password (SauceDemo's "secret_sauce") otherwise opens a
        // "Change your password" bubble at a random moment; it takes keyboard
        // focus, so later sendKeys and clicks silently go nowhere. Playwright's
        // Chromium starts with these features off already.
        options.setExperimentalOption("prefs", Map.of(
            "credentials_enable_service", false,
            "profile.password_manager_enabled", false,
            "profile.password_manager_leak_detection", false
        ));
        options.addArguments("--disable-features=PasswordLeakDetection");
        return new ChromeDriver(options);
    }

    private static WebDriver newFirefox() {
        FirefoxOptions options = new FirefoxOptions();
        if (isHeadless()) {
            options.addArguments("-headless");
        }
        options.addArguments(
            "--width=" + UIConfig.getViewportWidth(),
            "--height=" + UIConfig.getViewportHeight()
        );
        return new FirefoxDriver(options);
    }

    /**
     * Returns the current thread's driver.
     *
     * @throws IllegalStateException if create() was not called on this thread
     */
    public static WebDriver get() {
        WebDriver driver = DRIVER.get();
        if (driver == null) {
            throw new IllegalStateException(
                "No WebDriver for this thread. Call DriverFactory.create() first.");
        }
        return driver;
    }

    /**
     * Quits the current thread's driver, if any, and clears the ThreadLocal.
     */
    public static void quit() {
        WebDriver driver = DRIVER.get();
        if (driver != null) {
            try {
                driver.quit();
                log.debug("WebDriver quit");
            } finally {
                DRIVER.remove();
            }
        }
    }

    /**
     * Headless when CI=true or HEADLESS=true.
     */
    public static boolean isHeadless() {
        return Boolean.parseBoolean(System.getenv("CI"))
            || Boolean.parseBoolean(System.getenv("HEADLESS"));
    }

    private DriverFactory() {}
}
