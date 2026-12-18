package org.ntrloc.graph.mutation;

import java.util.UUID;

public record BinaryLinkDeleteMutation(UUID linkId) implements BinaryLinkMutation {
}
