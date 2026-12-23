/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

// Implemented by beans that react to items attaching and detaching binaries. Registration is Spring's @EventListener (or
// @TransactionalEventListener) on the implementing method, as with BinaryContentListener.
public interface ItemBinaryLinkListener {

    void onItemBinaryLinkEvent(ItemBinaryLinkEvent event);
}
