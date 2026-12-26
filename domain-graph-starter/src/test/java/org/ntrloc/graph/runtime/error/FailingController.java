/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// Fixtures for ErrorPagesIntegrationTest: endpoints that fail the ways the app can.
@RestController
class FailingController {

    static final String SECRET = "select * from security_local_credentials";

    @GetMapping("/api/test-fixture/failing")
    String fail() {
        throw new IllegalStateException("Broke while running " + SECRET);
    }

    /** The app's own refusal, in its own words. */
    @GetMapping("/api/test-fixture/refusing")
    String refuse() {
        throw new IllegalArgumentException("Pick a colour first");
    }

    /** A library's refusal (here the JDK's), whose words are its own: a bug in how the app called it. */
    @GetMapping("/api/test-fixture/library-refusing")
    String libraryRefuses() {
        return java.util.UUID.fromString(SECRET).toString();
    }
}
