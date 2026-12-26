/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

/**
 * The Peering screen is always offered. A domain starts with no name or URL for peers: its admin gives it both there,
 * and only then can add a peer; with no peers, they can be removed again.
 */
class PeeringSetupUiTest extends AbstractUiIntegrationTest {

    private static final By SELF = By.cssSelector("peering-self");

    @Test
    void anAdminNamesThisDomain_beforeAddingAPeer() {
        openAdminUiAs(admin(), "/peering");
        await().until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("a[aria-label='Peering']")));
        await().until(ExpectedConditions.attributeToBe(SELF, "data-editing", "true"));
        assertThat(button("Add peer").isEnabled()).as("no peer before a name and URL").isFalse();
        assertThat(button("Save").isEnabled()).isFalse();

        field("Known to peers as").sendKeys("Warehouse");
        field("Reached by peers at").sendKeys("not a url");
        assertThat(driver.findElement(SELF).getText()).contains("An http or https URL");
        field("Reached by peers at").clear();
        field("Reached by peers at").sendKeys("https://warehouse.example.com");
        button("Save").click();

        await().until(d -> d.findElement(SELF).getAttribute("data-editing") == null);
        assertThat(driver.findElement(SELF).getText()).contains("Warehouse").contains("https://warehouse.example.com");
        assertThat(button("Add peer").isEnabled()).isTrue();

        button("Remove").click();
        await().until(ExpectedConditions.attributeToBe(SELF, "data-editing", "true"));
        assertThat(button("Add peer").isEnabled()).isFalse();
    }

    private WebElement field(String label) {
        return driver.findElement(SELF).findElement(By.cssSelector("input[aria-label='" + label + "']"));
    }

    private WebElement button(String text) {
        return driver.findElement(By.tagName("peering-view")).findElement(By.xpath(".//button[normalize-space()='" + text + "']"));
    }
}
