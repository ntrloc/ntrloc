/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema;

/** Whether a property must be set, and when it may change. */
public enum PropertyUsage {
    /** May be set or not. */
    OPTIONAL,

    /** Must be set. */
    REQUIRED,

    /**
     * A create must supply it and, once set, it can't be cleared; existing items conform without it, so for conformance
     * it counts as optional.
     */
    REQUIRED_ON_CREATE,

    /** A create can't set it, and an update can't set, change or clear it; its values stay readable. */
    DEPRECATED;

    /**
     * Whether it opens a transition: required on create heads for required, deprecated for removal.
     *
     * @return whether it does
     */
    public boolean transitional() {
        return this == REQUIRED_ON_CREATE || this == DEPRECATED;
    }

    /**
     * Whether a create must supply it.
     *
     * @return whether it must
     */
    public boolean requiredOnCreate() {
        return this == REQUIRED || this == REQUIRED_ON_CREATE;
    }
}
