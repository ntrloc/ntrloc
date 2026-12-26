/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import jakarta.servlet.Filter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Serves each UI mount: its files, its welcome page, and index.html for its client-side routes. */
@Configuration
@EnableConfigurationProperties(UiHostingProperties.class)
public class UiHostingConfiguration implements WebMvcConfigurer {

    private final UiHostingProperties properties;

    /**
     * Creates the configuration.
     *
     * @param properties the mounts to serve
     */
    public UiHostingConfiguration(UiHostingProperties properties) {
        this.properties = properties;
    }

    @Bean
    Filter mountWelcomePageFilter() {
        return new MountWelcomePageFilter(properties);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        for (UiHostingProperties.Mount mount : properties.mounts()) {
            String path = mount.path().endsWith("/") ? mount.path() : mount.path() + "/";
            String location = mount.location().endsWith("/") ? mount.location() : mount.location() + "/";
            registry.addResourceHandler(path + "**")
                    .addResourceLocations(location)
                    .resourceChain(true)
                    .addResolver(new SpaFallbackResourceResolver())
                    .addTransformer(new MountBasePathResourceTransformer(path));
        }

        // Admin UI extension bundles: plain files, no SPA fallback.
        registry.addResourceHandler("/admin-ui-extensions/**")
                .addResourceLocations("classpath:/static/admin-ui-extensions/");
    }
}
