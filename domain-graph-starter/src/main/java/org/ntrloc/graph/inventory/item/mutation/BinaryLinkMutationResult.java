package org.ntrloc.graph.inventory.item.mutation;

import java.util.UUID;

public record BinaryLinkMutationResult(UUID linkId, MutationOperation operation) {
}
