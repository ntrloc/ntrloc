/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process.script;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Packages whose classes process scripts can name without qualifying them, in Groovy and JavaScript alike.
 *
 * @param importPackages the packages; none when unset
 */
@ConfigurationProperties(prefix = "graph.process.script")
public record ProcessScriptProperties(List<String> importPackages) {

    /** Treats an unset list as empty. */
    public ProcessScriptProperties {
        importPackages = importPackages == null ? List.of() : importPackages;
    }
}
