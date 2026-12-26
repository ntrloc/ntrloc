/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import org.ntrloc.graph.peering.exchange.Delivery;
import org.ntrloc.graph.peering.exchange.PeeringException;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.exchange.PeeringProperties;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;

/**
 * What a relationship lends, and what may be lent: each relationship's grants as per-type lends, as asked for or as
 * in force here; the types whose items a peer may see, and the links it may follow; what this domain may lend, what
 * lending a type as copies brings with it, and whether a set of grants holds together.
 */
public class PeeringLendingService {

    private final PeeringProperties properties;
    private final PeeringRelationshipService relationships;
    private final SchemaService schemaService;
    private final PeeringOrigins origins;

    /**
     * Creates the service.
     *
     * @param properties the configured lend types
     * @param relationships the relationships
     * @param schemaService reads the schema
     * @param origins tells lent types from local ones
     */
    public PeeringLendingService(PeeringProperties properties, PeeringRelationshipService relationships, SchemaService schemaService,
                          PeeringOrigins origins) {
        this.properties = properties;
        this.relationships = relationships;
        this.schemaService = schemaService;
        this.origins = origins;
    }

    /**
     * What a relationship lends, one Lend per type: as chosen when it was asked for, an older choice (types with links
     * to follow) read as placeholders and referenced types, or (asked for before any choice) the
     * configured types as placeholders. Every one with access.
     *
     * @param relationshipId the relationship
     * @return the lends
     */
    public List<Delivery.Lend> lendsOf(UUID relationshipId) {
        List<Delivery.Lend> chosen = relationships.outbound(relationshipId).map(OutboundRelationshipRecord::lends).orElse(null);
        if (chosen == null) {
            return properties.lendTypes().stream().map(t -> new Delivery.Lend(t, Delivery.Send.PLACEHOLDER, true)).toList();
        }
        return normalized(chosen);
    }

    /**
     * An older Lend (no send, links to follow): its type as placeholders, the types its links reach as referenced.
     */
    private List<Delivery.Lend> normalized(List<Delivery.Lend> lends) {
        if (lends.stream().noneMatch(Delivery.Lend::legacy)) return lends;
        var schema = schemaService.getAdminSchema();
        Map<String, Delivery.Lend> byType = new LinkedHashMap<>();
        lends.stream().filter(l -> !l.legacy()).forEach(l -> byType.put(l.type(), l));
        lends.stream().filter(Delivery.Lend::legacy).forEach(l -> byType.put(l.type(), new Delivery.Lend(l.type(), Delivery.Send.PLACEHOLDER, true)));
        for (Delivery.Lend lend : lends) {
            if (!lend.legacy()) continue;
            schema.items().stream().filter(t -> t.name().equals(lend.type())).findFirst().ifPresent(type -> lend.links().forEach(perspective -> {
                var views = type.links() == null ? null : type.links().get(perspective);
                if (views == null) return;
                views.stream().flatMap(v -> v.targets().stream()).forEach(target ->
                        byType.putIfAbsent(target.name(), new Delivery.Lend(target.name(), Delivery.Send.NONE, true)));
            }));
        }
        return List.copyOf(byType.values());
    }

    /**
     * The types (by id here) whose items the target may see over a relationship: every one lent with access.
     *
     * @param relationshipId the relationship
     * @return the types' ids
     */
    public Set<UUID> visibleTypes(UUID relationshipId) {
        Set<String> names = new HashSet<>();
        lendsOf(relationshipId).stream().filter(Delivery.Lend::accessible).forEach(l -> names.add(l.type()));
        Set<UUID> ids = new HashSet<>();
        schemaService.getAdminSchema().items().stream().filter(t -> names.contains(t.name())).forEach(t -> ids.add(t.id()));
        return ids;
    }

    /**
     * The perspectives the target may follow from each visible type (by id): those of lent link types, every type they
     * lead to visible too. Followed either way, since a link type's perspectives are on both its ends.
     *
     * @param relationshipId the relationship
     * @return the perspectives, by type id
     */
    public Map<UUID, Set<String>> followable(UUID relationshipId) {
        Set<UUID> visible = visibleTypes(relationshipId);
        var schema = schemaService.getAdminSchema();
        Map<String, UUID> ids = new HashMap<>();
        schema.items().forEach(t -> ids.put(t.name(), t.id()));
        Map<UUID, Set<String>> followable = new HashMap<>();
        for (var type : schema.items()) {
            if (!visible.contains(type.id()) || type.links() == null) continue;
            Set<String> perspectives = new HashSet<>();
            type.links().forEach((perspective, views) -> {
                boolean allVisible = views.stream().flatMap(v -> v.targets().stream()).allMatch(t -> visible.contains(ids.get(t.name())));
                if (allVisible && !views.isEmpty()) perspectives.add(perspective);
            });
            followable.put(type.id(), perspectives);
        }
        return followable;
    }

    /**
     * What may be lent: this domain's own types (never one lent to it), for the Peering screen's choices.
     *
     * @return the type names
     */
    public List<String> lendable() {
        return schemaService.getAdminSchema().items().stream()
                .filter(t -> !origins.isForeignType(t.id()) && !t.abstractType())
                .map(t -> t.name()).sorted().toList();
    }

    /**
     * Checks lends against this domain's schema and the lending rules, as an admin chose them: each type its own, once;
     * something sent or accessible; placeholders and referenced types (sent as nothing) accessible, since otherwise the
     * target could never see them. Copies (MATERIALIZED) may be sent with or without access; whether the target can hold
     * them is the target's to say, and it refuses a request or change lending copies it can't hold.
     *
     * @param lends the lends
     */
    public void validate(List<Delivery.Lend> lends) {
        Set<String> lendable = new HashSet<>(lendable());
        Set<String> seen = new HashSet<>();
        for (Delivery.Lend lend : lends) {
            if (!lendable.contains(lend.type())) throw new PeeringException(400, "There's no type '" + lend.type() + "' of this domain's own to lend");
            if (!seen.add(lend.type())) throw new PeeringException(400, lend.type() + " is lent twice");
            checkSendAndAccess(lend);
        }
        checkCopiesBringTheirSupertypes(lends);
    }

    private static void checkSendAndAccess(Delivery.Lend lend) {
        if (lend.legacy()) throw new PeeringException(400, "Say what's sent of " + lend.type() + " and whether it may be seen; links aren't granted any more");
        if (lend.send() == Delivery.Send.MATERIALIZED || lend.accessible()) return;
        throw new PeeringException(400, lend.type() + (lend.send() == Delivery.Send.PLACEHOLDER
                ? " is sent as placeholders, which the target could never see into without access"
                : " is sent as nothing, so without access it isn't lent at all"));
    }

    /** Copies bring what their type is a kind of, so that can't also go as placeholders or referenced. */
    private void checkCopiesBringTheirSupertypes(List<Delivery.Lend> lends) {
        var schema = schemaService.getAdminSchema();
        Map<String, Delivery.Lend> byType = new HashMap<>();
        lends.forEach(l -> byType.put(l.type(), l));
        for (Delivery.Lend lend : lends) {
            if (lend.send() != Delivery.Send.MATERIALIZED) continue;
            var type = schema.items().stream().filter(t -> t.name().equals(lend.type())).findFirst().orElseThrow();
            for (var supertype = supertypeOf(schema, type); supertype != null; supertype = supertypeOf(schema, supertype)) {
                Delivery.Lend other = byType.get(supertype.name());
                if (other != null && other.send() != Delivery.Send.MATERIALIZED) {
                    throw new PeeringException(400, lend.type() + " is a kind of " + supertype.name() + ", and copies bring what they're a kind of "
                            + "with them, so " + supertype.name() + " can't also be lent as " + (other.send() == Delivery.Send.PLACEHOLDER
                            ? "placeholders" : "nothing") + ". Lend " + supertype.name() + " as copies too, or leave it out.");
                }
            }
        }
    }

    /**
     *  What lending a type as copies brings with it: its supertypes, nearest first, and the traits it and they are
     *  built on.
     */
    record Brought(List<String> supertypes, List<String> traits) {
    }

    /**
     * What each lendable type would bring as copies, by name; only types that bring something are present. For the Peering screen.
     *
     * @return what each would bring, by name
     */
    public Map<String, Brought> broughtByCopies() {
        var schema = schemaService.getAdminSchema();
        Map<String, Brought> brought = new java.util.TreeMap<>();
        for (String name : lendable()) {
            var type = schema.items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
            List<String> supertypes = new ArrayList<>();
            Set<String> traits = new java.util.LinkedHashSet<>();
            type.traits().forEach(t -> traits.add(t.name()));
            for (var supertype = supertypeOf(schema, type); supertype != null; supertype = supertypeOf(schema, supertype)) {
                supertypes.add(supertype.name());
                supertype.traits().forEach(t -> traits.add(t.name()));
            }
            if (!supertypes.isEmpty() || !traits.isEmpty()) brought.put(name, new Brought(supertypes, List.copyOf(traits)));
        }
        return brought;
    }

    /**
     * A type's supertype in the schema.
     *
     * @param schema the schema
     * @param type the type
     * @return the supertype, or null
     */
    public static AdminItemDefinitionView supertypeOf(AdminSchemaView schema, AdminItemDefinitionView type) {
        if (type.supertypeId() == null) return null;
        return schema.items().stream().filter(t -> t.id().equals(type.supertypeId())).findFirst().orElse(null);
    }


    /**
     * What the relationship lends, as per-type lends. One asked for before those (types with links to follow, or no choice
     * at all) says nothing of the types its links reach, which only the source knows: it's read from what's held here,
     * each lent type as what it's held as.
     *
     * @param relationship the relationship
     * @return the lends
     */
    public java.util.List<Delivery.Lend> lendsInForce(InboundRelationshipRecord relationship) {
        var lends = relationship.lends();
        if (lends != null && lends.stream().noneMatch(Delivery.Lend::legacy)) return lends;
        var held = origins.lentTypesFrom(relationship.id().toString());
        return schemaService.getAdminSchema().items().stream().filter(t -> held.contains(t.id()))
                .map(t -> new Delivery.Lend(t.name(), heldAs(t.id()), true))
                .toList();
    }

    private Delivery.Send heldAs(UUID typeId) {
        if (origins.isReferenced(typeId)) return Delivery.Send.NONE;
        return origins.isMaterialized(typeId) ? Delivery.Send.MATERIALIZED : Delivery.Send.PLACEHOLDER;
    }
}
