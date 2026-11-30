package org.ntrloc.graph.db.partition.authorization.repository;

import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader.CategoryRow;

import java.util.Optional;
import java.util.UUID;

/** Writing the Category Store: category definitions. See CategoryStore. */
public interface CategoryStoreWriter {
    CategoryRow createCategory(String name, String description, String scopeKind, UUID scopeId);
    Optional<CategoryRow> updateCategory(UUID id, String name, String description);
    void deleteCategory(UUID id);
}
