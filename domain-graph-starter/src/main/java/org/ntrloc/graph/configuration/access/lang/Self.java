/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.lang;

/**
 * The empty context: the item the pipeline belongs to. The default/root case -- nothing has established a different
 * context yet.
 */
public record Self() implements Context {
}
