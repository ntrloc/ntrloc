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
 */
public record CreateBinaryLinkPerspectiveDefinitionMutation(@Nullable UUID itemId, @Nullable String itemRefId, String name,
                                                            String description, Integer minCardinality,
                                                            @Nullable Integer maxCardinality, @Nullable String accepts) {
}
