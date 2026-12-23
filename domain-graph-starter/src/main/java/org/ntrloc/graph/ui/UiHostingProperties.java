/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// Multi-mount static UI hosting: each mount serves a directory of precompiled/static UI assets
// (an Angular/React/etc. build output, or hand-written HTML/JS) at a configurable path prefix,
// with an index.html fallback for client-side routing. General-purpose -- any domain runtime can
// register as many mounts as it needs, each independently configured.
//
// Two UIs are bundled in this starter's jar and mounted by default: the admin UI (ntrloc-admin-ui) at ADMIN_UI_PATH,
// and the default UI for a domain's users (ntrloc-default-ui) at UI_PATH, where / redirects (RootRedirectController).
// A mount a runtime declares at either path replaces the bundled one: a domain with a UI of its own mounts it at /ui.
@ConfigurationProperties(prefix = "graph.ui")
public record UiHostingProperties(List<Mount> mounts) {

    public static final String ADMIN_UI_PATH = "/admin";
    public static final String UI_PATH = "/ui";

    private static final Map<String, String> BUNDLED = Map.of(
            ADMIN_UI_PATH, "classpath:/static/admin/",
            UI_PATH, "classpath:/static/ui/");

    public UiHostingProperties {
        List<Mount> declared = mounts == null ? List.of() : mounts;
        List<Mount> withBundled = new ArrayList<>(declared);
        BUNDLED.forEach((path, location) -> {
            if (declared.stream().noneMatch(m -> normalize(m.path()).equals(path))) withBundled.add(new Mount(path, location));
        });
        mounts = List.copyOf(withBundled);
    }

    private static String normalize(String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    // path is the URL prefix this mount is served at (e.g. "/admin"). location is a Spring
    // resource location (classpath:... or file:...) pointing at the directory of assets.
    public record Mount(String path, String location) {
    }
}
