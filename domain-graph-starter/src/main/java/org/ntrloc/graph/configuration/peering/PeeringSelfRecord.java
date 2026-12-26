/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import java.time.Instant;

import org.springframework.lang.Nullable;

/**
 * What this domain calls itself to peers, and where they reach it; changedBy: who set them last, by name.
 *
 * @param name what this domain calls itself
 * @param url where peers reach it
 * @param changedAt when they were last set
 * @param changedBy who set them, by name
 */
public record PeeringSelfRecord(String name, String url, Instant changedAt, @Nullable String changedBy) {
}
