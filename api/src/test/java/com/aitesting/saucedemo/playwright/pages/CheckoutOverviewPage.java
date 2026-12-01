package com.aitesting.saucedemo.playwright.pages;

import com.aitesting.saucedemo.SauceDemo;
import com.microsoft.playwright.Page;

import java.math.BigDecimal;

/** SauceDemo checkout step two, "Overview" (Playwright). */
public class CheckoutOverviewPage extends SaucePlaywrightPage {

    private static final String TITLE      = "Checkout: Overview";
    private static final String ITEM_TOTAL = dt("subtotal-label");
    private static final String TAX        = dt("tax-label");
    private static final String TOTAL      = dt("total-label");
    private static final String FINISH     = dt("finish");

    public CheckoutOverviewPage(Page page) {
        super(page);
    }

    public CheckoutOverviewPage waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    /** "Item total: $29.99" as 29.99. */
    public BigDecimal itemTotal() {
        return SauceDemo.dollars(visibleText(ITEM_TOTAL));
    }

    /** "Tax: $2.40" as 2.40. */
    public BigDecimal tax() {
        return SauceDemo.dollars(visibleText(TAX));
    }

    /** "Total: $32.39" as 32.39. */
    public BigDecimal total() {
        return SauceDemo.dollars(visibleText(TOTAL));
    }

    public CheckoutCompletePage finish() {
        click(FINISH);
        return new CheckoutCompletePage(page).waitUntilLoaded();
    }
}
