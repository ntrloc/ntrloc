/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.user;

import java.util.List;

/**
 * What may appear on what the caller can read (GET /api/schema/projection): only the item types, properties and links their roles let them read, by name -- no ids,
 * nor how the schema is put together. A property's cardinality is the widest any revision in use gives it; a
 * deprecated property is here while some item still holds it. Every consumer gets the same, however it reads.
 * schemaRevision: the schema revision it's at.
 *
 * @param items the item types
 * @param binaryTypes the binary types, which the item types' binary links take
 * @param schemaRevision the schema revision it's of
 */
public record ProjectionSchemaView(List<ProjectionItemTypeView> items, List<ProjectionBinaryTypeView> binaryTypes, long schemaRevision) {
}
