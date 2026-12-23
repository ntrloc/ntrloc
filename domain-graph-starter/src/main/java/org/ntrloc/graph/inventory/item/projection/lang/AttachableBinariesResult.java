/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection.lang;

import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;

import java.util.List;

/** A page of binaries the caller could attach (AttachableBinariesSpec), newest first; `more` says older ones follow. */
public record AttachableBinariesResult(List<ProjectedBinary> binaries, boolean more) {
}
