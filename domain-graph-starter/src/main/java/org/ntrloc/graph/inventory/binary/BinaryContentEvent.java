/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.util.UUID;

/**
 * Published when content is first stored, never for a duplicate upload: extraction is about the bytes, done once
 * whichever items hold them.
 */
public sealed interface BinaryContentEvent {

    /**
     * The content the event is about.
     *
     * @return the content's id
     */
    UUID binaryContentId();

    /**
     * Published when content is first stored.
     *
     * @param binaryContentId the content's id
     */
    record Created(UUID binaryContentId) implements BinaryContentEvent {}

    /**
     * Published when an upload matches content that is already stored but has no extracted metadata yet: its bytes came
     * in before this runtime had a media processor, or its extraction failed. Without it, uploading the same file again
     * could never get it extracted, since Created fires only once per content.
     *
     * @param binaryContentId the content's id
     */
    record Reused(UUID binaryContentId) implements BinaryContentEvent {}
}
