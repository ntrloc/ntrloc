package org.ntrloc.graph.inventory.item.mutation;

import java.util.UUID;

public record ItemLinkMutationResult(UUID linkId, MutationOperation operation) {
}
