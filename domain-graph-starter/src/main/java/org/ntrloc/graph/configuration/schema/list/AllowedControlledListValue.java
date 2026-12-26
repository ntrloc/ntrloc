/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.list;

/**
 * A value of a controlled list, with its label.
 *
 * @param value the value
 * @param label its label; null when the list has none
 */
public record AllowedControlledListValue(Object value, String label) {}
