/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * kind is "NORMAL", "START", or "END". START/END are the pseudostates every machine owns; the editor renders them by
 * kind, not by their sentinel name.
 *
 * @param id the state
 * @param name its name
 * @param description its description
 * @param kind NORMAL, START or END
 * @param entryProcessId the process run on entering it
 * @param exitProcessId the process run on leaving it
 * @param transitions the transitions leaving it
 */
public record AdminStateView(UUID id, String name, @Nullable String description, String kind,
                             @Nullable String entryProcessId, @Nullable String exitProcessId,
                             List<AdminTransitionView> transitions) {
}
