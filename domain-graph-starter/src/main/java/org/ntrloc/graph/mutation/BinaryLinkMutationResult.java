package org.ntrloc.graph.mutation;

import java.util.UUID;

public record BinaryLinkMutationResult(UUID linkId, MutationOperation operation) {
}
