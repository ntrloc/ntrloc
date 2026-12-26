/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

/**
 * path identifies which part of the request failed, e.g. "items[1].itemTypeName" or
 * "itemLinks[0].firstItem.perspectiveName".
 *
 * @param path which part of the request
 * @param message what's wrong with it
 */
public record ValidationError(String path, String message) {
}
