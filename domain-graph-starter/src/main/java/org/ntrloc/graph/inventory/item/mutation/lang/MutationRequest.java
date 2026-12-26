/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.List;

/**
 * Changes to make. commit (default true): false prepares the transaction durably and returns its id, for the commit
 * endpoint to finish. binaryLinks: item-binary link changes, after the items they may refer to.
 */
public record MutationRequest(@Nullable List<ItemMutation> items, @Nullable List<ItemLinkMutation> itemLinks,
                              @Nullable List<BinaryLinkMutation> binaryLinks, @Nullable Boolean commit) {

    public MutationRequest(@Nullable List<ItemMutation> items, @Nullable List<ItemLinkMutation> itemLinks, @Nullable Boolean commit) {
        this(items, itemLinks, null, commit);
    }

    public MutationRequest(@Nullable List<ItemMutation> items, @Nullable List<ItemLinkMutation> itemLinks) {
        this(items, itemLinks, null, null);
    }
}
