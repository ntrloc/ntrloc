package org.ntrloc.graph.projection;

import org.ntrloc.graph.db.partition.binary.ProjectedBinary;

import java.util.List;

/** A page of binaries the caller could attach (AttachableBinariesSpec), newest first; `more` says older ones follow. */
public record AttachableBinariesResult(List<ProjectedBinary> binaries, boolean more) {
}
