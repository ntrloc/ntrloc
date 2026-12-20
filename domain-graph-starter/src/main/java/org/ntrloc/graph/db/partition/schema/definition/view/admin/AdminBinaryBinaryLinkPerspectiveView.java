package org.ntrloc.graph.db.partition.schema.definition.view.admin;

import java.util.List;
import java.util.UUID;

import org.ntrloc.graph.db.partition.schema.definition.view.DefinedInView;
import org.ntrloc.graph.db.partition.schema.definition.view.TargetEntityView;
import org.springframework.lang.Nullable;

/**
 * One perspective on a binary–binary link, as AdminItemLinkPerspectiveView is on an item link: what this side calls it,
 * and the binary type or trait (kind "binary" or "trait") where the other side is. Its properties are its link type's
 * (AdminSchemaView.binaryBinaryLinks, by linkId).
 */
public record AdminBinaryBinaryLinkPerspectiveView(UUID id, UUID linkId, List<TargetEntityView> targets, @Nullable String description,
                                                   Integer minCardinality, @Nullable Integer maxCardinality, @Nullable DefinedInView definedIn,
                                                   boolean symmetric) {
}
