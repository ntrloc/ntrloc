/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.springframework.lang.Nullable;

/**
 * The binary that represents an item visually -- the one it holds through its type's display binary link: its id, mime
 * type, and where to fetch it. The url is the one to use: for an item held in another domain it
 * points through this one (peering), not at /api/binary.
 *
 * @param id the binary's id
 * @param mimeType its mime type
 * @param url where to fetch it
 */
public record DisplayBinary(String id, @Nullable String mimeType, String url) {
}
