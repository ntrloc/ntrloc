/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The system's name and environment: both required, and the cluster's name made from them. */
class SystemIdentityTest {

    private final SystemIdentityConfiguration configuration = new SystemIdentityConfiguration();

    @Test
    void aSystemWithoutAnEnvironment_refusesToStart() {
        assertThatThrownBy(() -> configuration.systemIdentity("Product domain", " ")).hasMessageContaining("graph.environment");
    }

    @Test
    void aSystemWithoutAName_refusesToStart() {
        assertThatThrownBy(() -> configuration.systemIdentity("", "dev")).hasMessageContaining("spring.application.name");
    }

    @Test
    void theClusterName_keepsEachEnvironmentsNodesApart() {
        assertThat(configuration.systemIdentity("Product domain", "dev").clusterName()).isEqualTo("Product domain-dev");
        assertThat(configuration.systemIdentity("Product domain", "prod").clusterName()).isEqualTo("Product domain-prod");
    }
}
