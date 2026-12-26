/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import java.util.List;

/**
 * What the caller may create: the item types they may create, and what they may set and link when creating, as the
 * latest revisions define it -- by name, with no transitional settings (to a creator, a rule that applies to new items
 * is simply the rule).
 *
 * @param items the item types
 * @param schemaRevision the schema revision it's of
 */
public record CreateSchemaView(List<CreateItemTypeView> items, long schemaRevision) {
}
