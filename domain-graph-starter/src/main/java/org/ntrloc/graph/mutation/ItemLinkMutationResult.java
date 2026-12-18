package org.ntrloc.graph.mutation;

import java.util.UUID;

public record ItemLinkMutationResult(UUID linkId, MutationOperation operation) {
}
