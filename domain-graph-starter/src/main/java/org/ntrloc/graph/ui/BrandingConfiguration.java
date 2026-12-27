/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Turns on BrandingProperties. */
@Configuration
@EnableConfigurationProperties(BrandingProperties.class)
public class BrandingConfiguration {

    /** Creates the configuration. */
    public BrandingConfiguration() {
        // Constructor required by doclint for Javadoc purposes.
    }
}
