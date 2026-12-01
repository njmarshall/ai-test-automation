package com.aitesting.saucedemo.selenium.pages;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;

/** SauceDemo cart (Selenium). */
public class CartPageSelenium extends SauceSeleniumPage {

    private static final String TITLE     = "Your Cart";
    private static final String ITEM_NAME = dt("inventory-item-name");
    private static final String CHECKOUT  = dt("checkout");

    public CartPageSelenium(WebDriver driver) {
        super(driver);
    }

    public CartPageSelenium waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    /** Names of the items in the cart, in cart order. */
    public List<String> itemNames() {
        return allVisible(ITEM_NAME).stream().map(WebElement::getText).toList();
    }

    public CheckoutInfoPageSelenium checkout() {
        click(CHECKOUT);
        return new CheckoutInfoPageSelenium(driver).waitUntilLoaded();
    }
}
