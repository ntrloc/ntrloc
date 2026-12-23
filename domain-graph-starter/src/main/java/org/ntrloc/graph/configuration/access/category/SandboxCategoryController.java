/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.sandbox.SandboxScope;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// How far a sandbox has got working out its own categories (docs/ntrloc-changesets-plan.md step 5.7), for anyone in it.
@RestController
public class SandboxCategoryController {

    private final SandboxCategories categories;

    public SandboxCategoryController(SandboxCategories categories) {
        this.categories = categories;
    }

    @GetMapping("/api/sandbox/{sandboxId}/categories/status")
    SandboxCategories.Status status(SandboxScope scope) {
        return categories.status(scope);
    }
}
