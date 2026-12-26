/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The domain's display name, for the UIs' headers: they're static assets, so they ask for it (LoginController, which is
 * server-rendered, puts it in directly). Any signed-in user may.
 */
@RestController
@RequestMapping("/api/branding")
public class BrandingController {

    /**
     * The domain's display name, as the UIs read it.
     *
     * @param displayName the name shown in the UIs' headers
     */
    public record BrandingView(String displayName) {}

    private final BrandingProperties properties;

    /**
     * Creates the controller.
     *
     * @param properties holds the display name
     */
    public BrandingController(BrandingProperties properties) {
        this.properties = properties;
    }

    @GetMapping
    BrandingView branding() {
        return new BrandingView(properties.displayName());
    }
}
