/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.mutation;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * The item end of a new item–binary link type, on an existing item type or trait (itemId) or one created earlier in the
 * same batch (itemRefId); exactly one is given. accepts names the binary type or trait the link takes; absent, it takes any.
 *
 * @param itemId the item type or trait it is on, if it exists already
 * @param itemRefId instead of itemId: the refId of one created earlier in the batch
 * @param name its name
 * @param description its description
 * @param minCardinality how many binaries an item must hold through it
 * @param maxCardinality how many it may hold; null for any number
 * @param accepts the binary type or trait it takes, by name; absent for any
 */
public record CreateBinaryLinkPerspectiveDefinitionMutation(@Nullable UUID itemId, @Nullable String itemRefId, String name,
                                                            String description, Integer minCardinality,
                                                            @Nullable Integer maxCardinality, @Nullable String accepts) {
}
