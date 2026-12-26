/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import java.util.UUID;

/** Writing a changeset's category overrides: only ChangesetCategoryService. */
public interface ChangesetCategoryStoreWriter extends ChangesetCategoryStoreReader {

    /**
     * Stores a changeset's override of a category, replacing any before it.
     *
     * @param changesetId the changeset
     * @param override the override
     */
    void putCategory(UUID changesetId, CategoryOverride override);

    /**
     * Removes a changeset's override of a category.
     *
     * @param changesetId the changeset
     * @param categoryId the category
     */
    void removeCategory(UUID changesetId, UUID categoryId);
}
