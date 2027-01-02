/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The system's name and environment: both required, and the cluster's name and its cookies' names made from them. */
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

    // A browser keeps cookies by host, not port: two systems on one host keep their sessions apart only by name.
    @Test
    void theCookies_areNamedForTheCluster_inCharactersACookieNameMayUse() {
        SystemIdentity product = configuration.systemIdentity("Product domain", "dev");

        assertThat(product.sessionCookieName()).isEqualTo("SESSION-Product_domain-dev");
        assertThat(product.csrfCookieName()).isEqualTo("XSRF-TOKEN-Product_domain-dev");
        assertThat(configuration.systemIdentity("Warehouse", "dev").sessionCookieName()).isNotEqualTo(product.sessionCookieName());
    }
}
