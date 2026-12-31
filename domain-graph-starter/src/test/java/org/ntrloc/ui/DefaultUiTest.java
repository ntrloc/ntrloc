/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * The default UI (ntrloc-default-ui), as a domain's user meets it: they open the domain's own address, sign in, and
 * land on it at /ui/, its header naming the domain and them, as a menu; signing out from it ends the session.
 */
class DefaultUiTest extends AbstractUiIntegrationTest {

    @Autowired
    private UserStore userStore;

    @AfterEach
    void signedInHereOnly() {
        forgetSignIn();
    }

    @Test
    void aUserOpeningTheDomain_landsOnTheDefaultUi_signedIn_andSignsOutThere() {
        String email = "ui-user-" + UUID.randomUUID() + "@example.com";
        String password = UUID.randomUUID().toString();
        var user = userStore.createUser("UI Test User", email, false);
        userStore.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(password));

        driver.manage().deleteAllCookies();
        driver.get(serverUrl("/"));
        await().until(ExpectedConditions.visibilityOfElementLocated(By.name("username"))).sendKeys(email);
        driver.findElement(By.name("password")).sendKeys(password);
        driver.findElement(By.name("password")).submit();

        await().until(ExpectedConditions.urlToBe(serverUrl("/ui/")));
        await().until(ExpectedConditions.textToBe(By.cssSelector(".layout-user"), "UI Test User"));
        assertThat(driver.findElement(By.cssSelector(".layout-domain")).getText()).isEqualTo("domain-graph");
        assertThat(driver.findElement(By.cssSelector(".layout-environment")).getText()).isEqualTo("test");

        // Who's signed in is a menu; one who isn't an admin is offered no one to act as.
        SearchCanvasPage canvas = SearchCanvasPage.of(driver);
        assertThat(canvas.actableUsers()).isEmpty();

        writeCoverage("DefaultUiTest-signedIn"); // the sign-in page that follows has none
        canvas.signOut();
        await().until(ExpectedConditions.urlToBe(serverUrl("/login")));
        driver.get(serverUrl("/ui/"));
        await().until(ExpectedConditions.visibilityOfElementLocated(By.name("username")));
    }
}
