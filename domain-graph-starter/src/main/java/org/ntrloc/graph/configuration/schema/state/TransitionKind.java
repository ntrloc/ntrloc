/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.state;

/** What opened a transition, and so what it heads for. */
public enum TransitionKind {
    /** A property required on create, heading for required. */
    REQUIRED_ON_CREATE,

    /** A deprecated property, heading for removal. */
    DEPRECATED,

    /** A perspective's minimum on create, heading for every item. */
    MINIMUM_ON_CREATE,

    /** A perspective's maximum going forward, heading for every item. */
    MAXIMUM_GOING_FORWARD
}
