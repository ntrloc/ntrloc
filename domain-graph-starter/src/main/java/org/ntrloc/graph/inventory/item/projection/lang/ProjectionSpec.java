/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

public sealed interface ProjectionSpec permits ItemProjectionSpec, CollectionProjectionSpec {

    String itemTypeName();

    @Nullable Map<String, LinkProjectionSpec> links();

    /** The top-level item's properties to return, by dot-path; null for all. Linked items return all of theirs. */
    @Nullable List<String> properties();

    /**
     * Whether to work out permissions and states, for every item in the response; off by default, as both cost work.
     */
    @Nullable Boolean includePermissions();

    @Nullable Boolean includeStates();
    /**
     * True: every projected item, at the top or reached through links, carries its displayBinary
     * (SetDisplayBinaryMutation), even when properties() leaves its property out. Anything else (null included): none
     * is worked out at all, so a projection that doesn't show images doesn't pay for them.
     */
    @Nullable Boolean includeDisplayBinary();
}
