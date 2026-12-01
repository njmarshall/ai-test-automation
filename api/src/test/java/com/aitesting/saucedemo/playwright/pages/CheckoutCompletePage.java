package com.aitesting.saucedemo.playwright.pages;

import com.microsoft.playwright.Page;

/** SauceDemo checkout complete page (Playwright). */
public class CheckoutCompletePage extends SaucePlaywrightPage {

    private static final String TITLE  = "Checkout: Complete!";
    private static final String HEADER = dt("complete-header");

    public CheckoutCompletePage(Page page) {
        super(page);
    }

    public CheckoutCompletePage waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    public String header() {
        return visibleText(HEADER);
    }
}
