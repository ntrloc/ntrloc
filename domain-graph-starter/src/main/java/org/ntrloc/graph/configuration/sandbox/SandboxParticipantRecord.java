/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A non-admin invited into a sandbox.
 *
 * @param userId the user
 * @param displayName their name
 * @param email their email
 * @param addedAt when they were invited
 */
public record SandboxParticipantRecord(UUID userId, String displayName, String email, OffsetDateTime addedAt) {}
