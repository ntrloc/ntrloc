/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.UUID;

/**
 * Step to a link itself, to read its own properties (as opposed to StepToItem, which steps past the link to the item on
 * the other end). {@code each} marks whether a to-many link is iterated (correlated per instance via a CountedPredicate) or
 * flattened.
 *
 * @param linkPerspectiveId the perspective
 * @param each whether a to-many link is iterated, rather than flattened
 * @param next what to read from there
 */
public record StepToLink(UUID linkPerspectiveId, boolean each, Context next) implements Context {
}
