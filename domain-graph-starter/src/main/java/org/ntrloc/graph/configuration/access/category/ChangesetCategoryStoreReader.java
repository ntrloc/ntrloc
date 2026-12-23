/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/** Reading a changeset's category overrides (table changeset_category). */
public interface ChangesetCategoryStoreReader {

    /**
     * A category as the changeset has it: made by it (created), deleted by it (category null), or changed.
     * basePosition: the live changelog's position it was made against (or last reconciled with).
     */
    record CategoryOverride(UUID categoryId, boolean created, boolean deleted, @Nullable CategoryRecord category, long basePosition) {}

    List<CategoryOverride> categoryOverrides(UUID changesetId);
}
