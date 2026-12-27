/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/**
 * Turns Spring's multipart resolution off, with the highest precedence, in every application on the starter: upload
 * streams the request itself, and resolution would consume it first (or reject large files outright). An environment
 * post-processor, to win before MultipartAutoConfiguration reads it.
 */
public class BinaryUploadMultipartEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /** Creates the post-processor. */
    public BinaryUploadMultipartEnvironmentPostProcessor() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(
                new MapPropertySource("domainGraphStarterBinaryUploadRequirement",
                        Map.of("spring.servlet.multipart.enabled", false)));
    }
}
