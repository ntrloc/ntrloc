package org.ntrloc.graph.inventory.item.mutation;

import java.util.List;

public record MutationErrorResponse(List<ValidationError> errors) {
}
