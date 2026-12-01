package com.aitesting.saucedemo.selenium.pages;

import com.aitesting.saucedemo.SauceDemo;
import org.openqa.selenium.WebDriver;

import java.math.BigDecimal;

/** SauceDemo checkout step two, "Overview" (Selenium). */
public class CheckoutOverviewPageSelenium extends SauceSeleniumPage {

    private static final String TITLE      = "Checkout: Overview";
    private static final String ITEM_TOTAL = dt("subtotal-label");
    private static final String TAX        = dt("tax-label");
    private static final String TOTAL      = dt("total-label");
    private static final String FINISH     = dt("finish");

    public CheckoutOverviewPageSelenium(WebDriver driver) {
        super(driver);
    }

    public CheckoutOverviewPageSelenium waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    /** "Item total: $29.99" as 29.99. */
    public BigDecimal itemTotal() {
        return SauceDemo.dollars(getText(ITEM_TOTAL));
    }

    /** "Tax: $2.40" as 2.40. */
    public BigDecimal tax() {
        return SauceDemo.dollars(getText(TAX));
    }

    /** "Total: $32.39" as 32.39. */
    public BigDecimal total() {
        return SauceDemo.dollars(getText(TOTAL));
    }

    public CheckoutCompletePageSelenium finish() {
        click(FINISH);
        return new CheckoutCompletePageSelenium(driver).waitUntilLoaded();
    }
}
