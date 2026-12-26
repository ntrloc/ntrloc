/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary.projection;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * A link followed from a binary: its properties, by name, and the binary at its other end.
 *
 * @param linkId the link
 * @param properties its properties, by name
 * @param createdAt when it was made
 * @param binary the binary at its other end
 */
public record ProjectedBinaryBinaryLink(UUID linkId, Map<String, Object> properties, Instant createdAt, ProjectedBinary binary) {}
