/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * UI mounts: each serves a directory of built UI files at a path, falling back to index.html for client-side routes.
 * The admin UI (at ADMIN_UI_PATH) and the default UI (at UI_PATH, where / redirects) are bundled; a runtime's mount at
 * either path replaces it.
 *
 * @param mounts the mounts declared in configuration; the bundled UIs are added for the paths none of them takes
 */
@ConfigurationProperties(prefix = "graph.ui")
public record UiHostingProperties(List<Mount> mounts) {

    public static final String ADMIN_UI_PATH = "/admin";
    public static final String UI_PATH = "/ui";

    private static final Map<String, String> BUNDLED = Map.of(
            ADMIN_UI_PATH, "classpath:/static/admin/",
            UI_PATH, "classpath:/static/ui/");

    /** Adds the bundled UIs at the paths no declared mount takes. */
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

    /**
     * A directory of built UI files served at a path.
     *
     * @param path the URL prefix this mount is served at (e.g. "/admin")
     * @param location a Spring resource location (classpath:... or file:...) of the directory of files
     */
    public record Mount(String path, String location) {
    }
}
