package com.aitesting.saucedemo.selenium.pages;

import org.openqa.selenium.WebDriver;

/** SauceDemo checkout complete page (Selenium). */
public class CheckoutCompletePageSelenium extends SauceSeleniumPage {

    private static final String TITLE  = "Checkout: Complete!";
    private static final String HEADER = dt("complete-header");

    public CheckoutCompletePageSelenium(WebDriver driver) {
        super(driver);
    }

    public CheckoutCompletePageSelenium waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    public String header() {
        return getText(HEADER);
    }
}
