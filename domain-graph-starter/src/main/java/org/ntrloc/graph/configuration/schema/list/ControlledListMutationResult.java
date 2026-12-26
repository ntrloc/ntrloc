/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.list;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * One entry per CreateControlledListMutation a batch actually processed -- refId is null unless that create supplied
 * one (mirrors ItemMutationResult's own "refId is the caller's only way to learn the real id assigned to a refId-tagged
 * create").
 *
 * @param refId the create's refId, if it gave one
 * @param listId the new list
 */
public record ControlledListMutationResult(@Nullable String refId, UUID listId) {
}
