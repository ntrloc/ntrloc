/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.telemetry;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

/**
 * Every request is traced, so its trace and span ids reach the logs and the error pages; whether anything is
 * *transmitted* is the one opt-in flag, graph.telemetry.enabled (default off). Off, the OTel SDK still runs but every
 * exporter is "none". Runs as an EnvironmentPostProcessor because it has to win before the OTel SDK autoconfiguration
 * reads these properties; addFirst gives it the highest precedence.
 */
public class NtrlocTelemetryEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /** Creates the post-processor. */
    public NtrlocTelemetryEnvironmentPostProcessor() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> settings = new HashMap<>();
        settings.put("otel.sdk.disabled", false);
        if (!environment.getProperty("graph.telemetry.enabled", Boolean.class, false)) {
            settings.put("otel.traces.exporter", "none");
            settings.put("otel.metrics.exporter", "none");
            settings.put("otel.logs.exporter", "none");
        }
        environment.getPropertySources().addFirst(new MapPropertySource("ntrlocTelemetryGate", settings));
    }
}
