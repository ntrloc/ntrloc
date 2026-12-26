/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.lang;

/**
 * The property's value compared with a given one.
 *
 * @param propertyName the property, by name
 * @param operator how they're compared
 * @param value the value, as text
 */
public record PropertyValuePredicate(String propertyName, Operator operator, String value) implements Predicate {}
