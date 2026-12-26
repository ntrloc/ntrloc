/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/** What to project, and how much of it: shared by single-item and collection projections. */
public sealed interface ProjectionSpec permits ItemProjectionSpec, CollectionProjectionSpec {

    /**
     * The item type, by name.
     *
     * @return the name
     */
    String itemTypeName();

    /**
     * The links to follow: null for every direct link, one hop; otherwise only those named.
     *
     * @return the links
     */
    @Nullable Map<String, LinkProjectionSpec> links();

    /**
     * The top-level item's properties to return, by dot-path; null for all. Linked items return all of theirs.
     *
     * @return the properties
     */
    @Nullable List<String> properties();

    /**
     * Whether to work out permissions, for every item in the response; off by default, as it costs work.
     *
     * @return whether to
     */
    @Nullable Boolean includePermissions();

    /**
     * Whether to work out states, for every item in the response; off by default, as it costs work.
     *
     * @return whether to
     */
    @Nullable Boolean includeStates();

    /**
     * True: every projected item, at the top or reached through links, carries its displayBinary
     * (SetDisplayBinaryMutation), even when properties() leaves its property out. Anything else (null included): none
     * is worked out at all, so a projection that doesn't show images doesn't pay for them.
     *
     * @return whether to
     */
    @Nullable Boolean includeDisplayBinary();
}
