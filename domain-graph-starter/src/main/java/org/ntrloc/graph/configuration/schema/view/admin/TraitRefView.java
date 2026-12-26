/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.view.admin;

import java.util.UUID;

/**
 * A trait a type has.
 *
 * @param id the trait
 * @param name its name
 */
public record TraitRefView(UUID id, String name) {}
