package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

public record ItemDeleteMutation(UUID itemId) implements ItemMutation {
}
