package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

public record BinaryLinkDeleteMutation(UUID linkId) implements BinaryLinkMutation {
}
