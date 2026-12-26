/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Categories as a changeset has them: the shapes of /api/admin/categories, at /api/changesets/{changesetId}/categories,
 * admins only (ChangesetScope). Each category is one element: read with its version, and saved or deleted sending that
 * version back in the data; if it has changed in the changeset since, the change is refused (409).
 */
@RestController
@RequestMapping({"/api/changesets/{changesetId}/categories", "/api/sandbox/{sandboxId}/changeset/categories"})
public class ChangesetCategoryAdminController {

    /**
     * A category, with its version.
     *
     * @param id the category
     * @param name its name
     * @param description its description
     * @param scopeKind what it scopes: an item type or a trait
     * @param scopeId the item type or trait
     * @param version its version
     */
    public record CategoryView(UUID id, String name, String description, String scopeKind, UUID scopeId, String version) {}

    /**
     * A category to make.
     *
     * @param name its name
     * @param description its description
     * @param scopeKind what it scopes: an item type or a trait
     * @param scopeId the item type or trait
     */
    public record CreateBody(String name, String description, String scopeKind, UUID scopeId) {}

    /**
     * A category to save.
     *
     * @param name its name
     * @param description its description
     * @param version the version it was read at
     */
    public record SaveBody(String name, String description, String version) {}

    /**
     * A category to delete.
     *
     * @param version the version it was read at
     */
    public record DeleteBody(String version) {}

    private final ChangesetCategoryService categories;

    /**
     * Creates the controller.
     *
     * @param categories names categories
     */
    public ChangesetCategoryAdminController(ChangesetCategoryService categories) {
        this.categories = categories;
    }

    @GetMapping
    List<CategoryView> list(ChangesetScope scope) {
        return categories.categories(scope.changesetId()).categories().stream()
                .map(c -> view(categories.category(scope.changesetId(), c.id()).orElseThrow())).toList();
    }

    @GetMapping("/{categoryId}")
    CategoryView get(ChangesetScope scope, @PathVariable UUID categoryId) {
        return categories.category(scope.changesetId(), categoryId).map(ChangesetCategoryAdminController::view).orElseThrow(this::notFound);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CategoryView create(ChangesetScope scope, @RequestBody CreateBody body) {
        return view(categories.create(scope, body.name(), body.description(), body.scopeKind(), body.scopeId()));
    }

    @PutMapping("/{categoryId}")
    CategoryView save(ChangesetScope scope, @PathVariable UUID categoryId, @RequestBody SaveBody body) {
        requireVersion(body.version());
        return categories.save(scope, categoryId, body.name(), body.description(), body.version())
                .map(ChangesetCategoryAdminController::view).orElseThrow(this::notFound);
    }

    @DeleteMapping("/{categoryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(ChangesetScope scope, @PathVariable UUID categoryId, @RequestBody DeleteBody body) {
        requireVersion(body.version());
        categories.delete(scope, categoryId, body.version()).orElseThrow(this::notFound);
    }

    private static CategoryView view(ChangesetCategoryService.VersionedCategory v) {
        var c = v.category();
        return new CategoryView(c.id(), c.name(), c.description(), c.scopeKind(), c.scopeId(), v.version());
    }

    private static void requireVersion(String version) {
        if (version == null || version.isBlank()) throw new IllegalArgumentException("version is required: the category's, as it was read");
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no such category");
    }
}
