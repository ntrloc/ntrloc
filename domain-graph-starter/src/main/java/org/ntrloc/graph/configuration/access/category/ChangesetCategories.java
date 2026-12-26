/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.access.category.ChangesetCategoryStoreReader.CategoryOverride;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Categories as a changeset has them: live's now, with its overrides applied. {@code changed} says how each category it
 * touches differs from live (CREATED, UPDATED, DELETED); a deleted one isn't among {@code categories}.
 *
 * @param categories names categories
 * @param changed how each category it touches differs from live, by id
 */
public record ChangesetCategories(List<CategoryRecord> categories, Map<UUID, String> changed) {

    /**
     * Live's categories with the changeset's overrides applied.
     *
     * @param live live's categories
     * @param overrides the changeset's overrides
     * @return the categories
     */
    public static ChangesetCategories of(List<CategoryRecord> live, List<CategoryOverride> overrides) {
        Map<UUID, CategoryRecord> categories = new LinkedHashMap<>();
        live.forEach(c -> categories.put(c.id(), c));
        Map<UUID, String> changed = new HashMap<>();
        for (CategoryOverride o : overrides) {
            if (o.deleted()) {
                if (categories.remove(o.categoryId()) != null) changed.put(o.categoryId(), "DELETED");
            } else {
                changed.put(o.categoryId(), o.created() ? "CREATED" : "UPDATED");
                categories.put(o.categoryId(), o.category());
            }
        }
        return new ChangesetCategories(List.copyOf(categories.values()), Map.copyOf(changed));
    }

    /**
     * A category.
     *
     * @param categoryId the category
     * @return the category, or empty
     */
    public Optional<CategoryRecord> find(UUID categoryId) {
        return categories.stream().filter(c -> c.id().equals(categoryId)).findFirst();
    }

    /**
     * Every category's id.
     *
     * @return the ids
     */
    public List<UUID> ids() {
        return categories.stream().map(CategoryRecord::id).toList();
    }

    /**
     * Names by id, for these categories.
     *
     * @return the names
     */
    public Map<UUID, String> names() {
        Map<UUID, String> names = new HashMap<>();
        categories.forEach(c -> names.put(c.id(), c.name()));
        return names;
    }
}
