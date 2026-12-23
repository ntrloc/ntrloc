package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

public record ItemLinkDeleteMutation(UUID linkId) implements ItemLinkMutation {
}
