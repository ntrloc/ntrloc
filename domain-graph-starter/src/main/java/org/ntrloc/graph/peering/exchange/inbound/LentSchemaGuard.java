/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.PeeringOrigins;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminTraitDefinitionView;
import org.ntrloc.graph.configuration.schema.SchemaApplyingEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Lent schema is its source's: a lent type or trait changes here only as its source changes it, through ProxyReceiver,
 * never through an admin's edit. Refuses any other schema change that would alter one -- its name, description,
 * supertype, abstractness, display-label pattern, traits, or own properties -- or remove it. What stays this domain's
 * own choice is left alone: whether a lent property is facetable, and link types from local types to lent ones.
 */
@Component
public class LentSchemaGuard {

    private static final ThreadLocal<Boolean> RECEIVING = ThreadLocal.withInitial(() -> false);

    private final PeeringOrigins origins;

    /**
     * Creates the guard.
     *
     * @param origins which types and traits are lent
     */
    public LentSchemaGuard(PeeringOrigins origins) {
        this.origins = origins;
    }

    /** Runs work as what a source sent: schema changes it makes to lent types and traits are allowed. */
    static <T> T receiving(Supplier<T> work) {
        boolean outer = receiving();
        RECEIVING.set(true);
        try {
            return work.get();
        } finally {
            if (!outer) RECEIVING.remove();
        }
    }

    private static boolean receiving() {
        return Boolean.TRUE.equals(RECEIVING.get());
    }

    static void receiving(Runnable work) {
        receiving(() -> {
            work.run();
            return null;
        });
    }

    /**
     * Refuses a schema change to a lent type or trait, unless it's the receiver's.
     *
     * @param event the change about to be applied
     */
    @EventListener
    public void onSchemaApplying(SchemaApplyingEvent event) {
        if (receiving()) return;
        Set<UUID> foreignTypes = origins.foreignTypeIds();
        for (var before : event.before().items()) {
            if (!foreignTypes.contains(before.id())) continue;
            var after = event.schema().getItem(before.id());
            if (after.isEmpty()) {
                event.refuse(before.name() + " is lent by another domain, so it goes only when that domain stops lending it.");
            } else if (!shape(before).equals(shape(after.get()))) {
                event.refuse(before.name() + " is lent by another domain, so it changes only when that domain changes it.");
            }
        }
        Set<UUID> foreignTraits = origins.foreignTraitIds();
        for (var before : event.before().traits()) {
            if (!foreignTraits.contains(before.id())) continue;
            var after = event.schema().getTrait(before.id());
            if (after.isEmpty()) {
                event.refuse(before.name() + " is lent by another domain, so it goes only when that domain stops lending it.");
            } else if (!shape(before).equals(shape(after.get()))) {
                event.refuse(before.name() + " is lent by another domain, so it changes only when that domain changes it.");
            }
        }
    }

    private record PropertyShape(UUID id, String name, String description, Object type, Object cardinality, Object usage, UUID controlledListId) {
    }

    private record TypeShape(String name, String description, UUID supertypeId, boolean abstractType, String displayLabelPattern,
                             List<UUID> traits, List<PropertyShape> properties, Object binaryLinks, UUID displayBinary) {
    }

    private static TypeShape shape(AdminItemDefinitionView type) {
        return new TypeShape(type.name(), Objects.toString(type.description(), ""), type.supertypeId(), type.abstractType(),
                type.displayLabelPattern(), type.traits().stream().map(t -> t.id()).sorted().toList(), own(type.properties()),
                ownBinaryLinks(type.binaryLinks()), type.displayBinaryPerspectiveId());
    }

    private static TypeShape shape(AdminTraitDefinitionView trait) {
        return new TypeShape(trait.name(), Objects.toString(trait.description(), ""), null, false, null, List.of(), own(trait.properties()),
                Map.of(), null);
    }

    /** Its own binary links, as its source defines them. */
    private static Object ownBinaryLinks(@org.springframework.lang.Nullable Map<String, org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView> links) {
        Map<String, List<Object>> own = new java.util.TreeMap<>();
        if (links != null) links.forEach((name, v) -> {
            if (v.definedIn() == null) own.put(name, java.util.Arrays.asList(v.id(), v.accepts(), Objects.toString(v.description(), ""), v.minCardinality(), v.maxCardinality()));
        });
        return own;
    }

    /** Its own properties, as its source defines them (not facetable, which is this domain's to choose). */
    private static List<PropertyShape> own(List<AdminPropertyDefinitionView> properties) {
        return properties.stream().filter(p -> p.definedIn() == null)
                .map(p -> new PropertyShape(p.id(), p.name(), Objects.toString(p.description(), ""), p.type(), p.cardinality(), p.usage(),
                        p.controlledListId()))
                .sorted(java.util.Comparator.comparing(p -> p.id().toString()))
                .toList();
    }
}
