/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changelog;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on @Scheduled jobs, for changelog pruning (ChangeLogRetention), the first scheduled job here. */
@Configuration
@EnableScheduling
public class ChangeLogConfiguration {

    /** Creates the configuration. */
    public ChangeLogConfiguration() {
        // Constructor required by doclint for Javadoc purposes.
    }
}
