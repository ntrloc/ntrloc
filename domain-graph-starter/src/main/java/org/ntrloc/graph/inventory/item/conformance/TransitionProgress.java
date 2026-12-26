/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.state.TransitionKind;
import org.ntrloc.graph.configuration.schema.state.Transitions;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.state.TransitionStore.Open;
import org.ntrloc.graph.inventory.item.conformance.TransitionSampleStore.Key;
import org.ntrloc.graph.inventory.item.conformance.TransitionSampleStore.Sample;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * How far each open transition has come: per item type or link type it reaches, what still stands between it and the
 * transition's end. Items or links lacking a property required on create (heading for required) or holding a deprecated
 * one (heading for removal); items below a perspective's minimum on create, or over its maximum going forward (heading
 * for every item). Counted from the register as of now; the daily samples give the trend. A transition is stalled when
 * it has been open {@code stalledAfterDays} and its count is no lower than it was then; it's ready to close when nothing
 * anywhere it reaches stands in the way.
 */
@Component
public class TransitionProgress {

    /** What a transition counts in a scope. */
    public enum Unit {
        /** Items. */
        ITEMS,

        /** Links. */
        LINKS
    }

    /**
     * An item type's view of a transition: {@code subject} is the property or perspective; {@code through}, for links, the item
     * type's own perspective onto them. {@code remaining} of {@code of} items or links still stand in the way.
     *
     * @param transitionId the transition
     * @param subject the property or perspective
     * @param kind what opened it
     * @param unit what's counted
     * @param through for links, the item type's own perspective onto them
     * @param remaining how many still stand in the way
     * @param of how many there are in all
     * @param openedAt when it opened
     * @param stalled whether it hasn't moved for a while
     * @param readyToClose whether nothing stands in the way
     * @param trend the daily counts
     */
    public record Progress(UUID transitionId, String subject, TransitionKind kind, Unit unit, @Nullable String through, long remaining, long of,
                           OffsetDateTime openedAt, boolean stalled, boolean readyToClose, List<Sample> trend) {}

    /**
     * A transition and an item type or link type it reaches ({@code scopeId}, counting {@code unit}), with what's needed to count
     * it: the property, or the perspective.
     */
    record Reach(Open transition, UUID scopeId, String scopeName, Unit unit, String subject,
                 @Nullable AdminPropertyDefinitionView property, @Nullable AdminItemLinkPerspectiveView perspective) {
        Key key() {
            return new Key(transition.id(), scopeId);
        }
    }

    private static final int TREND_DAYS = 90;

    private final Transitions transitions;
    private final SchemaService schemaService;
    private final RegisterStoreReader register;
    private final TransitionSampleStore samples;
    private final int stalledAfterDays;

    /**
     * Creates the progress.
     *
     * @param transitions the open transitions
     * @param schemaService reads the schema
     * @param register counts items and links
     * @param samples the daily counts
     * @param stalledAfterDays how many days without movement make a transition stalled
     */
    public TransitionProgress(Transitions transitions, SchemaService schemaService, RegisterStoreReader register, TransitionSampleStore samples,
                              @Value("${ntrloc.transitions.stalled-after-days:90}") int stalledAfterDays) {
        this.transitions = transitions;
        this.schemaService = schemaService;
        this.register = register;
        this.samples = samples;
        this.stalledAfterDays = stalledAfterDays;
    }

    /** Every open transition and each concrete item type, or link type, it reaches. */
    List<Reach> reaches() {
        List<Open> open = transitions.open();
        if (open.isEmpty()) return List.of();
        AdminSchemaView schema = schemaService.getAdminSchema();
        List<Reach> reaches = new ArrayList<>();
        schema.items().stream().filter(type -> !type.abstractType()).forEach(type -> reaches.addAll(reachesOn(type, open)));
        schema.links().forEach(link -> reaches.addAll(reachesOn(schema, link, open)));
        return reaches;
    }

    /** Each open transition's reach on a concrete item type: a property it has, or a perspective it has. */
    private List<Reach> reachesOn(AdminItemDefinitionView type, List<Open> open) {
        Map<UUID, AdminPropertyDefinitionView> properties = AdminSchemaView.properties(type);
        List<Reach> reaches = new ArrayList<>();
        for (Open t : open) {
            UUID propertyId = t.subject().propertyId();
            if (propertyId != null && properties.containsKey(propertyId)) {
                AdminPropertyDefinitionView property = properties.get(propertyId);
                reaches.add(new Reach(t, type.id(), type.name(), Unit.ITEMS, property.name(), property, null));
            }
            UUID perspectiveId = t.subject().perspectiveId();
            if (perspectiveId != null) perspectiveOf(type, perspectiveId).ifPresent(named ->
                    reaches.add(new Reach(t, type.id(), type.name(), Unit.ITEMS, named.getKey(), null, named.getValue())));
        }
        return reaches;
    }

    /** Each open transition's reach on a link type: a link property it has. */
    private List<Reach> reachesOn(AdminSchemaView schema, AdminLinkView link, List<Open> open) {
        Map<UUID, AdminPropertyDefinitionView> properties = AdminSchemaView.properties(link);
        return open.stream().filter(t -> t.subject().propertyId() != null && properties.containsKey(t.subject().propertyId()))
                .map(t -> {
                    AdminPropertyDefinitionView property = properties.get(t.subject().propertyId());
                    return new Reach(t, link.id(), linkTypeName(schema, link.id()), Unit.LINKS, property.name(), property, null);
                }).toList();
    }

    /** What still stands in the reach's transition's way in its scope. */
    long remaining(Reach reach) {
        AdminItemLinkPerspectiveView perspective = reach.perspective();
        return switch (reach.transition().subject().kind()) {
            case MINIMUM_ON_CREATE -> register.countItemsByLinkCount(reach.scopeId(), perspective.id(), false, perspective.minCardinality());
            case MAXIMUM_GOING_FORWARD -> register.countItemsByLinkCount(reach.scopeId(), perspective.id(), true, perspective.maxCardinality());
            case DEPRECATED -> holding(reach);
            case REQUIRED_ON_CREATE -> of(reach) - holding(reach);
        };
    }

    private long holding(Reach reach) {
        AdminPropertyDefinitionView property = reach.property();
        return reach.unit() == Unit.LINKS ? register.countLinksHolding(reach.scopeId(), property.id())
                : register.countItemsHolding(reach.scopeId(), property.id());
    }

    private long of(Reach reach) {
        return reach.unit() == Unit.LINKS ? register.countLinksOfType(reach.scopeId()) : register.countItemsOfType(reach.scopeId());
    }

    /** The reaches not yet counted today. */
    List<Reach> due() {
        List<Reach> reaches = reaches();
        if (reaches.isEmpty()) return reaches;
        Set<Key> sampled = samples.sampledToday();
        return reaches.stream().filter(r -> !sampled.contains(r.key())).toList();
    }

    /**
     * The item type's open transitions, oldest first: its own items', and the links of each link type it has a
     * perspective onto.
     *
     * @param itemTypeId the item type
     * @return the transitions' progress
     */
    public List<Progress> forType(UUID itemTypeId) {
        List<Reach> all = reaches();
        if (all.isEmpty()) return List.of();
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst()
                .orElseThrow();
        Map<UUID, String> throughByLinkType = new java.util.HashMap<>();
        if (type.links() != null) type.links().forEach((name, list) -> list.forEach(p -> throughByLinkType.putIfAbsent(p.linkId(), name)));
        LocalDate today = samples.today();
        List<Progress> progress = new ArrayList<>();
        for (Reach reach : all) {
            boolean own = reach.unit() == Unit.ITEMS && reach.scopeId().equals(itemTypeId);
            boolean linked = reach.unit() == Unit.LINKS && throughByLinkType.containsKey(reach.scopeId());
            if (!own && !linked) continue;
            long remaining = remaining(reach);
            boolean ready = all.stream().filter(r -> r.transition().id().equals(reach.transition().id()))
                    .allMatch(r -> r == reach ? remaining == 0 : remaining(r) == 0);
            progress.add(new Progress(reach.transition().id(), reach.subject(), reach.transition().subject().kind(), reach.unit(),
                    linked ? throughByLinkType.get(reach.scopeId()) : null, remaining, of(reach), reach.transition().openedAt(),
                    stalled(reach, remaining, today), ready, samples.since(reach.key(), today.minusDays(TREND_DAYS))));
        }
        return progress;
    }

    private boolean stalled(Reach reach, long remaining, LocalDate today) {
        if (remaining == 0) return false;
        LocalDate then = today.minusDays(stalledAfterDays);
        if (reach.transition().openedAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDate().isAfter(then)) return false;
        return samples.onOrBefore(reach.key(), then).map(sample -> remaining >= sample.remaining()).orElse(false);
    }

    private static java.util.Optional<Map.Entry<String, AdminItemLinkPerspectiveView>> perspectiveOf(AdminItemDefinitionView type, UUID perspectiveId) {
        if (type.links() == null) return java.util.Optional.empty();
        return type.links().entrySet().stream().flatMap(e -> e.getValue().stream().filter(p -> p.id().equals(perspectiveId))
                .map(p -> Map.entry(e.getKey(), p))).findFirst();
    }

    /** A link type as its ends name it: "Contributor.products / Product.contributors". */
    static String linkTypeName(AdminSchemaView schema, UUID linkTypeId) {
        Set<String> names = new TreeSet<>();
        schema.items().forEach(t -> { if (t.links() != null) t.links().forEach((name, list) -> list.stream()
                .filter(p -> p.linkId().equals(linkTypeId) && p.definedIn() == null).forEach(_ -> names.add(t.name() + "." + name))); });
        schema.traits().forEach(t -> { if (t.links() != null) t.links().forEach((name, list) -> list.stream()
                .filter(p -> p.linkId().equals(linkTypeId)).forEach(_ -> names.add(t.name() + "." + name))); });
        return String.join(" / ", names);
    }
}
