/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import java.util.UUID;

/** One membership a changeset changes: whether the user is in the group in the changeset, and in live when it was set. */
public record ChangesetMembershipChange(UUID userId, UUID groupId, boolean member, boolean baseMember) {}
