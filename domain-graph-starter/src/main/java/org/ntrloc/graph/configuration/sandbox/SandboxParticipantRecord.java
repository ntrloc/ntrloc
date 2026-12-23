/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A non-admin invited into a sandbox. */
public record SandboxParticipantRecord(UUID userId, String displayName, String email, OffsetDateTime addedAt) {}
