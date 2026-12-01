package com.aitesting.saucedemo.selenium.pages;

import com.aitesting.ui.selenium.SeleniumBasePage;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

import java.util.List;

/**
 * Base for the SauceDemo Selenium page objects: data-test locators and the
 * explicit waits every page needs. Adds nothing a test calls directly.
 */
abstract class SauceSeleniumPage extends SeleniumBasePage {

    SauceSeleniumPage(WebDriver driver) {
        super(driver);
    }

    /** CSS selector for the site's data-test attribute. */
    static String dt(String value) {
        return "[data-test='" + value + "']";
    }

    /** Waits until the page heading ([data-test=title]) shows exactly this text. */
    void waitForTitle(String title) {
        wait.until(ExpectedConditions.textToBe(By.cssSelector(dt("title")), title));
    }

    /** Waits until at least one element matches and all matches are visible. */
    List<WebElement> allVisible(String css) {
        return wait.until(
            ExpectedConditions.visibilityOfAllElementsLocatedBy(By.cssSelector(css)));
    }
}
