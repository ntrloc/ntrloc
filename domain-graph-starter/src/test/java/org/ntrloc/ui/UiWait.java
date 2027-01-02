/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.ui;

import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.WebDriverWait;
import java.time.Duration;

/**
 * How every UI test waits: up to 15 seconds, looking again every 50 ms (Selenium's default of 500 ms spent most of a
 * test's time asleep), and trying again when React replaces an element mid-read.
 */
final class UiWait {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final Duration POLLING = Duration.ofMillis(50);

    private UiWait() {
    }

    static WebDriverWait of(WebDriver driver) {
        return (WebDriverWait) new WebDriverWait(driver, TIMEOUT, POLLING).ignoring(StaleElementReferenceException.class);
    }
}
