/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

import java.util.UUID;

/**
 * Steps into a property's value as a context.
 *
 * @param propertyId the property
 * @param each whether a value with several elements is iterated, rather than flattened
 * @param next what to read from there
 */
public record StepToProperty(UUID propertyId, boolean each, Context next) implements Context {
}
