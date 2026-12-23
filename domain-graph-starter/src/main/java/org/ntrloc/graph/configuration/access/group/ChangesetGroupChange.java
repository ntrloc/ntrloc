/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import java.util.UUID;

/**
 * One group a changeset changes (changeset_group_change). A group the changeset creates has its name and parent and no
 * bases. For a live group, name and parentId are what the changeset sets (null = unchanged), and the bases are
 * live's values when they were set. deletedTouches: for a deleted group, live's changes to it the delete has
 * seen (changeset_group_change.deleted_touches).
 */
public record ChangesetGroupChange(UUID groupId, boolean created, boolean deleted, String name, String baseName, UUID parentId,
                               UUID baseParentId, Integer deletedTouches) {}
