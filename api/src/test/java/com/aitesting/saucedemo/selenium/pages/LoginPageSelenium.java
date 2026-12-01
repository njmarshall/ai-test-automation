package com.aitesting.saucedemo.selenium.pages;

import com.aitesting.saucedemo.SauceDemo;
import org.openqa.selenium.WebDriver;

/** SauceDemo login page (Selenium). */
public class LoginPageSelenium extends SauceSeleniumPage {

    private static final String USERNAME = dt("username");
    private static final String PASSWORD = dt("password");
    private static final String LOGIN    = dt("login-button");
    private static final String ERROR    = dt("error");

    public LoginPageSelenium(WebDriver driver) {
        super(driver);
    }

    public LoginPageSelenium open() {
        navigate(SauceDemo.BASE_URL);
        waitForVisible(USERNAME);
        return this;
    }

    /** Submits credentials expected to fail; stays on the login page. */
    public LoginPageSelenium attemptLogin(String username, String password) {
        type(USERNAME, username);
        type(PASSWORD, password);
        click(LOGIN);
        return this;
    }

    /** Logs in successfully and waits for the inventory page. */
    public InventoryPageSelenium loginAs(String username, String password) {
        attemptLogin(username, password);
        return new InventoryPageSelenium(driver).waitUntilLoaded();
    }

    /** Waits for the error banner and returns its text. */
    public String errorMessage() {
        return getText(ERROR);
    }
}
