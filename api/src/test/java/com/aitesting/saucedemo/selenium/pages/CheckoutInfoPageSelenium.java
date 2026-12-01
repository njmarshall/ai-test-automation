package com.aitesting.saucedemo.selenium.pages;

import org.openqa.selenium.WebDriver;

/** SauceDemo checkout step one, "Your Information" (Selenium). */
public class CheckoutInfoPageSelenium extends SauceSeleniumPage {

    private static final String TITLE       = "Checkout: Your Information";
    private static final String FIRST_NAME  = dt("firstName");
    private static final String LAST_NAME   = dt("lastName");
    private static final String POSTAL_CODE = dt("postalCode");
    private static final String CONTINUE    = dt("continue");

    public CheckoutInfoPageSelenium(WebDriver driver) {
        super(driver);
    }

    public CheckoutInfoPageSelenium waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    public CheckoutInfoPageSelenium fillInfo(String firstName, String lastName, String postalCode) {
        type(FIRST_NAME, firstName);
        type(LAST_NAME, lastName);
        type(POSTAL_CODE, postalCode);
        return this;
    }

    public CheckoutOverviewPageSelenium continueToOverview() {
        click(CONTINUE);
        return new CheckoutOverviewPageSelenium(driver).waitUntilLoaded();
    }
}
