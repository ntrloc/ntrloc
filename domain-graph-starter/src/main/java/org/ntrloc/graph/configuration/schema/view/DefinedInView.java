/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view;

/**
 * Where an inherited property, group or link comes from.
 *
 * @param entityType what it is: a trait or a supertype
 * @param entityName its name
 */
public record DefinedInView(String entityType, String entityName) {}
