package org.ntrloc.graph.configuration.access.category;

import java.util.UUID;

/** Writing a changeset's category overrides: only ChangesetCategoryService. */
public interface ChangesetCategoryStoreWriter extends ChangesetCategoryStoreReader {

    void putCategory(UUID changesetId, CategoryOverride override);

    void removeCategory(UUID changesetId, UUID categoryId);
}
