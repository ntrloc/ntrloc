/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * A committed item–binary link: the item holding the binary, through which perspective, and the link's properties by id.
 *
 * @param linkId the link
 * @param linkTypeId its type
 * @param perspectiveId the perspective the item holds the binary through
 * @param itemId the item
 * @param binaryId the binary
 * @param properties the link's properties, by property id
 * @param createdDate when it was made
 * @param createdBy who made it
 */
public record BinaryLinkRegisterRecord(UUID linkId, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId,
                                       Map<UUID, Object> properties, OffsetDateTime createdDate, UUID createdBy) {
}
