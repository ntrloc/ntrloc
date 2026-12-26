/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * A binary type as registered: its own facts only. What it has through supertypes and traits, {@link BinarySchema} answers.
 *
 * @param id its id
 * @param name its name
 * @param description its description
 * @param supertypeId its supertype
 * @param isAbstract whether it's abstract
 * @param traitIds its own traits
 * @param mimeTypes the mime types it claims
 */
public record BinaryType(UUID id, String name, @Nullable String description, @Nullable UUID supertypeId,
                         boolean isAbstract, List<UUID> traitIds, List<String> mimeTypes) {

    /** Copies the lists. */
    public BinaryType {
        traitIds = List.copyOf(traitIds);
        mimeTypes = List.copyOf(mimeTypes);
    }
}
