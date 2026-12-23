package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.UUID;

public record ExistingItemReference(UUID itemId) implements ItemReference {
}
