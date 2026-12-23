/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.ntrloc.ui.UiBrowser;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;

/** The Operations screen's Problems card, in one domain's browser. */
final class ProblemsCard {

    private static final By CARD = By.cssSelector("operations-card[data-testid='problems']");

    private final UiBrowser browser;

    private ProblemsCard(UiBrowser browser) {
        this.browser = browser;
    }

    static ProblemsCard open(UiBrowser browser) {
        browser.openAdminUi("/operations");
        return shown(browser);
    }

    /** The card on the page the browser is on now (come from a link). */
    static ProblemsCard shown(UiBrowser browser) {
        browser.await().until(ExpectedConditions.visibilityOfElementLocated(CARD));
        return new ProblemsCard(browser);
    }

    /** The problem of this kind whose summary says this, once it's shown. */
    Problem problem(String kind, String summary) {
        By row = By.xpath("//problem-row[@data-kind='" + kind + "'][.//problem-summary[normalize-space()=\"" + summary + "\"]]");
        browser.await().until(ExpectedConditions.visibilityOfElementLocated(row));
        return new Problem(row);
    }

    final class Problem {
        private final By locator;

        private Problem(By locator) {
            this.locator = locator;
        }

        private WebElement element() {
            return browser.driver().findElement(locator);
        }

        /** Its facts, by what each is: "Since", "Why", ... */
        Map<String, String> facts() {
            Map<String, String> facts = new LinkedHashMap<>();
            List<WebElement> terms = element().findElements(By.cssSelector("problem-facts dt"));
            List<WebElement> values = element().findElements(By.cssSelector("problem-facts dd"));
            for (int i = 0; i < terms.size(); i++) facts.put(terms.get(i).getText(), values.get(i).getText());
            return facts;
        }

        String detail() {
            return element().findElement(By.tagName("problem-detail")).getText();
        }

        String severity() {
            return element().getAttribute("data-severity");
        }

        boolean focused() {
            return element().getAttribute("data-focused") != null;
        }

        List<String> actions() {
            return element().findElements(By.tagName("button")).stream().map(WebElement::getText).toList();
        }

        void act(String label) {
            element().findElement(By.xpath(".//button[normalize-space()='" + label + "']")).click();
        }

        /** Follows its link to where it's dealt with. */
        void follow(String label) {
            element().findElement(By.xpath(".//a[normalize-space()='" + label + "']")).click();
        }

        void awaitGone() {
            browser.await().until(ExpectedConditions.invisibilityOfElementLocated(locator));
        }
    }
}
