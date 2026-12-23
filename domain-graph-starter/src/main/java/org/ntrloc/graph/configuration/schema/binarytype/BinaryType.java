/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/** A binary type as registered: its own facts only. What it has through supertypes and traits, {@link BinarySchema} answers. */
public record BinaryType(UUID id, String name, @Nullable String description, @Nullable UUID supertypeId,
                         boolean isAbstract, List<UUID> traitIds, List<String> mimeTypes) {

    public BinaryType {
        traitIds = List.copyOf(traitIds);
        mimeTypes = List.copyOf(mimeTypes);
    }
}
