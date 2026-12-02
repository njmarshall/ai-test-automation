package com.aitesting.saucedemo.playwright.pages;

import com.aitesting.ui.BasePage;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.LoadState;

import java.util.List;

/**
 * Base for the SauceDemo Playwright page objects: data-test locators and the
 * explicit waits every page needs. Adds nothing a test calls directly.
 */
abstract class SaucePlaywrightPage extends BasePage {

    SaucePlaywrightPage(Page page) {
        super(page);
    }

    /**
     * Navigates and waits for the load event, not network idle. Since
     * 2026-12-01 saucedemo.com never reaches Playwright's network-idle state,
     * so BasePage.navigate's NETWORKIDLE wait times out (10s) on every page.
     * Readiness comes from the explicit element waits each page does next
     * (for example LoginPage.open waits for the username field).
     */
    @Override
    protected void navigate(String url) {
        page.navigate(url);
        page.waitForLoadState(LoadState.LOAD);
    }

    /** CSS selector for the site's data-test attribute. */
    static String dt(String value) {
        return "[data-test='" + value + "']";
    }

    /** Waits until the page heading ([data-test=title]) shows exactly this text. */
    void waitForTitle(String title) {
        waitForExactText(dt("title"), title);
    }

    /**
     * Waits until an element matching css has exactly this text.
     * Uses getByText(exact) rather than a regex filter: Java's Pattern.quote
     * emits \Q...\E, which Playwright passes to JavaScript, where it never matches.
     */
    void waitForExactText(String css, String text) {
        page.locator(css)
            .and(page.getByText(text, new Page.GetByTextOptions().setExact(true)))
            .waitFor();
    }

    /** Waits for the element to be visible and returns its rendered text. */
    String visibleText(String css) {
        waitForVisible(css);
        return getInnerText(css);
    }

    /** Waits for the first match to be visible, then returns the text of every match. */
    List<String> allTexts(String css) {
        Locator all = page.locator(css);
        all.first().waitFor();
        return all.allInnerTexts();
    }
}
