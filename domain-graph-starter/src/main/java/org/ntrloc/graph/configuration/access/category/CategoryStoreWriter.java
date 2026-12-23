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
    /** A new category, with the id given (as a changeset made it), or a new one when null. */
    CategoryRecord createCategory(@org.springframework.lang.Nullable UUID id, String name, String description, String scopeKind, UUID scopeId);

    default CategoryRecord createCategory(String name, String description, String scopeKind, UUID scopeId) {
        return createCategory(null, name, description, scopeKind, scopeId);
    }
    Optional<CategoryRecord> updateCategory(UUID id, String name, String description);
    void deleteCategory(UUID id);
}
