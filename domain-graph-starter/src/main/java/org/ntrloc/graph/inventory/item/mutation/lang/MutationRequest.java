/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import org.springframework.lang.Nullable;

import java.util.List;

// commit defaults to true (null treated as true, see MutationRequestProcessor.process) --
// preserves existing behavior for every caller built before this field existed. commit=false
// prepares the transaction (durably, in its own database transaction -- see
// LedgerRegisterCoordinatorImpl's REQUIRES_NEW) and returns its id without confirming it; a later
// call to the commit endpoint with that transactionId finishes it.
// binaryLinks: item–binary link changes (docs/ntrloc-binary-space-plan.md §5.3), after the items they may refer to.
public record MutationRequest(@Nullable List<ItemMutation> items, @Nullable List<ItemLinkMutation> itemLinks,
                              @Nullable List<BinaryLinkMutation> binaryLinks, @Nullable Boolean commit) {

    public MutationRequest(@Nullable List<ItemMutation> items, @Nullable List<ItemLinkMutation> itemLinks, @Nullable Boolean commit) {
        this(items, itemLinks, null, commit);
    }

    public MutationRequest(@Nullable List<ItemMutation> items, @Nullable List<ItemLinkMutation> itemLinks) {
        this(items, itemLinks, null, null);
    }
}
