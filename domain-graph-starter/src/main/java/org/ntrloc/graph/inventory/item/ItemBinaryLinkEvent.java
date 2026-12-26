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

    /**
     * The item.
     *
     * @return its id
     */
    UUID itemId();

    /**
     * The item's type.
     *
     * @return its id
     */
    UUID itemTypeId();

    /**
     * The binary link perspective.
     *
     * @return its id
     */
    UUID perspectiveId();

    /**
     * The link.
     *
     * @return its id
     */
    UUID linkId();

    /**
     * The binary.
     *
     * @return its id
     */
    UUID binaryId();

    /**
     * An item attached a binary.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @param perspectiveId the binary link perspective
     * @param linkId the link
     * @param binaryId the binary
     */
    record Created(UUID itemId, UUID itemTypeId, UUID perspectiveId, UUID linkId, UUID binaryId) implements ItemBinaryLinkEvent {}

    /**
     * An item detached a binary.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @param perspectiveId the binary link perspective
     * @param linkId the link
     * @param binaryId the binary
     */
    record Deleted(UUID itemId, UUID itemTypeId, UUID perspectiveId, UUID linkId, UUID binaryId) implements ItemBinaryLinkEvent {}
}
