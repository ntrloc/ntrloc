/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

/**
 * Removes an item–binary link.
 *
 * @param linkId the link
 */
public record BinaryLinkDeleteMutation(UUID linkId) implements BinaryLinkMutation {
}
