/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * A binary trait as registered.
 *
 * @param id its id
 * @param name its name
 * @param description its description
 */
public record BinaryTrait(UUID id, String name, @Nullable String description) {}
