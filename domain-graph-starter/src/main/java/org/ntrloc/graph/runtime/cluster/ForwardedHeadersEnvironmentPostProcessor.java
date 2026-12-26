/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.cluster;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/**
 * Honors X-Forwarded-* headers from private and loopback addresses ("native"), so URLs built from a request describe
 * the public address behind a load balancer. A default: a deployment can choose another strategy.
 */
public class ForwardedHeadersEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /** Creates the post-processor. */
    public ForwardedHeadersEnvironmentPostProcessor() {
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addLast(
                new MapPropertySource("ntrlocForwardedHeadersDefault", Map.of("server.forward-headers-strategy", "native")));
    }
}
