/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.startup;

/**
 * Which system this is and which environment it runs in: spring.application.name and graph.environment, both required.
 * Everything else that names the system is made from them (the cluster name, telemetry's service and environment), so
 * they can't disagree.
 *
 * @param name the system's name, as people know it
 * @param environment where it runs: dev, qa, staging, prod…
 */
public record SystemIdentity(String name, String environment) {

    /**
     * The name nodes of one cluster share: the system's in this environment, so another environment's nodes never join.
     *
     * @return the cluster's name
     */
    public String clusterName() {
        return name + "-" + environment;
    }

    /**
     * The session cookie's name: the cluster's, so every node of it reads the same one, while another system on the
     * same host keeps its own (a browser doesn't tell cookies apart by port).
     *
     * @return the session cookie's name
     */
    public String sessionCookieName() {
        return "SESSION-" + cookieSafe(clusterName());
    }

    /**
     * The CSRF token cookie's name, for the same reason as the session cookie's.
     *
     * @return the CSRF cookie's name
     */
    public String csrfCookieName() {
        return "XSRF-TOKEN-" + cookieSafe(clusterName());
    }

    private static String cookieSafe(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}
