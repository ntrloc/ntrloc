/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.ui;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The root is no page of its own: it's the UI at /ui, the bundled default UI or a runtime's own (UiHostingProperties).
 */
@RestController
public class RootRedirectController {

    /** Creates the controller. */
    public RootRedirectController() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @GetMapping("/")
    ResponseEntity<Void> root() {
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, UiHostingProperties.UI_PATH + "/").build();
    }
}
