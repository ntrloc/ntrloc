/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation.lang;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * The binary a binary link create attaches: one stored already, by id; or a file the client has yet to upload, which a
 * check counts (toward the binary link's cardinality) but a write refuses.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = IdBinaryReference.class, name = "ID"),
        @JsonSubTypes.Type(value = FileBinaryReference.class, name = "FILE")
})
public sealed interface BinaryReference permits IdBinaryReference, FileBinaryReference {
}
