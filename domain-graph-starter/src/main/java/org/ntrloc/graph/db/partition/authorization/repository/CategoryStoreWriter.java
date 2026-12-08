package org.ntrloc.graph.db.partition.authorization.repository;

import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader.CategoryRecord;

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
