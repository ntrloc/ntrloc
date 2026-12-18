package org.ntrloc.graph.mutation;

import java.util.UUID;

public record ItemLinkDeleteMutation(UUID linkId) implements ItemLinkMutation {
}
