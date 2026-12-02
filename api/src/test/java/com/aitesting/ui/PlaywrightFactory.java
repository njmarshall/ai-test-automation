package com.aitesting.ui;

import com.microsoft.playwright.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * PlaywrightFactory — manages Playwright browser lifecycle.
 *
 * ═══════════════════════════════════════════════════════════════════════
 * DESIGN
 * ═══════════════════════════════════════════════════════════════════════
 *
 * Centralizes browser creation and teardown.
 * Each test class gets ONE browser instance shared across its tests.
 * Each test gets its own BrowserContext (isolated session).
 * Each test gets its own Page (isolated tab).
 *
 * This mirrors real-world browser test architecture:
 *   Playwright  → process (created once per class, per thread)
 *   Browser     → browser instance (created once per class, per thread)
 *   Context     → isolated session (created per test)
 *   Page        → tab (created per test)
 *
 * THREADING: Playwright objects are not thread-safe, so all four are held
 * in ThreadLocals, like DriverFactory. Surefire runs parallel=classes, and
 * TestNG runs a class's @BeforeClass, tests and @AfterClass on one thread,
 * so each concurrently running class gets its own Playwright and browser.
 * Every method acts only on the calling thread's objects.
 *
 * ═══════════════════════════════════════════════════════════════════════
 * USAGE
 * ═══════════════════════════════════════════════════════════════════════
 *
 *   // In @BeforeClass:
 *   PlaywrightFactory.start();
 *
 *   // In @BeforeMethod:
 *   Page page = PlaywrightFactory.newPage();
 *
 *   // In @AfterMethod:
 *   PlaywrightFactory.closePage();
 *
 *   // In @AfterClass:
 *   PlaywrightFactory.stop();
 */
public final class PlaywrightFactory {

    private static final Logger log =
        LoggerFactory.getLogger(PlaywrightFactory.class);

    private static final ThreadLocal<Playwright>     PLAYWRIGHT = new ThreadLocal<>();
    private static final ThreadLocal<Browser>        BROWSER    = new ThreadLocal<>();
    private static final ThreadLocal<BrowserContext> CONTEXT    = new ThreadLocal<>();
    private static final ThreadLocal<Page>           PAGE       = new ThreadLocal<>();

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    /**
     * Starts Playwright and launches the browser for the current thread.
     * Stops any Playwright this thread already holds first.
     * Call from @BeforeClass.
     */
    public static void start() {
        stop();

        Playwright playwright = Playwright.create();
        PLAYWRIGHT.set(playwright);

        BrowserType.LaunchOptions options =
            new BrowserType.LaunchOptions()
                .setHeadless(UIConfig.isHeadless())
                .setSlowMo(UIConfig.getSlowMoMs());

        Browser browser = switch (UIConfig.getBrowserType()) {
            case "firefox" -> playwright.firefox().launch(options);
            case "webkit"  -> playwright.webkit().launch(options);
            default        -> playwright.chromium().launch(options);
        };
        BROWSER.set(browser);

        log.info("Playwright started on thread {} — browser: {} headless: {}",
            Thread.currentThread().getName(),
            UIConfig.getBrowserType(), UIConfig.isHeadless());
    }

    /**
     * Creates a new isolated BrowserContext and Page on the current thread's browser.
     * Closes any page and context this thread already holds first.
     * Call from @BeforeMethod — gives each test a clean session.
     *
     * @return fresh Page ready for navigation
     * @throws IllegalStateException if start() was not called on this thread
     */
    public static Page newPage() {
        Browser browser = BROWSER.get();
        if (browser == null) {
            throw new IllegalStateException(
                "No Playwright browser for this thread. Call PlaywrightFactory.start() first.");
        }
        closePage();

        BrowserContext context = browser.newContext(
            new Browser.NewContextOptions()
                .setViewportSize(
                    UIConfig.getViewportWidth(),
                    UIConfig.getViewportHeight()
                )
        );

        context.setDefaultTimeout(UIConfig.getActionTimeoutMs());
        context.setDefaultNavigationTimeout(UIConfig.getPageLoadTimeoutMs());
        CONTEXT.set(context);

        Page page = context.newPage();
        PAGE.set(page);
        log.debug("New page created");
        return page;
    }

    /**
     * Closes the current thread's page and context, if any.
     * Call from @AfterMethod.
     */
    public static void closePage() {
        Page page = PAGE.get();
        BrowserContext context = CONTEXT.get();
        try {
            if (page != null && !page.isClosed()) {
                page.close();
            }
            if (context != null) {
                context.close();
            }
        } finally {
            PAGE.remove();
            CONTEXT.remove();
        }
        log.debug("Page and context closed");
    }

    /**
     * Stops the current thread's browser and Playwright process, if any.
     * Call from @AfterClass.
     */
    public static void stop() {
        Browser browser = BROWSER.get();
        Playwright playwright = PLAYWRIGHT.get();
        if (browser == null && playwright == null) {
            return;
        }
        try {
            closePage();
            if (browser != null) browser.close();
        } finally {
            try {
                if (playwright != null) playwright.close();
            } finally {
                BROWSER.remove();
                PLAYWRIGHT.remove();
            }
        }
        log.info("Playwright stopped on thread {}", Thread.currentThread().getName());
    }

    /**
     * Returns the current thread's active Page, or null if there is none.
     * Use when page reference is needed outside of newPage() caller.
     */
    public static Page getPage() {
        return PAGE.get();
    }

    /**
     * Returns true if the current thread's browser is running.
     */
    public static boolean isRunning() {
        Browser browser = BROWSER.get();
        return browser != null && browser.isConnected();
    }

    private PlaywrightFactory() {}
}
