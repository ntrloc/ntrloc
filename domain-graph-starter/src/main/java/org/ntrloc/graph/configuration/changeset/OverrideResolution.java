/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

/** Settling an override (a role, category or pipeline the changeset changes) against live. */
public enum OverrideResolution {
    /** Keep the changeset's change, rebased on live now. */
    KEEP,

    /** Drop it for live's. */
    USE_LIVE,

    /** Abandon it. */
    ABANDON
}
