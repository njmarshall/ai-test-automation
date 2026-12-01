package com.aitesting.saucedemo.playwright.pages;

import com.aitesting.saucedemo.SauceDemo;
import com.microsoft.playwright.Page;

/** SauceDemo login page (Playwright). */
public class LoginPage extends SaucePlaywrightPage {

    private static final String USERNAME = dt("username");
    private static final String PASSWORD = dt("password");
    private static final String LOGIN    = dt("login-button");
    private static final String ERROR    = dt("error");

    public LoginPage(Page page) {
        super(page);
    }

    public LoginPage open() {
        navigate(SauceDemo.BASE_URL);
        waitForVisible(USERNAME);
        return this;
    }

    /** Submits credentials expected to fail; stays on the login page. */
    public LoginPage attemptLogin(String username, String password) {
        fill(USERNAME, username);
        fill(PASSWORD, password);
        click(LOGIN);
        return this;
    }

    /** Logs in successfully and waits for the inventory page. */
    public InventoryPage loginAs(String username, String password) {
        attemptLogin(username, password);
        return new InventoryPage(page).waitUntilLoaded();
    }

    /** Waits for the error banner and returns its text. */
    public String errorMessage() {
        return visibleText(ERROR);
    }
}
