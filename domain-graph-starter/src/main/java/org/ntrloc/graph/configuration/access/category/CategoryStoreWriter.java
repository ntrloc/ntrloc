/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;

import java.util.Optional;
import java.util.UUID;

/** Writing the Category Store: category definitions. See CategoryStore. */
public interface CategoryStoreWriter {
    /**
     * A new category, with the id given (as a changeset made it), or a new one when null.
     *
     * @param id its id; null for a new one
     * @param name its name
     * @param description its description
     * @param scopeKind what it scopes: an item type or a trait
     * @param scopeId the item type or trait
     * @return the category
     */
    CategoryRecord createCategory(@org.springframework.lang.Nullable UUID id, String name, String description, String scopeKind, UUID scopeId);

    /**
     * A new category, with a new id.
     *
     * @param name its name
     * @param description its description
     * @param scopeKind what it scopes: an item type or a trait
     * @param scopeId the item type or trait
     * @return the category
     */
    default CategoryRecord createCategory(String name, String description, String scopeKind, UUID scopeId) {
        return createCategory(null, name, description, scopeKind, scopeId);
    }
    /**
     * Renames a category, or changes its description.
     *
     * @param id the category
     * @param name its name
     * @param description its description
     * @return the category, or empty if it is gone
     */
    Optional<CategoryRecord> updateCategory(UUID id, String name, String description);
    /**
     * Deletes a category.
     *
     * @param id the category
     */
    void deleteCategory(UUID id);
}
