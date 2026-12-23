/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import java.util.List;

/**
 * What the caller may create (GET /api/schema/create; docs/ntrloc-schema-evolution-plan.md step 5.4, decision 41): the
 * item types they may create, and what they may set and link when creating, as the latest revisions define it -- by
 * name, with no transitional settings (to a creator, a rule that applies to new items is simply the rule).
 */
public record CreateSchemaView(List<CreateItemTypeView> items, long schemaRevision) {
}
