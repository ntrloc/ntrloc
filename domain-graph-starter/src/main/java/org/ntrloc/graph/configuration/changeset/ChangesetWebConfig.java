/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/** Registers ChangesetScopeResolver for controllers. */
@Configuration
public class ChangesetWebConfig implements WebMvcConfigurer {

    private final ChangesetScopeResolver changesetScopeResolver;

    /**
     * Creates the configuration.
     *
     * @param changesetScopeResolver resolves ChangesetScope parameters
     */
    public ChangesetWebConfig(ChangesetScopeResolver changesetScopeResolver) {
        this.changesetScopeResolver = changesetScopeResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(changesetScopeResolver);
    }
}
