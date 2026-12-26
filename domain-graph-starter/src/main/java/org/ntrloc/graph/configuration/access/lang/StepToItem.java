/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.UUID;

/**
 * To the item at a link's other end, from the link or straight from an item. each: a to-many link is iterated, not
 * flattened.
 *
 * @param linkPerspectiveId the perspective
 * @param each whether a to-many link is iterated, rather than flattened
 * @param next what to read from there
 */
public record StepToItem(UUID linkPerspectiveId, boolean each, Context next) implements Context {
}
