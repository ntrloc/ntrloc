/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

/**
 * Settling an override (a role, category or pipeline the changeset changes) against live: KEEP the changeset's change,
 * rebased on live now; USE_LIVE, dropping it for live's; or ABANDON it.
 */
public enum OverrideResolution { KEEP, USE_LIVE, ABANDON }
