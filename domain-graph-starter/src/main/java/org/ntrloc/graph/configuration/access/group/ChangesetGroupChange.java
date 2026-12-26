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
 *
 * @param groupId the group
 * @param created whether the changeset makes it
 * @param deleted whether the changeset removes it
 * @param name what the changeset names it; null for unchanged
 * @param baseName live's name when the changeset set it
 * @param parentId where the changeset puts it; null for unchanged
 * @param baseParentId live's parent when the changeset set it
 * @param deletedTouches for a deleted group, live's changes to it the delete has seen
 */
public record ChangesetGroupChange(UUID groupId, boolean created, boolean deleted, String name, String baseName, UUID parentId,
                               UUID baseParentId, Integer deletedTouches) {}
