/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.resources.Resource;
import org.junit.jupiter.api.Test;

/** Telemetry is told the environment by default, but an explicit otel.resource.attributes wins. */
class EnvironmentResourceCustomizerTest {

    private static final AttributeKey<String> ENVIRONMENT = AttributeKey.stringKey("deployment.environment.name");

    @Test
    void theEnvironment_isAddedToTheResource() {
        Resource resource = EnvironmentResourceCustomizer.withEnvironment(Resource.empty(), "qa");

        assertThat(resource.getAttribute(ENVIRONMENT)).isEqualTo("qa");
    }

    @Test
    void anEnvironmentSetThroughOtelsOwnSettings_wins() {
        Resource configured = Resource.create(Attributes.of(ENVIRONMENT, "qa-eu"));

        assertThat(EnvironmentResourceCustomizer.withEnvironment(configured, "qa").getAttribute(ENVIRONMENT)).isEqualTo("qa-eu");
    }
}
