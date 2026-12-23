/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.time.Duration;
import java.util.List;

import org.openqa.selenium.By;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/**
 * The user menu at the far right of the header: who's signed in (or who's impersonated), Logout or Stop
 * impersonation, and for an admin the users they can impersonate.
 */
class UserMenuPage {

    private static final By TRIGGER = By.cssSelector("user-menu .popover-button-trigger");
    private static final By OPTIONS = By.cssSelector("user-menu-options");

    private final WebDriver driver;

    private UserMenuPage(WebDriver driver) {
        this.driver = driver;
    }

    static UserMenuPage of(WebDriver driver) {
        var page = new UserMenuPage(driver);
        page.await().until(ExpectedConditions.elementToBeClickable(TRIGGER));
        return page;
    }

    /** What the header shows, as rendered: the user's name, or while impersonating "name email IMPERSONATED". */
    String shown() {
        return driver.findElement(TRIGGER).getText().replaceAll("\\s+", " ").trim();
    }

    boolean impersonating() {
        return driver.findElement(By.cssSelector("user-menu")).getAttribute("data-impersonating") != null;
    }

    /** The menu's action: "Logout", or "Stop impersonation". */
    String action() {
        String label = openMenu().findElement(By.cssSelector("user-menu-actions button")).getText();
        close();
        return label;
    }

    /** The users offered to impersonate, as "name (email)", once they've loaded. */
    List<String> impersonatable() {
        WebElement menu = openMenu();
        await().until(d -> menu.findElements(By.xpath(".//p[normalize-space()='Loading users…']")).isEmpty());
        List<String> users = menu.findElements(By.cssSelector("ul[role='listbox'] button")).stream().map(WebElement::getText).toList();
        close();
        return users;
    }

    UserMenuPage impersonate(String displayName) {
        WebElement menu = openMenu();
        await().until(d -> !menu.findElements(By.cssSelector("ul[role='listbox']")).isEmpty());
        menu.findElement(By.xpath(".//ul[@role='listbox']//button[starts-with(normalize-space(), '" + displayName + " (')]")).click();
        await().until(d -> shown().startsWith(displayName + " "));
        return this;
    }

    UserMenuPage stopImpersonating(String ownName) {
        openMenu().findElement(By.xpath(".//button[normalize-space()='Stop impersonation']")).click();
        await().until(d -> shown().equals(ownName));
        return this;
    }

    void logout() {
        openMenu().findElement(By.xpath(".//button[normalize-space()='Logout']")).click();
    }

    private WebElement openMenu() {
        WebElement trigger = driver.findElement(TRIGGER);
        if (!"true".equals(trigger.getAttribute("aria-expanded"))) trigger.click();
        return await().until(ExpectedConditions.visibilityOfElementLocated(OPTIONS));
    }

    private void close() {
        driver.findElement(TRIGGER).click();
        await().until(ExpectedConditions.invisibilityOfElementLocated(OPTIONS));
    }

    private WebDriverWait await() {
        var wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        wait.ignoring(StaleElementReferenceException.class);
        return wait;
    }
}
