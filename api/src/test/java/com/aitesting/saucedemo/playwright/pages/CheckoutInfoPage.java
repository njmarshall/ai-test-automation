package com.aitesting.saucedemo.playwright.pages;

import com.microsoft.playwright.Page;

/** SauceDemo checkout step one, "Your Information" (Playwright). */
public class CheckoutInfoPage extends SaucePlaywrightPage {

    private static final String TITLE       = "Checkout: Your Information";
    private static final String FIRST_NAME  = dt("firstName");
    private static final String LAST_NAME   = dt("lastName");
    private static final String POSTAL_CODE = dt("postalCode");
    private static final String CONTINUE    = dt("continue");

    public CheckoutInfoPage(Page page) {
        super(page);
    }

    public CheckoutInfoPage waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    public CheckoutInfoPage fillInfo(String firstName, String lastName, String postalCode) {
        fill(FIRST_NAME, firstName);
        fill(LAST_NAME, lastName);
        fill(POSTAL_CODE, postalCode);
        return this;
    }

    public CheckoutOverviewPage continueToOverview() {
        click(CONTINUE);
        return new CheckoutOverviewPage(page).waitUntilLoaded();
    }
}
