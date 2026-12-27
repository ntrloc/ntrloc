/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.enforcement;

import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/**
 * Method-level principal enforcement, which also guards calls that never pass through HTTP (process scripts, MCP
 * tools). The servlet variant: the reactive one fails on methods that don't return a Publisher.
 */
@Configuration
@EnableMethodSecurity
public class MethodSecurityConfig {

    /** Creates the configuration. */
    public MethodSecurityConfig() {
        // Constructor required by doclint for Javadoc purposes.
    }
}
