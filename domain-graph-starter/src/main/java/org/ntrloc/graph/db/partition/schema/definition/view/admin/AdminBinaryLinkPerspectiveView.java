package org.ntrloc.graph.db.partition.schema.definition.view.admin;

import org.ntrloc.graph.db.partition.schema.definition.view.DefinedInView;
import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * The item end of an item–binary link type, as an item type or trait has it: how many binaries the item may hold through it
 * and the binary type or trait it accepts (by name; null for any binary). definedIn says where an inherited one comes from.
 */
public record AdminBinaryLinkPerspectiveView(UUID id, UUID linkId, @Nullable String accepts, String description, Integer minCardinality,
                                             @Nullable Integer maxCardinality, @Nullable DefinedInView definedIn) {
}
