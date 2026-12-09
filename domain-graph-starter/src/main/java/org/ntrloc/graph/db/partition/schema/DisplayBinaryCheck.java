package org.ntrloc.graph.db.partition.schema;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminBinaryPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.event.SchemaApplyingEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * An item type's display binary (SetDisplayBinaryMutation) must be a top-level binary property the type has -- its own or
 * inherited -- and while it's one, it can't be removed: like a display label pattern naming a property
 * (PropertyReferenceCheck), the schema itself reads it.
 */
@Component
class DisplayBinaryCheck {

    @EventListener
    public void onSchemaApplying(SchemaApplyingEvent event) {
        Map<java.util.UUID, AdminPropertyDefinitionView> removed = event.removedProperties();
        List<String> inUse = new ArrayList<>();
        List<String> invalid = new ArrayList<>();
        for (AdminItemDefinitionView type : event.schema().items()) {
            if (type.displayBinaryPropertyId() == null) continue;
            if (removed.containsKey(type.displayBinaryPropertyId())) {
                inUse.add(type.name() + "'s is '" + removed.get(type.displayBinaryPropertyId()).name() + "'");
                continue;
            }
            boolean binary = type.properties().stream()
                    .anyMatch(p -> p.id().equals(type.displayBinaryPropertyId()) && p instanceof AdminBinaryPropertyDefinitionView);
            if (!binary) invalid.add(type.name());
        }
        if (!inUse.isEmpty()) {
            event.refuse("Display binaries still use what this change removes; change them first: " + String.join("; ", inUse) + ".");
        }
        if (!invalid.isEmpty()) {
            event.refuse("A display binary must be one of the item type's own (or inherited) top-level binary properties: "
                    + String.join(", ", invalid) + ".");
        }
    }
}
