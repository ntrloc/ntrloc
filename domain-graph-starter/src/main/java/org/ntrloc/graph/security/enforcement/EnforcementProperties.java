/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.enforcement;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

// graph.security.enforcement: what SecurityConfig enforces.
@Component
@ConfigurationProperties(prefix = "graph.security.enforcement")
public class EnforcementProperties {

    /**
     * Ant-style path patterns (e.g. "/webhooks/**") an application built on ntrloc wants open, past the
     * authenticated-by-default rule; added to "/login", which is always open. Null when unset.
     */
    private List<String> openPaths;

    public List<String> getOpenPaths() {
        return openPaths;
    }

    public void setOpenPaths(List<String> openPaths) {
        this.openPaths = openPaths;
    }
}
