/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.startup;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Reads the SystemIdentity, refusing to start without both its settings. */
@Configuration
public class SystemIdentityConfiguration {

    /** Creates the configuration. */
    public SystemIdentityConfiguration() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * The system's identity.
     *
     * @param name spring.application.name
     * @param environment graph.environment
     * @return the identity
     */
    @Bean
    public SystemIdentity systemIdentity(@Value("${spring.application.name:}") String name, @Value("${graph.environment:}") String environment) {
        if (name.isBlank()) throw new IllegalStateException("spring.application.name must name the system");
        if (environment.isBlank()) throw new IllegalStateException("graph.environment must say which environment this is (dev, qa, staging, prod…)");
        return new SystemIdentity(name.strip(), environment.strip());
    }
}
