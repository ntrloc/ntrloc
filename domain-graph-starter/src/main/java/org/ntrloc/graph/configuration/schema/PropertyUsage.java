/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

/**
 * REQUIRED_ON_CREATE (docs/ntrloc-schema-evolution-plan.md step 3.1): a create must supply it and, once set, it
 * can't be cleared; existing items conform without it, so for conformance it counts as optional. DEPRECATED (step
 * 3.2): a create can't set it, and an update can't set, change or clear it; its values stay readable.
 */
public enum PropertyUsage {
    OPTIONAL,
    REQUIRED,
    REQUIRED_ON_CREATE,
    DEPRECATED;

    /** Whether it opens a transition (step 3.4): required on create heads for required, deprecated for removal. */
    public boolean transitional() {
        return this == REQUIRED_ON_CREATE || this == DEPRECATED;
    }

    /** Whether a create must supply it. */
    public boolean requiredOnCreate() {
        return this == REQUIRED || this == REQUIRED_ON_CREATE;
    }
}
