package com.aitesting.saucedemo.playwright.pages;

import com.microsoft.playwright.Page;

import java.util.List;

/** SauceDemo cart (Playwright). */
public class CartPage extends SaucePlaywrightPage {

    private static final String TITLE     = "Your Cart";
    private static final String ITEM_NAME = dt("inventory-item-name");
    private static final String CHECKOUT  = dt("checkout");

    public CartPage(Page page) {
        super(page);
    }

    public CartPage waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    /** Names of the items in the cart, in cart order. */
    public List<String> itemNames() {
        return allTexts(ITEM_NAME);
    }

    public CheckoutInfoPage checkout() {
        click(CHECKOUT);
        return new CheckoutInfoPage(page).waitUntilLoaded();
    }
}
