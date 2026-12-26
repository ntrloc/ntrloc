/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.changelog.ChangeEntries;

/**
 * A live change a changeset is told about until it acknowledges it: the latest change to one element since the
 * changeset started, or since it was last acknowledged, and how many there were.
 *
 * @param latest the latest change
 * @param changes how many there were
 */
public record LiveChange(ChangeEntries.Entry latest, int changes) {}
