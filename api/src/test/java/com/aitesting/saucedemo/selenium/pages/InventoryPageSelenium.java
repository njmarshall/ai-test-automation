package com.aitesting.saucedemo.selenium.pages;

import com.aitesting.saucedemo.SauceDemo;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;

import java.math.BigDecimal;
import java.util.List;

/** SauceDemo product list (Selenium). */
public class InventoryPageSelenium extends SauceSeleniumPage {

    private static final String TITLE       = "Products";
    private static final String ITEM        = dt("inventory-item");
    private static final String ITEM_PRICE  = dt("inventory-item-price");
    private static final String SORT        = dt("product-sort-container");
    private static final String SORT_ACTIVE = dt("active-option");
    private static final String CART_BADGE  = dt("shopping-cart-badge");
    private static final String CART_LINK   = dt("shopping-cart-link");

    public InventoryPageSelenium(WebDriver driver) {
        super(driver);
    }

    public InventoryPageSelenium waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    public String title() {
        return getText(dt("title"));
    }

    public int itemCount() {
        return allVisible(ITEM).size();
    }

    /**
     * Picks a sort option by its visible label, for example "Price (low to high)",
     * and waits until the dropdown's active label shows it.
     */
    public InventoryPageSelenium sortBy(String label) {
        new Select(waitForVisible(SORT)).selectByVisibleText(label);
        wait.until(ExpectedConditions.textToBe(By.cssSelector(SORT_ACTIVE), label));
        return this;
    }

    /** Item prices in the order shown on the page. */
    public List<BigDecimal> prices() {
        return allVisible(ITEM_PRICE).stream()
            .map(WebElement::getText)
            .map(SauceDemo::dollars)
            .toList();
    }

    /**
     * Adds an item by its id slug (for example "sauce-labs-backpack") and waits
     * until its button turns into "Remove".
     */
    public InventoryPageSelenium addToCart(String slug) {
        click(dt("add-to-cart-" + slug));
        waitForVisible(dt("remove-" + slug));
        return this;
    }

    public String cartBadge() {
        return getText(CART_BADGE);
    }

    public CartPageSelenium openCart() {
        click(CART_LINK);
        return new CartPageSelenium(driver).waitUntilLoaded();
    }
}
