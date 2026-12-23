package org.ntrloc.graph.inventory.item.mutation.lang;

import java.util.List;

public record MutationErrorResponse(List<ValidationError> errors) {
}
