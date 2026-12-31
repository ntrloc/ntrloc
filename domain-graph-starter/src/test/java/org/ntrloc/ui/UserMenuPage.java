/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import java.time.Duration;

import org.openqa.selenium.By;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

/** The admin UI's user menu at the far right of the header: who's signed in, and Logout. */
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

    /** What the header shows: the user's name. */
    String shown() {
        return driver.findElement(TRIGGER).getText().replaceAll("\\s+", " ").trim();
    }

    /** The menu's action: "Logout". */
    String action() {
        String label = openMenu().findElement(By.cssSelector("user-menu-actions button")).getText();
        close();
        return label;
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
