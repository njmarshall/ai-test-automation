package com.aitesting.saucedemo.ui;

import com.aitesting.saucedemo.SauceDemo;
import com.aitesting.saucedemo.selenium.pages.CartPageSelenium;
import com.aitesting.saucedemo.selenium.pages.CheckoutCompletePageSelenium;
import com.aitesting.saucedemo.selenium.pages.CheckoutOverviewPageSelenium;
import com.aitesting.saucedemo.selenium.pages.InventoryPageSelenium;
import com.aitesting.saucedemo.selenium.pages.LoginPageSelenium;
import com.aitesting.shared.reporting.AllureHelper;
import com.aitesting.ui.selenium.DriverFactory;
import com.aitesting.ui.selenium.SeleniumScreenshotHelper;
import io.qameta.allure.*;
import org.openqa.selenium.WebDriver;
import org.testng.Assert;
import org.testng.ITestResult;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/**
 * SauceDemoSeleniumTests: end-to-end tests against https://www.saucedemo.com
 * with Selenium WebDriver. Same 6 scenarios and assertions as
 * SauceDemoPlaywrightTests.
 *
 * Group "ui-live": excluded from the default gate (api/pom.xml excludedGroups)
 * because the site is a third party we do not control. Run with:
 *   ./mvnw test -pl api -am -Dgroups=ui-live -DexcludedGroups= [-Dbrowser=firefox]
 *
 * Each test gets a fresh browser (DriverFactory) and logs in itself, so tests
 * are independent and can run in any order.
 */
@Epic("SauceDemo E2E")
@Feature("Shop flow (Selenium)")
@Test(groups = SauceDemo.GROUP)
public class SauceDemoSeleniumTests {

    private WebDriver driver;
    private LoginPageSelenium loginPage;

    @BeforeMethod(alwaysRun = true)
    public void setUp() {
        driver = DriverFactory.create();
        loginPage = new LoginPageSelenium(driver).open();
        AllureHelper.parameter("Browser", DriverFactory.browserName());
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown(ITestResult result) {
        if (!result.isSuccess()) {
            SeleniumScreenshotHelper.captureOnFailure(
                driver, "saucedemo_" + result.getName());
        }
        DriverFactory.quit();
    }

    @Story("Login")
    @Severity(SeverityLevel.BLOCKER)
    @Description("standard_user logs in and sees the Products page with 6 items.")
    public void standardUser_login_showsSixInventoryItems() {
        InventoryPageSelenium inventory =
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
        InventoryPageSelenium inventory =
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
        InventoryPageSelenium inventory =
            loginPage.loginAs(SauceDemo.STANDARD_USER, SauceDemo.PASSWORD)
                     .addToCart("sauce-labs-backpack")
                     .addToCart("sauce-labs-bike-light");

        Assert.assertEquals(inventory.cartBadge(), "2");

        CartPageSelenium cart = inventory.openCart();
        Assert.assertEquals(cart.itemNames(),
            List.of("Sauce Labs Backpack", "Sauce Labs Bike Light"));
    }

    @Story("Checkout")
    @Severity(SeverityLevel.BLOCKER)
    @Description("Full checkout: overview total = item total + tax, then the thank-you page.")
    public void fullCheckout_totalIsItemTotalPlusTax_thenThankYou() {
        CheckoutOverviewPageSelenium overview =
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

        CheckoutCompletePageSelenium complete = overview.finish();
        Assert.assertEquals(complete.header(), "Thank you for your order!");
    }
}
