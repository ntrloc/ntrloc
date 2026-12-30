/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

/**
 * A file the client has chosen but not yet uploaded.
 *
 * @param name the file's name
 */
public record FileBinaryReference(String name) implements BinaryReference {
}
