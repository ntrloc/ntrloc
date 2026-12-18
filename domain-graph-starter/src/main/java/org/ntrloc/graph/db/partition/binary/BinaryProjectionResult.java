package org.ntrloc.graph.db.partition.binary;

import java.util.List;

/** A page of projected binaries, and how many match in all. */
public record BinaryProjectionResult(List<ProjectedBinary> binaries, long totalCount) {

    public BinaryProjectionResult {
        binaries = List.copyOf(binaries);
    }
}
