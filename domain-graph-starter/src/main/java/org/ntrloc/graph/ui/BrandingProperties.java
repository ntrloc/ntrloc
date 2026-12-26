/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the domain presents itself in the UIs.
 *
 * @param displayName the name shown in the UIs' headers
 */
@ConfigurationProperties(prefix = "graph.branding")
public record BrandingProperties(@DefaultValue("domain-graph") String displayName) {
}
