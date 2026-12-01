package com.aitesting.saucedemo.playwright.pages;

import com.aitesting.saucedemo.SauceDemo;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.SelectOption;

import java.math.BigDecimal;
import java.util.List;

/** SauceDemo product list (Playwright). */
public class InventoryPage extends SaucePlaywrightPage {

    private static final String TITLE       = "Products";
    private static final String ITEM        = dt("inventory-item");
    private static final String ITEM_PRICE  = dt("inventory-item-price");
    private static final String SORT        = dt("product-sort-container");
    private static final String SORT_ACTIVE = dt("active-option");
    private static final String CART_BADGE  = dt("shopping-cart-badge");
    private static final String CART_LINK   = dt("shopping-cart-link");

    public InventoryPage(Page page) {
        super(page);
    }

    public InventoryPage waitUntilLoaded() {
        waitForTitle(TITLE);
        return this;
    }

    public String title() {
        return visibleText(dt("title"));
    }

    public int itemCount() {
        page.locator(ITEM).first().waitFor();
        return page.locator(ITEM).count();
    }

    /**
     * Picks a sort option by its visible label, for example "Price (low to high)",
     * and waits until the dropdown's active label shows it.
     */
    public InventoryPage sortBy(String label) {
        page.locator(SORT).selectOption(new SelectOption().setLabel(label));
        waitForExactText(SORT_ACTIVE, label);
        return this;
    }

    /** Item prices in the order shown on the page. */
    public List<BigDecimal> prices() {
        return allTexts(ITEM_PRICE).stream().map(SauceDemo::dollars).toList();
    }

    /**
     * Adds an item by its id slug (for example "sauce-labs-backpack") and waits
     * until its button turns into "Remove".
     */
    public InventoryPage addToCart(String slug) {
        click(dt("add-to-cart-" + slug));
        waitForVisible(dt("remove-" + slug));
        return this;
    }

    public String cartBadge() {
        return visibleText(CART_BADGE);
    }

    public CartPage openCart() {
        click(CART_LINK);
        return new CartPage(page).waitUntilLoaded();
    }
}
