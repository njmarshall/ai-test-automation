package com.aitesting.saucedemo.ui;

import com.aitesting.saucedemo.SauceDemo;
import com.aitesting.saucedemo.playwright.pages.CartPage;
import com.aitesting.saucedemo.playwright.pages.CheckoutCompletePage;
import com.aitesting.saucedemo.playwright.pages.CheckoutOverviewPage;
import com.aitesting.saucedemo.playwright.pages.InventoryPage;
import com.aitesting.saucedemo.playwright.pages.LoginPage;
import com.aitesting.shared.reporting.AllureHelper;
import com.aitesting.ui.PlaywrightFactory;
import com.aitesting.ui.ScreenshotHelper;
import com.aitesting.ui.UIConfig;
import com.microsoft.playwright.Page;
import io.qameta.allure.*;
import org.testng.Assert;
import org.testng.ITestResult;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/**
 * SauceDemoPlaywrightTests: end-to-end tests against https://www.saucedemo.com
 * with Playwright. Same 6 scenarios and assertions as SauceDemoSeleniumTests.
 *
 * Group "ui-live": excluded from the default gate (api/pom.xml excludedGroups)
 * because the site is a third party we do not control. Run with:
 *   ./mvnw test -pl api -am -Dgroups=ui-live -DexcludedGroups=
 *
 * One browser per class (PlaywrightFactory.start), a fresh BrowserContext per
 * test, and each test logs in itself, so tests are independent.
 */
@Epic("SauceDemo E2E")
@Feature("Shop flow (Playwright)")
@Test(groups = SauceDemo.GROUP)
public class SauceDemoPlaywrightTests {

    private Page page;
    private LoginPage loginPage;

    @BeforeClass(alwaysRun = true)
    public void startBrowser() {
        PlaywrightFactory.start();
    }

    @AfterClass(alwaysRun = true)
    public void stopBrowser() {
        PlaywrightFactory.stop();
    }

    @BeforeMethod(alwaysRun = true)
    public void setUp() {
        page = PlaywrightFactory.newPage();
        loginPage = new LoginPage(page).open();
        AllureHelper.parameter("Browser", UIConfig.getBrowserType());
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown(ITestResult result) {
        if (!result.isSuccess()) {
            ScreenshotHelper.captureOnFailure(page, "saucedemo_" + result.getName());
        }
        PlaywrightFactory.closePage();
    }

    @Story("Login")
    @Severity(SeverityLevel.BLOCKER)
    @Description("standard_user logs in and sees the Products page with 6 items.")
    public void standardUser_login_showsSixInventoryItems() {
        InventoryPage inventory =
            loginPage.loginAs(SauceDemo.STANDARD_USER, SauceDemo.PASSWORD);

        Assert.assertEquals(inventory.title(), "Products");
        Assert.assertEquals(inventory.itemCount(), 6);
    }

    @Story("Login")
    @Severity(SeverityLevel.CRITICAL)
    @Description("locked_out_user sees the exact locked-out error.")
    public void lockedOutUser_login_showsLockedOutError() {
        loginPage.attemptLogin(SauceDemo.LOCKED_OUT_USER, SauceDemo.PASSWORD);

        Assert.assertEquals(loginPage.errorMessage(),
            "Epic sadface: Sorry, this user has been locked out.");
    }

    @Story("Login")
    @Severity(SeverityLevel.CRITICAL)
    @Description("A wrong password shows the exact credentials error.")
    public void wrongPassword_login_showsCredentialsError() {
        loginPage.attemptLogin(SauceDemo.STANDARD_USER, "wrong_password");

        Assert.assertEquals(loginPage.errorMessage(),
            "Epic sadface: Username and password do not match any user in this service");
    }

    @Story("Inventory")
    @Severity(SeverityLevel.NORMAL)
    @Description("Sorting by price low to high lists the 6 prices in ascending order.")
    public void sortByPriceLowToHigh_pricesAscending() {
        InventoryPage inventory =
            loginPage.loginAs(SauceDemo.STANDARD_USER, SauceDemo.PASSWORD)
                     .sortBy("Price (low to high)");

        List<BigDecimal> prices = inventory.prices();
        List<BigDecimal> ascending =
            prices.stream().sorted(Comparator.naturalOrder()).toList();
        AllureHelper.parameter("Prices", prices);

        Assert.assertEquals(prices.size(), 6);
        Assert.assertEquals(prices, ascending);
    }

    @Story("Cart")
    @Severity(SeverityLevel.CRITICAL)
    @Description("Adding 2 items shows badge 2 and the cart lists exactly those 2.")
    public void addTwoItems_badgeAndCartShowExactlyThoseTwo() {
        InventoryPage inventory =
            loginPage.loginAs(SauceDemo.STANDARD_USER, SauceDemo.PASSWORD)
                     .addToCart("sauce-labs-backpack")
                     .addToCart("sauce-labs-bike-light");

        Assert.assertEquals(inventory.cartBadge(), "2");

        CartPage cart = inventory.openCart();
        Assert.assertEquals(cart.itemNames(),
            List.of("Sauce Labs Backpack", "Sauce Labs Bike Light"));
    }

    @Story("Checkout")
    @Severity(SeverityLevel.BLOCKER)
    @Description("Full checkout: overview total = item total + tax, then the thank-you page.")
    public void fullCheckout_totalIsItemTotalPlusTax_thenThankYou() {
        CheckoutOverviewPage overview =
            loginPage.loginAs(SauceDemo.STANDARD_USER, SauceDemo.PASSWORD)
                     .addToCart("sauce-labs-backpack")
                     .openCart()
                     .checkout()
                     .fillInfo("Test", "User", "94105")
                     .continueToOverview();

        BigDecimal itemTotal = overview.itemTotal();
        BigDecimal tax = overview.tax();
        BigDecimal total = overview.total();
        AllureHelper.parameter("Item total", itemTotal);
        AllureHelper.parameter("Tax", tax);
        AllureHelper.parameter("Total", total);

        Assert.assertEquals(itemTotal, new BigDecimal("29.99"));
        Assert.assertEquals(total, itemTotal.add(tax));

        CheckoutCompletePage complete = overview.finish();
        Assert.assertEquals(complete.header(), "Thank you for your order!");
    }
}
