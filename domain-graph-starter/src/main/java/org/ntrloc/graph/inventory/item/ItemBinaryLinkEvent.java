/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.util.UUID;

/**
 * An item came to hold a binary through one of its binary links, or stopped holding it: detached, or the item deleted.
 * Published as a local change commits, inside the committing transaction, so a listener that writes (starts a process)
 * commits or rolls back with the change; a listener that should only see committed changes uses
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)}. Never for a change that's only staged or previewed. A link's
 * property changes aren't published.
 */
public sealed interface ItemBinaryLinkEvent {

    UUID itemId();

    UUID itemTypeId();

    UUID perspectiveId();

    UUID linkId();

    UUID binaryId();

    record Created(UUID itemId, UUID itemTypeId, UUID perspectiveId, UUID linkId, UUID binaryId) implements ItemBinaryLinkEvent {}

    record Deleted(UUID itemId, UUID itemTypeId, UUID perspectiveId, UUID linkId, UUID binaryId) implements ItemBinaryLinkEvent {}
}
