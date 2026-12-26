/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The core admin UI fetches this once at boot, before rendering its own routes, and merges each entry's nav item +
 * route into its own -- see AdminUiExtensionScanner's own comment for how these are discovered. Serves the list of
 * discovered admin UI extensions.
 */
@RestController
@RequestMapping("/api/admin/ui-extensions")
public class AdminUiExtensionController {

    private final AdminUiExtensionScanner scanner;

    /**
     * Creates the controller.
     *
     * @param scanner finds the extensions on the classpath
     */
    public AdminUiExtensionController(AdminUiExtensionScanner scanner) {
        this.scanner = scanner;
    }

    @GetMapping
    List<AdminUiExtensionDescriptor> listExtensions() {
        return scanner.extensions();
    }
}
