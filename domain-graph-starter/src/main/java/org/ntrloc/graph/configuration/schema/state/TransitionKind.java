/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.state;

/**
 * What opened a transition (docs/ntrloc-schema-evolution-plan.md steps 3.4, 4.5), and so what it heads for: a property
 * required on create (for required) or deprecated (for removal); a perspective's minimum on create or maximum going
 * forward (for every item).
 */
public enum TransitionKind {
    REQUIRED_ON_CREATE,
    DEPRECATED,
    MINIMUM_ON_CREATE,
    MAXIMUM_GOING_FORWARD
}
