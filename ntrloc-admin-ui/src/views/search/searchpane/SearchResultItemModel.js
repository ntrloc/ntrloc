/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Plain data shape for one projected search result item -- no I/O.

export function toSearchResultItemModel(rawItem) {
  return {
    itemId: rawItem.itemId,
    itemType: rawItem.itemType,
    displayLabel: rawItem.displayLabel,
    displayBinary: rawItem.displayBinary ?? null,
    properties: rawItem.properties,
    permissions: rawItem.permissions,
  }
}
