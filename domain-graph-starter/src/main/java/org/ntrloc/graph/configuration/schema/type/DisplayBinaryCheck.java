/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.SchemaApplyingEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * An item type's display binary (SetDisplayBinaryMutation) must be a binary link the type has -- its own or inherited --
 * holding at most one binary, and while it's one, it can't be removed or allowed more: like a display label pattern
 * naming a property (PropertyReferenceCheck), the schema itself reads it.
 */
@Component
class DisplayBinaryCheck {

    @EventListener
    public void onSchemaApplying(SchemaApplyingEvent event) {
        Map<UUID, AdminItemDefinitionView> before = event.before().items().stream()
                .collect(Collectors.toMap(AdminItemDefinitionView::id, t -> t));
        List<String> inUse = new ArrayList<>();
        List<String> invalid = new ArrayList<>();
        List<String> tooMany = new ArrayList<>();
        for (AdminItemDefinitionView type : event.schema().items()) {
            UUID id = type.displayBinaryPerspectiveId();
            if (id == null) continue;
            Optional<Map.Entry<String, AdminBinaryLinkPerspectiveView>> now = perspective(type, id);
            if (now.isEmpty()) {
                Optional<Map.Entry<String, AdminBinaryLinkPerspectiveView>> was = Optional.ofNullable(before.get(type.id()))
                        .flatMap(t -> perspective(t, id));
                if (was.isPresent()) inUse.add(type.name() + "'s is '" + was.get().getKey() + "'");
                else invalid.add(type.name());
            } else if (now.get().getValue().maxCardinality() == null || now.get().getValue().maxCardinality() > 1) {
                tooMany.add(type.name() + "'s '" + now.get().getKey() + "'");
            }
        }
        if (!inUse.isEmpty()) {
            event.refuse("Display binaries still use what this change removes; change them first: " + String.join("; ", inUse) + ".");
        }
        if (!invalid.isEmpty()) {
            event.refuse("A display binary must be one of the item type's own (or inherited) binary links: " + String.join(", ", invalid) + ".");
        }
        if (!tooMany.isEmpty()) {
            event.refuse("A display binary link holds at most one binary: " + String.join(", ", tooMany) + ".");
        }
    }

    private static Optional<Map.Entry<String, AdminBinaryLinkPerspectiveView>> perspective(AdminItemDefinitionView type, UUID id) {
        return type.binaryLinks().entrySet().stream().filter(e -> e.getValue().id().equals(id)).findFirst();
    }
}
