/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Serves a mount's index.html at its root, which Spring's resource handling refuses: forwards "/admin/" to it, and
 * redirects "/admin" to "/admin/" so relative asset paths resolve.
 */
public class MountWelcomePageFilter extends OncePerRequestFilter {

    private final UiHostingProperties properties;

    /**
     * Creates the filter.
     *
     * @param properties the mounts whose roots it serves
     */
    public MountWelcomePageFilter(UiHostingProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();

        for (UiHostingProperties.Mount mount : properties.mounts()) {
            String mountPath = mount.path().endsWith("/") ? mount.path().substring(0, mount.path().length() - 1) : mount.path();

            if (path.equals(mountPath)) {
                response.sendRedirect(mountPath + "/");
                return;
            }

            if (path.equals(mountPath + "/")) {
                request.getRequestDispatcher(mountPath + "/index.html").forward(request, response);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
