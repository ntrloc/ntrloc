/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * Where a binary came from: a person's upload, or something the system made. Set once, when it's stored. A root (made
 * from nothing) is shared by content: storing its bytes again reuses it and keeps its provenance. A binary made from
 * another is always its own (docs/ntrloc-binary-space-plan.md §3.2).
 */
public sealed interface BinaryProvenance {

    /** Uploaded by a person. The user is null only if they've since been removed. */
    record UploadedBy(@Nullable UUID userId) implements BinaryProvenance {}

    /**
     * Made by the system: which tool (and version), the profile and parameters that asked for it, and the binary it
     * was made from, where there is one.
     */
    record MadeBySystem(String tool, @Nullable String version, @Nullable String profile, Map<String, Object> parameters,
                        @Nullable UUID madeFrom) implements BinaryProvenance {

        public MadeBySystem {
            parameters = Map.copyOf(parameters);
        }
    }

    static BinaryProvenance uploadedBy(UUID userId) {
        return new UploadedBy(userId);
    }

    /** Made by the system with this tool, from nothing else: seeded or imported content, say. */
    static BinaryProvenance madeBySystem(String tool) {
        return new MadeBySystem(tool, null, null, Map.of(), null);
    }
}
