/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/** Registers SandboxScopeResolver for controllers. */
@Configuration
public class SandboxWebConfig implements WebMvcConfigurer {

    private final SandboxScopeResolver sandboxScopeResolver;

    /**
     * Creates the configuration.
     *
     * @param sandboxScopeResolver resolves SandboxScope parameters
     */
    public SandboxWebConfig(SandboxScopeResolver sandboxScopeResolver) {
        this.sandboxScopeResolver = sandboxScopeResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(sandboxScopeResolver);
    }
}
