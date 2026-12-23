/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph;

import org.ntrloc.graph.inventory.binary.storage.BinaryStorageAdapterConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Test-only entry point. Nothing under main/ depends on this — it exists purely so
 * integration tests in this module have a Spring Boot context to bootstrap, since the
 * module currently ships no production Application class of its own. Also scans UI hosting so
 * the admin UI Selenium tests (AbstractUiIntegrationTest) share this one context.
 */
@SpringBootApplication(scanBasePackages = "org.ntrloc.graph")
@EnableConfigurationProperties(BinaryStorageAdapterConfiguration.class)
public class TestApplication {

    public static void main(String[] args) {
        SpringApplication.run(TestApplication.class, args);
    }
}
