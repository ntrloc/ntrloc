/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Reading the Category Store: category definitions. Anything may read it. See CategoryStore. */
public interface CategoryStoreReader {

    record CategoryRecord(UUID id, String name, String description, String scopeKind, UUID scopeId) {}


    List<CategoryRecord> getAllCategories();

    /** Each category's name, for the given ids; unknown ids are absent. */
    Map<UUID, String> getCategoryNames(Set<UUID> categoryIds);

}
