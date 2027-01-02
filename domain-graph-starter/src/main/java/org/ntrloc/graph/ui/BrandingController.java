/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.ntrloc.graph.runtime.startup.SystemIdentity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Which system this is and which environment, for the UIs' headers, and the name of its CSRF cookie: they're static
 * assets, so they ask for it
 * (LoginController, which is server-rendered, puts it in directly). Any signed-in user may.
 */
@RestController
@RequestMapping("/api/branding")
public class BrandingController {

    /**
     * The system, as the UIs read it.
     *
     * @param name the system's name
     * @param environment the environment it runs in
     * @param csrfCookie the cookie holding the CSRF token, which every write sends back as X-XSRF-TOKEN
     */
    public record BrandingView(String name, String environment, String csrfCookie) {}

    private final SystemIdentity identity;

    /**
     * Creates the controller.
     *
     * @param identity the system's identity
     */
    public BrandingController(SystemIdentity identity) {
        this.identity = identity;
    }

    @GetMapping
    BrandingView branding() {
        return new BrandingView(identity.name(), identity.environment(), identity.csrfCookieName());
    }
}
