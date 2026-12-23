/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import java.util.UUID;

// Published by BinaryStore whenever a register_binary row is genuinely inserted for
// the first time -- never on a dedup hit (two uploads of identical bytes only ever publish this
// once, since Postgres's row lock during the upsert only lets one of them observe the fresh insert).
// Deliberately bound to the content, not to any item that later references it: extraction is a fact
// about the bytes, computed once per sha256/md5/length regardless of how many items point at them.
public sealed interface BinaryContentEvent {

    UUID binaryContentId();

    record Created(UUID binaryContentId) implements BinaryContentEvent {}

    // Published when an upload matches content that is already stored but has no extracted metadata yet: its bytes came
    // in before this runtime had a media processor, or its extraction failed. Without it, uploading the same file again
    // could never get it extracted, since Created fires only once per content.
    record Reused(UUID binaryContentId) implements BinaryContentEvent {}
}
