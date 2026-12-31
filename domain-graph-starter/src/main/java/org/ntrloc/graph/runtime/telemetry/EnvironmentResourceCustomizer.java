/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.telemetry;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;
import io.opentelemetry.sdk.resources.Resource;
import org.ntrloc.graph.runtime.startup.SystemIdentity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Tells telemetry which environment this is, as deployment.environment.name. A default only: one given through
 * otel.resource.attributes wins, as otel.service.name does over spring.application.name.
 */
@Configuration
public class EnvironmentResourceCustomizer {

    private static final AttributeKey<String> ENVIRONMENT = AttributeKey.stringKey("deployment.environment.name");

    /** Creates the configuration. */
    public EnvironmentResourceCustomizer() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * Adds the environment to the resource every signal carries, unless it's set already.
     *
     * @param identity the system's identity
     * @return the customizer
     */
    @Bean
    public AutoConfigurationCustomizerProvider environmentResource(SystemIdentity identity) {
        return customizer -> customizer.addResourceCustomizer((resource, config) -> withEnvironment(resource, identity.environment()));
    }

    /**
     * The resource, saying which environment this is unless it says so already.
     *
     * @param resource the resource as configured
     * @param environment graph.environment
     * @return the resource, with deployment.environment.name
     */
    static Resource withEnvironment(Resource resource, String environment) {
        return Resource.create(Attributes.of(ENVIRONMENT, environment)).merge(resource);
    }
}
