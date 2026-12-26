/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.exchange.inbound.journal.LinkReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.LinkRemoved;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReclaimed;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReleased;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyUpdated;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.TreeMap;

import org.ntrloc.graph.inventory.item.RegisterLinkEndpoint;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ImplementTraitMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.MovePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.RemoveTraitMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminTraitDefinitionView;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

/**
 * How a peering implementation's receiver applies what a peer sent: the one way proxies are made, changed and
 * removed. Proxies live in the journal, not the ledger (they're another domain's facts, held on loan), so this
 * goes to {@link JournalRegisterCoordinator}, never to {@link MutationRequestProcessor}, which refuses every write
 * to a proxy or a lent item type.
 *
 * <p>Every call is safe to repeat, since a peer may deliver the same message more than once: receiving an item that
 * already has a proxy returns that proxy, and reclaiming one that's already gone does nothing.
 *
 * <p>receiver: the user the receiver writes as (a peering relationship's own service user, say), named on the
 * register rows and journal entries it causes, and on the ledger entries for any links a reclaim removes.
 */
@Service
public class ProxyReceiver {

    private static final String RENAMED_TO = " renamed to ";
    private static final String BINARY_LINK_LABEL = ": binary link ";

    private final JournalRegisterCoordinator journal;
    private final PeeringOrigins origins;
    private final RegisterStoreReader registerStore;
    private final MutationRequestProcessor mutations;
    private final SchemaService schemaService;

    /**
     * Creates the receiver.
     *
     * @param journal writes the journal and register together
     * @param origins maps foreign things to local ones
     * @param registerStore reads the register
     * @param mutations removes a proxy's links through the ledger
     * @param schemaService reads and changes the schema
     * @param binaryLinks reads item–binary links
     * @param binaryRead reads binaries
     */
    public ProxyReceiver(JournalRegisterCoordinator journal, PeeringOrigins origins, RegisterStoreReader registerStore,
                         MutationRequestProcessor mutations, SchemaService schemaService,
                         org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader binaryLinks,
                         org.ntrloc.graph.inventory.binary.BinaryReadService binaryRead) {
        this.binaryLinks = binaryLinks;
        this.binaryRead = binaryRead;
        this.journal = journal;
        this.origins = origins;
        this.registerStore = registerStore;
        this.mutations = mutations;
        this.schemaService = schemaService;
    }

    /**
     * The local item type a peer lends: made if it isn't here yet, from the peer's definition of it, and marked as lent
     * so it's read-only here. Returns the local type id. A local type already using the name fails it: the two domains'
     * names collide, and that's for an admin to resolve, not to be guessed at.
     *
     * @param typeOrigin the type's origin
     * @param definition the type
     * @return the local type's id
     */
    public UUID receiveLentType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition) {
        return receiveLentType(typeOrigin, definition, LentKind.PLACEHOLDER);
    }

    /**
     * As receiveLentType(typeOrigin, definition), held here as kind says: REFERENCED for a type whose items are never
     * held here, lent for its definition alone, so projections can read and search its items at their source.
     *
     * @param typeOrigin the type's origin
     * @param definition the type
     * @param kind how it's held here
     * @return the local type's id
     */
    public UUID receiveLentType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind) {
        return lendType(typeOrigin, definition, kind, null).id();
    }

    /**
     * What lending a type or trait did here: its local id, and each change to one already here, in plain words.
     *
     * @param id the local id
     * @param changes each change to one already here
     */
    public record Lent(UUID id, List<String> changes) {
    }

    /**
     * A lent type, made here or brought up to date. propertyOrigins: each property's id at the source, by name. Given,
     * a type already here is made to match the definition: properties added, renamed (by origin, so their values and
     * whatever uses them carry on), moved from or to its supertype, changed and removed; its name, description,
     * pattern, supertype and traits as sent. A copy's type stays abstract only while it's sent as structure. Null (a
     * peer that doesn't send them), a type held as copies only gains what it lacks, and nothing else changes.
     *
     * @param typeOrigin the type's origin
     * @param definition the type
     * @param kind how it's held here
     * @param propertyOrigins each property's id at the source, by name; may be null
     * @return what lending it did
     */
    public Lent lendType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind,
                         @Nullable Map<String, UUID> propertyOrigins) {
        return LentSchemaGuard.receiving(() -> {
            var existing = origins.localTypeId(typeOrigin);
            if (existing.isEmpty() || !liveType(existing.get())) {
                requireNameFree(definition.name());
                UUID made = existing.isEmpty() ? journal.receiveType(typeOrigin, definition, kind)
                        : journal.receiveTypeAgain(typeOrigin, definition, kind); // withdrawn, lent again
                recordPropertyOrigins(typeOrigin.source(), made, propertyOrigins);
                return new Lent(made, List.of());
            }
            UUID typeId = existing.get();
            boolean held = origins.isMaterialized(typeId);
            // Lent again as something else: a referenced type now sent as placeholders or copies. Anything else comes
            // as a withdrawal first, which removes its proxies.
            if (kind != LentKind.REFERENCED && origins.isReferenced(typeId)) journal.changeKind(typeId, kind);
            if (propertyOrigins != null) return new Lent(typeId, redefineType(typeOrigin.source(), typeId, definition, propertyOrigins));
            if (kind == LentKind.MATERIALIZED && held) fillIn(typeId, definition);
            return new Lent(typeId, List.of());
        });
    }

    /**
     * A trait a copy's type is built on: made if it isn't here yet, from the peer's definition, and mapped to its
     * origin. Already here, it gains any property it doesn't have yet: a trait shared by several lent types holds every
     * property any of them lends. Returns the local trait id. A local trait already using the name fails it, as a lent
     * type's does.
     *
     * @param traitOrigin the trait's origin
     * @param definition the trait
     * @return the local trait's id
     */
    public UUID receiveLentTrait(ForeignOrigin traitOrigin, CreateTraitDefinitionMutation definition) {
        return lendTrait(traitOrigin, definition, null).id();
    }

    /**
     * A lent trait, made here or brought up to date, as lendType does a type.
     *
     * @param traitOrigin the trait's origin
     * @param definition the trait
     * @param propertyOrigins each property's id at the source, by name; may be null
     * @return what lending it did
     */
    public Lent lendTrait(ForeignOrigin traitOrigin, CreateTraitDefinitionMutation definition, @Nullable Map<String, UUID> propertyOrigins) {
        return LentSchemaGuard.receiving(() -> {
            var existing = origins.localTraitId(traitOrigin);
            UUID made = null;
            if (existing.isEmpty()) made = journal.receiveTrait(traitOrigin, definition);
            else if (trait(existing.get()).isEmpty()) made = journal.receiveTraitAgain(traitOrigin, definition); // removed, lent again
            if (made != null) {
                recordPropertyOrigins(traitOrigin.source(), made, propertyOrigins);
                return new Lent(made, List.of());
            }
            UUID traitId = existing.get();
            var trait = trait(traitId).orElseThrow();
            if (propertyOrigins != null) return new Lent(traitId, redefineTrait(traitOrigin.source(), trait, definition, propertyOrigins));
            addMissingProperties(trait, definition);
            return new Lent(traitId, List.of());
        });
    }

    /** A lent trait made to match its definition: renamed, described, and its properties reconciled. */
    private List<String> redefineTrait(String source, AdminTraitDefinitionView trait, CreateTraitDefinitionMutation definition,
                                       Map<String, UUID> propertyOrigins) {
        var changing = new Changing(source, PropertyContainerKind.TRAIT, trait.id(), definition.name(), new ArrayList<>(), new ArrayList<>());
        if (!trait.name().equals(definition.name()) || !Objects.equals(blank(trait.description()), blank(definition.description()))) {
            changing.changes().add(new UpdateTraitDefinitionMutation(trait.id(), definition.name(), definition.description()));
            if (!trait.name().equals(definition.name())) changing.said().add(trait.name() + RENAMED_TO + definition.name());
        }
        reconcileProperties(changing, trait.properties(), definition.properties(), propertyOrigins);
        if (!changing.changes().isEmpty()) schemaService.applyMutations(changing.changes());
        recordPropertyOrigins(source, trait.id(), propertyOrigins);
        return changing.said();
    }

    /** From a peer that doesn't send property ids, a trait held already only gains what it lacks. */
    private void addMissingProperties(AdminTraitDefinitionView trait, CreateTraitDefinitionMutation definition) {
        Set<String> present = new HashSet<>();
        trait.properties().forEach(p -> present.add(p.name()));
        List<DefinitionMutation> added = definition.properties().stream().filter(p -> !present.contains(p.name()))
                .<DefinitionMutation>map(p -> new AddPropertyDefinitionMutation(PropertyContainerKind.TRAIT, trait.id(), p.name(), p.description(),
                        p.propertyType(), p.cardinality(), p.usage(), p.facetable()))
                .toList();
        if (!added.isEmpty()) schemaService.applyMutations(added);
    }

    /**
     * A lent type made to match its definition, all in one schema change, so checks that look at the result (a pattern
     * naming a removed property) see it whole. Traits it no longer has go if nothing else uses them.
     */
    private List<String> redefineType(String source, UUID typeId, CreateItemDefinitionMutation definition, Map<String, UUID> propertyOrigins) {
        var schema = schemaService.getAdminSchema();
        var type = schema.items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow();
        var changing = new Changing(source, PropertyContainerKind.ITEM, typeId, definition.name(), new ArrayList<>(), new ArrayList<>());
        reconcileProperties(changing, type.properties(), definition.properties(), propertyOrigins);
        updateType(schema, type, definition, changing);
        List<UUID> dropped = reconcileTraits(schema, type, definition, changing);
        if (!changing.changes().isEmpty()) schemaService.applyMutations(changing.changes());
        recordPropertyOrigins(source, typeId, propertyOrigins);
        List<String> said = changing.said();
        if (!dropped.isEmpty()) said.addAll(tidy(source, null, dropped).stream().map(removed -> removed + " removed").toList());
        return said;
    }

    /**
     * What a change to a lent type does here: the schema changes to make, and each in plain words. source, kind,
     * containerId and containerName: the type or trait changing, and whom it's lent by.
     */
    private record Changing(String source, PropertyContainerKind kind, UUID containerId, String containerName,
                            List<DefinitionMutation> changes, List<String> said) {
    }

    /** Its name, description, supertype, abstractness and label pattern, as sent. */
    private void updateType(org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView schema, AdminItemDefinitionView type,
                            CreateItemDefinitionMutation definition, Changing changing) {
        UUID typeId = type.id();
        String name = definition.name();
        List<DefinitionMutation> changes = changing.changes();
        List<String> said = changing.said();
        boolean abstractType = origins.isMaterialized(typeId) ? type.abstractType() && definition.abstractType() : definition.abstractType();
        if (!type.name().equals(name) || !Objects.equals(blank(type.description()), blank(definition.description()))
                || !Objects.equals(type.supertypeId(), definition.supertypeId()) || type.abstractType() != abstractType
                || !Objects.equals(blank(type.displayLabelPattern()), blank(definition.displayLabelPattern()))) {
            changes.add(new UpdateItemDefinitionMutation(typeId, name, definition.description(), definition.supertypeId(), abstractType,
                    definition.displayLabelPattern()));
            if (!type.name().equals(name)) said.add(type.name() + RENAMED_TO + name);
            if (!Objects.equals(type.supertypeId(), definition.supertypeId())) {
                said.add(definition.supertypeId() == null ? name + " is no longer a kind of " + typeName(schema, type.supertypeId())
                        : name + " is now a kind of " + typeName(schema, definition.supertypeId()));
            }
            if (!Objects.equals(blank(type.displayLabelPattern()), blank(definition.displayLabelPattern()))) said.add(name + ": its label changed");
        }
    }

    /** The traits it's built on, as sent; those it no longer has, to go if nothing else uses them. */
    private List<UUID> reconcileTraits(org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView schema, AdminItemDefinitionView type,
                                       CreateItemDefinitionMutation definition, Changing changing) {
        UUID typeId = type.id();
        String name = definition.name();
        List<DefinitionMutation> changes = changing.changes();
        List<String> said = changing.said();
        Set<UUID> had = new HashSet<>();
        type.traits().forEach(t -> had.add(t.id()));
        List<UUID> dropped = new ArrayList<>();
        for (UUID trait : definition.traitIds()) {
            if (had.contains(trait)) continue;
            changes.add(new ImplementTraitMutation(typeId, trait));
            said.add(name + " is now " + traitName(schema, trait));
        }
        for (UUID trait : had) {
            if (definition.traitIds().contains(trait)) continue;
            changes.add(new RemoveTraitMutation(typeId, trait));
            said.add(name + " is no longer " + traitName(schema, trait));
            dropped.add(trait);
        }
        return dropped;
    }

    // A container's own properties made to match those sent, matched by origin (or, once, by name, for one that arrived
    // before properties carried their ids): removed first, so a name freed is free for a rename or an addition; then
    // each moved here (from its supertype or subtype), changed, or added. A property whose type changed is
    // replaced: its values can't be kept.
    private void reconcileProperties(Changing changing, List<AdminPropertyDefinitionView> current, List<CreatePropertyDefinitionMutation> sent,
                                     Map<String, UUID> propertyOrigins) {
        List<AdminPropertyDefinitionView> own = current.stream().filter(p -> p.definedIn() == null).toList();
        var everywhere = schemaService.getAdminSchema().allProperties();
        Map<CreatePropertyDefinitionMutation, UUID> matched = new java.util.LinkedHashMap<>();
        for (var p : sent) {
            UUID local = matchProperty(changing.source(), p, own, propertyOrigins, everywhere);
            if (local != null) matched.put(p, local);
        }
        for (var o : own) {
            if (matched.containsValue(o.id())) continue;
            changing.changes().add(new DeletePropertyDefinitionMutation(o.id()));
            changing.said().add(changing.containerName() + ": removed " + o.name());
        }
        Set<UUID> ownIds = new HashSet<>();
        own.forEach(o -> ownIds.add(o.id()));
        for (var p : sent) {
            UUID local = matched.get(p);
            if (local == null) {
                changing.changes().add(new AddPropertyDefinitionMutation(changing.kind(), changing.containerId(), p.name(), p.description(),
                        p.propertyType(), p.cardinality(), p.usage(), false));
                changing.said().add(changing.containerName() + ": added " + p.name());
            } else {
                changeProperty(changing, p, everywhere.get(local), ownIds.contains(local));
            }
        }
    }

    // The property here a sent one stands for: by its origin, else (once) an own one of the same name with none; none if
    // its type changed, since its values can't be kept.
    private @Nullable UUID matchProperty(String source, CreatePropertyDefinitionMutation p, List<AdminPropertyDefinitionView> own,
                                         Map<String, UUID> propertyOrigins, Map<UUID, AdminPropertyDefinitionView> everywhere) {
        UUID originId = propertyOrigins.get(p.name());
        UUID local = originId == null ? null : origins.localPropertyId(new ForeignOrigin(source, originId))
                .filter(everywhere::containsKey).orElse(null);
        if (local == null) {
            local = own.stream().filter(o -> o.name().equals(p.name()) && origins.propertyOrigin(o.id()).isEmpty())
                    .map(AdminPropertyDefinitionView::id).findFirst().orElse(null);
        }
        return local != null && everywhere.get(local).type() == p.propertyType() ? local : null;
    }

    /** A matched property moved here if it was elsewhere in the type's chain, and changed to match what was sent. */
    private static void changeProperty(Changing changing, CreatePropertyDefinitionMutation p, AdminPropertyDefinitionView existing, boolean ownAlready) {
        if (!ownAlready) {
            changing.changes().add(new MovePropertyDefinitionMutation(existing.id(), changing.kind(), changing.containerId()));
            changing.said().add(changing.containerName() + ": now has " + p.name() + " itself");
        }
        if (!existing.name().equals(p.name()) || !Objects.equals(blank(existing.description()), blank(p.description()))
                || existing.cardinality() != p.cardinality() || existing.usage() != p.usage()) {
            changing.changes().add(new UpdatePropertyDefinitionMutation(existing.id(), p.name(), p.description(), p.cardinality(), p.usage(),
                    existing.facetable()));
            if (!existing.name().equals(p.name())) changing.said().add(changing.containerName() + ": " + existing.name() + RENAMED_TO + p.name());
        }
    }

    /** Each of a container's own properties mapped to the property it stands for at the source, by name. */
    private void recordPropertyOrigins(String source, UUID containerId, @Nullable Map<String, UUID> propertyOrigins) {
        if (propertyOrigins == null || propertyOrigins.isEmpty()) return;
        var schema = schemaService.getAdminSchema();
        List<AdminPropertyDefinitionView> own = schema.items().stream().filter(t -> t.id().equals(containerId)).findFirst()
                .map(t -> t.properties()).or(() -> schema.traits().stream().filter(t -> t.id().equals(containerId)).findFirst().map(t -> t.properties()))
                .orElse(List.of());
        Map<UUID, ForeignOrigin> recorded = new java.util.HashMap<>();
        own.stream().filter(p -> p.definedIn() == null && propertyOrigins.containsKey(p.name())).forEach(p -> {
            ForeignOrigin origin = new ForeignOrigin(source, propertyOrigins.get(p.name()));
            if (!origins.propertyOrigin(p.id()).filter(origin::equals).isPresent()) recorded.put(p.id(), origin);
        });
        if (!recorded.isEmpty()) journal.recordPropertyOrigins(recorded);
    }

    /** A lent type about to be made here can't take a name a type here already has. */
    private void requireNameFree(String name) {
        if (schemaService.getAdminSchema().items().stream().anyMatch(t -> t.name().equals(name))) throw new LentNameTakenException(name);
    }

    private boolean liveType(UUID typeId) {
        return schemaService.getAdminSchema().items().stream().anyMatch(t -> t.id().equals(typeId));
    }

    private java.util.Optional<org.ntrloc.graph.configuration.schema.view.admin.AdminTraitDefinitionView> trait(UUID traitId) {
        return schemaService.getAdminSchema().traits().stream().filter(t -> t.id().equals(traitId)).findFirst();
    }

    private static String typeName(org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView schema, UUID id) {
        return schema.items().stream().filter(t -> t.id().equals(id)).map(t -> t.name()).findFirst().orElse("another type");
    }

    private static String traitName(org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView schema, UUID id) {
        return schema.traits().stream().filter(t -> t.id().equals(id)).map(t -> t.name()).findFirst().orElse("another trait");
    }

    private static @Nullable String blank(@Nullable String text) {
        return text == null || text.isBlank() ? null : text;
    }

    /**
     * A type held as copies, sent again: it gains what it doesn't have yet -- a supertype, traits, properties, a
     * display-label pattern -- and, sent as its own, stops being abstract (structure only). Nothing it has is taken
     * away: that's for definition changes, not built yet.
     */
    private void fillIn(UUID typeId, CreateItemDefinitionMutation definition) {
        var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow();
        List<DefinitionMutation> changes = new ArrayList<>();
        boolean abstractType = type.abstractType() && definition.abstractType();
        UUID supertypeId = type.supertypeId() != null ? type.supertypeId() : definition.supertypeId();
        String pattern = definition.displayLabelPattern() != null ? definition.displayLabelPattern() : type.displayLabelPattern();
        if (abstractType != type.abstractType() || !Objects.equals(supertypeId, type.supertypeId())
                || !Objects.equals(pattern, type.displayLabelPattern())) {
            changes.add(new UpdateItemDefinitionMutation(typeId, type.name(), type.description(), supertypeId, abstractType, pattern));
        }
        Set<UUID> traits = new HashSet<>();
        type.traits().forEach(t -> traits.add(t.id()));
        definition.traitIds().stream().filter(t -> !traits.contains(t)).forEach(t -> changes.add(new ImplementTraitMutation(typeId, t)));
        Set<String> present = new HashSet<>();
        type.properties().forEach(p -> present.add(p.name()));
        definition.properties().stream().filter(p -> !present.contains(p.name()))
                .forEach(p -> changes.add(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, typeId, p.name(), p.description(),
                        p.propertyType(), p.cardinality(), p.usage(), p.facetable())));
        if (!changes.isEmpty()) schemaService.applyMutations(changes);
    }

    /**
     * A lent type is withdrawn: its items are no longer sent here. Its proxies go as release removes them (links
     * through the ledger first). keptAs REFERENCED: the type stays, its items read and searched at their source; null:
     * it isn't lent at all any more, and goes from the schema, with the link types on it (still known as lent; lending
     * it again makes it anew). Safe to repeat. Returns what it removed.
     *
     * @param typeOrigin the type's origin
     * @param keptAs REFERENCED to keep it; null to remove it
     * @param releaser the user the receiver writes as
     * @return what was removed
     */
    public Release withdraw(ForeignOrigin typeOrigin, @Nullable LentKind keptAs, NtrlocPrincipal releaser) {
        return LentSchemaGuard.receiving(() -> withdrawReceived(typeOrigin, keptAs, releaser));
    }

    private Release withdrawReceived(ForeignOrigin typeOrigin, @Nullable LentKind keptAs, NtrlocPrincipal releaser) {
        var typeId = origins.localTypeId(typeOrigin);
        if (typeId.isEmpty() || schemaService.getAdminSchema().items().stream().noneMatch(t -> t.id().equals(typeId.get()))) {
            return new Release(0, 0, List.of(), List.of());
        }
        Set<UUID> ofType = new HashSet<>(registerStore.itemIdsOfType(typeId.get(), Integer.MAX_VALUE));
        List<UUID> proxies = origins.proxiesFrom(typeOrigin.source()).stream().filter(ofType::contains).toList();
        int links = 0;
        for (UUID proxy : proxies) {
            links += removeLinks(proxy, releaser);
            origins.itemOrigin(proxy).ifPresent(origin -> journal.release(new ProxyReleased(origin), releaser.id()));
        }
        var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId.get())).findFirst().orElseThrow();
        if (keptAs != null) {
            journal.changeKind(typeId.get(), keptAs);
            return new Release(proxies.size(), links, List.of(), List.of());
        }
        if (hasSubtypes(typeId.get())) {
            // Still the supertype of a type lent as copies: it stays, as structure only.
            if (!type.abstractType()) {
                schemaService.applyMutations(List.of(new UpdateItemDefinitionMutation(type.id(), type.name(), type.description(),
                        type.supertypeId(), true, type.displayLabelPattern())));
            }
            return new Release(proxies.size(), links, List.of(), List.of());
        }
        journal.releaseType(typeId.get());
        List<String> removed = new ArrayList<>(List.of(type.name()));
        removed.addAll(tidy(typeOrigin.source(), type.supertypeId(), type.traits().stream().map(t -> t.id()).toList()));
        return new Release(proxies.size(), links, removed, List.of());
    }

    /**
     * What a removed type was built on, once nothing lent from its source needs it: each structure-only supertype
     * (abstract and lent) with no subtypes left, up the chain, then each lent trait no type implements any more.
     * Returns the names of what went.
     */
    private List<String> tidy(String source, @Nullable UUID supertypeId, List<UUID> traitIds) {
        List<String> removed = new ArrayList<>();
        Set<UUID> traits = new LinkedHashSet<>(traitIds);
        UUID next = supertypeId;
        while (next != null) {
            UUID id = next;
            var supertype = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(id)).findFirst().orElse(null);
            boolean structure = supertype != null && supertype.abstractType()
                    && origins.typeOrigin(id).filter(o -> o.source().equals(source)).isPresent();
            if (!structure || hasSubtypes(id)) break;
            journal.releaseType(id);
            removed.add(supertype.name());
            supertype.traits().forEach(t -> traits.add(t.id()));
            next = supertype.supertypeId();
        }
        var schema = schemaService.getAdminSchema();
        for (UUID traitId : traits) {
            var trait = schema.traits().stream().filter(t -> t.id().equals(traitId)).findFirst();
            boolean lent = origins.traitOrigin(traitId).filter(o -> o.source().equals(source)).isPresent();
            boolean used = schema.items().stream().anyMatch(t -> t.traits().stream().anyMatch(r -> r.id().equals(traitId)));
            if (trait.isPresent() && lent && !used) {
                journal.releaseTrait(traitId);
                removed.add(trait.get().name());
            }
        }
        return removed;
    }

    private boolean hasSubtypes(UUID typeId) {
        return schemaService.getAdminSchema().items().stream().anyMatch(t -> typeId.equals(t.supertypeId()));
    }

    /**
     * A link type between two lent types from the same source, as lent with them: its perspectives name local (lent)
     * type ids. Made once; one whose first perspective already exists on its type is taken to be here already. It goes
     * with its types when they're released. No links of it are ever held here: they're reached at the source.
     *
     * @param definition the link type, in local terms
     */
    public void receiveLentLinkType(CreateLinkDefinitionMutation definition) {
        LentSchemaGuard.receiving(() -> receiveLinkType(definition));
    }

    private void receiveLinkType(CreateLinkDefinitionMutation definition) {
        var first = definition.perspectives().getFirst();
        boolean present = schemaService.getAdminSchema().items().stream()
                .filter(i -> i.id().equals(first.itemId()))
                .anyMatch(i -> i.links() != null && i.links().containsKey(first.name()));
        if (!present) schemaService.applyMutations(List.of(definition));
    }

    /**
     * The local proxy for a foreign item, made if it isn't here yet. itemTypeId must be a type lent by the item's
     * own domain. properties: by the lent type's local property ids; empty for an empty proxy, and only for one unless
     * the type is held as copies (MATERIALIZED).
     *
     * @param origin the foreign item
     * @param itemTypeId its local type
     * @param properties its values, by local property id
     * @param receiver the user the receiver writes as
     * @return the proxy's id
     */
    public UUID receive(ForeignOrigin origin, UUID itemTypeId, Map<UUID, Object> properties, NtrlocPrincipal receiver) {
        ForeignOrigin typeOrigin = origins.typeOrigin(itemTypeId)
                .orElseThrow(() -> new IllegalArgumentException("Item type " + itemTypeId + " isn't lent by any domain"));
        if (origins.isReferenced(itemTypeId)) {
            throw new IllegalArgumentException("Item type " + itemTypeId + " is referenced: its items are never held here");
        }
        if (!properties.isEmpty() && !origins.isMaterialized(itemTypeId)) {
            throw new IllegalArgumentException("Item type " + itemTypeId + " isn't held as copies: its items' values are never held here");
        }
        if (!typeOrigin.source().equals(origin.source())) {
            throw new IllegalArgumentException("Item type " + itemTypeId + " is lent from source '" + typeOrigin.source()
                    + "', not '" + origin.source() + "'");
        }
        return origins.localItemId(origin)
                .orElseGet(() -> journal.receive(new ProxyReceived(origin, itemTypeId, properties), receiver.id()));
    }

    /**
     * New values for some of a proxy's properties, by local property id. Only for a copy (its type MATERIALIZED).
     *
     * @param origin the foreign item
     * @param properties the new values, by local property id
     * @param receiver the user the receiver writes as
     */
    public void update(ForeignOrigin origin, Map<UUID, Object> properties, NtrlocPrincipal receiver) {
        UUID proxy = origins.localItemId(origin).orElseThrow(() -> new IllegalArgumentException("No proxy for " + origin));
        UUID itemTypeId = registerStore.findItemTypeId(proxy).orElseThrow();
        if (!origins.isMaterialized(itemTypeId)) {
            throw new IllegalArgumentException("Item type " + itemTypeId + " isn't held as copies: its items' values are never held here");
        }
        journal.update(new ProxyUpdated(origin, properties), receiver.id());
    }

    /**
     * The origin takes its item back. In two steps, each its own transaction: first the proxy's links go, through the
     * ledger, since they're this domain's facts; then the proxy itself, through the journal. Interrupted between the
     * two, the links are gone and the proxy isn't; calling this again finishes it.
     *
     * @param origin the foreign item
     * @param receiver the user the receiver writes as
     */
    public void reclaim(ForeignOrigin origin, NtrlocPrincipal receiver) {
        var proxy = origins.localItemId(origin);
        if (proxy.isEmpty()) return;
        removeLinks(proxy.get(), receiver);
        journal.reclaim(new ProxyReclaimed(origin), receiver.id());
    }

    private final org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader binaryLinks;
    private final org.ntrloc.graph.inventory.binary.BinaryReadService binaryRead;

    /**
     * A lent type's own binary links and display binary, matched to what its source sent, by name: missing ones made,
     * changed ones updated, ones no longer sent removed (with whatever was received through them), and the display
     * binary set. What a link accepts is kept only if this domain has a binary type or trait by that name, else it
     * accepts any. Returns what changed here, in plain words.
     *
     * @param itemTypeId the local type
     * @param sent its binary links, as sent
     * @param displayBinary its display binary link's name
     * @param receiver the user the receiver writes as
     * @return what changed here
     */
    public List<String> lendBinaryLinks(UUID itemTypeId, List<LentBinaryLink> sent, @Nullable String displayBinary, NtrlocPrincipal receiver) {
        return LentSchemaGuard.receiving(() -> {
            var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst().orElseThrow();
            Map<String, AdminBinaryLinkPerspectiveView> own = new java.util.LinkedHashMap<>();
            if (type.binaryLinks() != null) type.binaryLinks().forEach((name, v) -> {
                if (v.definedIn() == null) own.put(name, v);
            });
            List<DefinitionMutation> batch = new ArrayList<>();
            List<String> changes = removeUnsentBinaryLinks(type, own, sent, receiver, batch);
            for (LentBinaryLink link : sent) {
                String change = lendBinaryLink(itemTypeId, link, own.get(link.name()), batch);
                if (change != null) changes.add(type.name() + BINARY_LINK_LABEL + link.name() + change);
            }
            if (!batch.isEmpty()) schemaService.applyMutations(batch);
            String shown = showDisplayBinary(itemTypeId, displayBinary);
            if (shown != null) changes.add(type.name() + shown);
            return changes;
        });
    }

    /**
     * The type's own binary links its source no longer sends, removed with whatever was received through them; each in
     * words.
     */
    private List<String> removeUnsentBinaryLinks(AdminItemDefinitionView type, Map<String, AdminBinaryLinkPerspectiveView> own,
                                                 List<LentBinaryLink> sent, NtrlocPrincipal receiver, List<DefinitionMutation> batch) {
        Set<String> sentNames = sent.stream().map(LentBinaryLink::name).collect(java.util.stream.Collectors.toSet());
        List<String> changes = new ArrayList<>();
        own.forEach((name, perspective) -> {
            if (sentNames.contains(name)) return;
            removeReceivedBinaryLinks(type.id(), perspective.id(), receiver);
            batch.add(new org.ntrloc.graph.configuration.schema.mutation.DeleteBinaryLinkDefinitionMutation(perspective.linkId()));
            changes.add(type.name() + BINARY_LINK_LABEL + name + " removed");
        });
        return changes;
    }

    // A sent binary link made here, or brought up to date; what happened to it, if anything.
    private @Nullable String lendBinaryLink(UUID itemTypeId, LentBinaryLink link, @Nullable AdminBinaryLinkPerspectiveView current,
                                            List<DefinitionMutation> batch) {
        String accepts = acceptable(link.accepts());
        if (current == null) {
            batch.add(new org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation(
                    new org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation(itemTypeId, null,
                            link.name(), link.description(), link.minCardinality(), link.maxCardinality(), accepts), List.of(), List.of()));
            return " added";
        }
        if (Objects.equals(current.accepts(), accepts) && Objects.equals(Objects.toString(current.description(), ""), link.description())
                && Objects.equals(current.minCardinality(), link.minCardinality()) && Objects.equals(current.maxCardinality(), link.maxCardinality())) {
            return null;
        }
        batch.add(new org.ntrloc.graph.configuration.schema.mutation.UpdateBinaryLinkPerspectiveDefinitionMutation(current.id(),
                link.name(), link.description(), link.minCardinality(), link.maxCardinality(), accepts));
        return " changed";
    }

    // The type's display binary set to the binary link sent as it, if the type has it; what changed, if anything.
    private @Nullable String showDisplayBinary(UUID itemTypeId, @Nullable String displayBinary) {
        var now = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst().orElseThrow();
        UUID display = displayBinary == null || now.binaryLinks() == null || !now.binaryLinks().containsKey(displayBinary)
                ? null : now.binaryLinks().get(displayBinary).id();
        if (Objects.equals(display, now.displayBinaryPerspectiveId())) return null;
        schemaService.applyMutations(List.of(new org.ntrloc.graph.configuration.schema.mutation.SetDisplayBinaryMutation(itemTypeId, display)));
        return display == null ? ": no display binary" : ": shown by its " + displayBinary;
    }

    private @Nullable String acceptable(@Nullable String accepts) {
        if (accepts == null) return null;
        try {
            binaryRead.typesAccepted(accepts);
            return accepts;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** What was received through a binary link about to go, on the type's copies. */
    private void removeReceivedBinaryLinks(UUID itemTypeId, UUID perspectiveId, NtrlocPrincipal by) {
        for (UUID item : registerStore.itemIdsOfType(itemTypeId, Integer.MAX_VALUE)) {
            for (var link : binaryLinks.ofItem(item)) {
                if (!link.perspectiveId().equals(perspectiveId)) continue;
                origins.linkOrigin(link.linkId()).ifPresent(origin -> journal.removeBinaryLink(
                        new org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkRemoved(origin), by.id()));
            }
        }
    }

    /**
     * A proxy's links, before it goes: those received with it through the journal, this domain's own through the
     * ledger, as its facts. Returns how many item links went.
     */
    private int removeLinks(UUID proxy, NtrlocPrincipal by) {
        for (var link : binaryLinks.ofItem(proxy)) {
            origins.linkOrigin(link.linkId()).ifPresent(origin -> journal.removeBinaryLink(
                    new org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkRemoved(origin), by.id()));
        }
        List<ItemLinkMutation> linkDeletes = new ArrayList<>();
        int received = 0;
        for (var link : registerStore.findLinksForItem(proxy)) {
            var origin = origins.linkOrigin(link.linkId());
            if (origin.isPresent()) {
                journal.removeLink(new LinkRemoved(origin.get()), by.id());
                received++;
            } else {
                linkDeletes.add(new ItemLinkDeleteMutation(link.linkId()));
            }
        }
        if (!linkDeletes.isEmpty()) mutations.process(new MutationRequest(List.of(), linkDeletes), by);
        return received + linkDeletes.size();
    }

    /**
     * A link at the source between two items held here, held here too: made if it isn't yet, between their proxies, of
     * the lent link type the two perspectives belong to. Both items must be proxies from the link's own source, at
     * least one a copy (a link between placeholders stays the source's, reached there), and each perspective must be on
     * its item's type. Returns the local link id. Safe to repeat.
     *
     * @param linkOrigin the link's origin
     * @param itemA one end's local item
     * @param perspectiveA its perspective
     * @param itemB the other end's local item
     * @param perspectiveB its perspective
     * @param receiver the user the receiver writes as
     * @return the link's local id
     */
    public UUID receiveLink(ForeignOrigin linkOrigin, UUID itemA, UUID perspectiveA, UUID itemB, UUID perspectiveB, NtrlocPrincipal receiver) {
        var existing = origins.localLinkId(linkOrigin);
        if (existing.isPresent()) return existing.get();
        for (UUID item : List.of(itemA, itemB)) {
            String from = origins.itemOrigin(item).map(ForeignOrigin::source).orElse(null);
            if (!linkOrigin.source().equals(from)) {
                throw new IllegalArgumentException("Item " + item + " isn't held here from source '" + linkOrigin.source() + "'");
            }
        }
        UUID typeA = registerStore.findItemTypeId(itemA).orElseThrow();
        UUID typeB = registerStore.findItemTypeId(itemB).orElseThrow();
        if (!origins.isMaterialized(typeA) && !origins.isMaterialized(typeB)) {
            throw new IllegalArgumentException("Neither end of link " + linkOrigin.id() + " is held as a copy: its links are never held here");
        }
        UUID linkTypeA = perspectiveLink(typeA, perspectiveA);
        UUID linkTypeB = perspectiveLink(typeB, perspectiveB);
        if (!linkTypeA.equals(linkTypeB)) {
            throw new IllegalArgumentException("Perspectives " + perspectiveA + " and " + perspectiveB + " belong to different link types");
        }
        return journal.receiveLink(new LinkReceived(linkOrigin, linkTypeA, new RegisterLinkEndpoint(perspectiveA, itemA),
                new RegisterLinkEndpoint(perspectiveB, itemB)), receiver.id());
    }

    /**
     * receiveLink in the source's terms: each end by its item's origin and its perspective's name, as sent. Both items
     * must already be held here from that source.
     *
     * @param linkOrigin the link's origin
     * @param itemA one end's item, by its origin
     * @param perspectiveA its perspective's name
     * @param itemB the other end's item, by its origin
     * @param perspectiveB its perspective's name
     * @param receiver the user the receiver writes as
     * @return the link's local id
     */
    public UUID receiveLink(ForeignOrigin linkOrigin, ForeignOrigin itemA, String perspectiveA, ForeignOrigin itemB, String perspectiveB,
                            NtrlocPrincipal receiver) {
        UUID localA = held(itemA);
        UUID localB = held(itemB);
        return receiveLink(linkOrigin, localA, perspectiveNamed(localA, perspectiveA), localB, perspectiveNamed(localB, perspectiveB), receiver);
    }

    private UUID held(ForeignOrigin item) {
        return origins.localItemId(item).orElseThrow(() -> new IllegalArgumentException(
                "Item " + item.id() + " from source '" + item.source() + "' isn't held here"));
    }

    private UUID perspectiveNamed(UUID itemId, String name) {
        UUID typeId = registerStore.findItemTypeId(itemId).orElseThrow();
        var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow();
        var views = type.links() == null ? null : type.links().get(name);
        if (views == null || views.isEmpty()) {
            throw new IllegalArgumentException("Item type " + type.name() + " has no perspective '" + name + "'");
        }
        return views.getFirst().id();
    }

    /**
     * A copy holding a binary at its source, held here too: the copy's proxy linked to binaryId (received already, with
     * its content) through the binary link perspective of that name on its type. Made if it isn't yet; returns the
     * local link id. Safe to repeat.
     *
     * @param linkOrigin the binary link's origin
     * @param item the copy, by its origin
     * @param perspective the binary link's name
     * @param binaryId the binary, as received
     * @param receiver the user the receiver writes as
     * @return the link's local id
     */
    public UUID receiveBinaryLink(ForeignOrigin linkOrigin, ForeignOrigin item, String perspective, UUID binaryId, NtrlocPrincipal receiver) {
        var existing = origins.localLinkId(linkOrigin);
        if (existing.isPresent()) return existing.get();
        UUID proxy = held(item);
        if (!linkOrigin.source().equals(item.source())) {
            throw new IllegalArgumentException("Binary link " + linkOrigin.id() + " and item " + item.id() + " come from different sources");
        }
        UUID typeId = registerStore.findItemTypeId(proxy).orElseThrow();
        if (!origins.isMaterialized(typeId)) {
            throw new IllegalArgumentException("Item " + item.id() + " isn't held as a copy: its binaries are never held here");
        }
        var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow();
        var view = type.binaryLinks() == null ? null : type.binaryLinks().get(perspective);
        if (view == null) throw new IllegalArgumentException("Item type " + type.name() + " has no binary link '" + perspective + "'");
        return journal.receiveBinaryLink(new org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkReceived(linkOrigin, view.linkId(), view.id(),
                proxy, binaryId), receiver.id());
    }

    /**
     * A received binary link goes, its source having detached the binary. One that isn't here is already gone.
     *
     * @param linkOrigin the binary link's origin
     * @param receiver the user the receiver writes as
     */
    public void removeBinaryLink(ForeignOrigin linkOrigin, NtrlocPrincipal receiver) {
        if (origins.localLinkId(linkOrigin).isEmpty()) return;
        journal.removeBinaryLink(new org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkRemoved(linkOrigin), receiver.id());
    }

    /**
     * A received link goes, its source having removed it. One that isn't here is already gone.
     *
     * @param linkOrigin the link's origin
     * @param receiver the user the receiver writes as
     */
    public void removeLink(ForeignOrigin linkOrigin, NtrlocPrincipal receiver) {
        if (origins.localLinkId(linkOrigin).isEmpty()) return;
        journal.removeLink(new LinkRemoved(linkOrigin), receiver.id());
    }

    /** The link type a perspective of an item's type belongs to (its own, inherited, or from a trait). */
    private UUID perspectiveLink(UUID itemTypeId, UUID perspectiveId) {
        var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst().orElseThrow();
        return (type.links() == null ? Map.<String, List<org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView>>of()
                : type.links()).values().stream().flatMap(List::stream).filter(p -> p.id().equals(perspectiveId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Perspective " + perspectiveId + " isn't on item type " + type.name()))
                .linkId();
    }

    /**
     * What releasing a source would remove: its proxies, the links to them (this domain's own, in the ledger), its
     * lent types, and the link types defined on those (which go with them, ending any local type's links to them).
     *
     * @param source the source
     * @return what would be removed
     */
    public Release preview(String source) {
        List<UUID> proxies = origins.proxiesFrom(source);
        int links = proxies.stream().mapToInt(proxy -> registerStore.findLinksForItem(proxy).size()).sum();
        List<UUID> types = origins.lentTypesFrom(source);
        var schema = schemaService.getAdminSchema();
        List<String> typeNames = schema.items().stream().filter(t -> types.contains(t.id())).map(t -> t.name()).sorted().toList();
        List<UUID> traits = origins.lentTraitsFrom(source);
        List<String> removedNames = java.util.stream.Stream.concat(typeNames.stream(),
                schema.traits().stream().filter(t -> traits.contains(t.id())).map(t -> t.name())).sorted().toList();
        // Each link type touching a lent type, described from the other end where there is one ("Shelf holds Product").
        Map<UUID, String> linkTypes = new TreeMap<>();
        for (var item : schema.items()) {
            boolean lent = types.contains(item.id());
            if (item.links() == null) continue; // a type with no links has none, not an empty map
            item.links().forEach((perspective, ends) -> ends.forEach(end -> {
                List<String> targets = end.targets().stream().map(t -> t.name()).toList();
                if (lent || targets.stream().anyMatch(typeNames::contains)) {
                    String described = item.name() + " " + perspective + " " + String.join(", ", targets);
                    if (lent) linkTypes.putIfAbsent(end.linkId(), described);
                    else linkTypes.put(end.linkId(), described);
                }
            }));
        }
        return new Release(proxies.size(), links, removedNames, linkTypes.values().stream().sorted().toList());
    }

    /**
     * Gives back everything that came from a source, when this domain ends the relationship it came over: each proxy as
     * reclaim does (its links through the ledger, then the proxy, leaving a data-free ProxyReleased), then the lent
     * types, which are removed from the schema (as an ordinary removal, which can't be restored: they're still known as
     * lent). Lending, not giving: a borrower can always hand back what it borrowed.
     *
     * <p>Safe to repeat, and resumable: each proxy and each type is its own transaction, and whatever an interrupted
     * release left is what the next one does. Returns what it removed.
     *
     * @param source the source
     * @param releaser the user the receiver writes as
     * @return what was removed
     */
    public Release release(String source, NtrlocPrincipal releaser) {
        return LentSchemaGuard.receiving(() -> releaseReceived(source, releaser));
    }

    private Release releaseReceived(String source, NtrlocPrincipal releaser) {
        Release before = preview(source);
        for (UUID proxy : origins.proxiesFrom(source)) {
            removeLinks(proxy, releaser);
            origins.itemOrigin(proxy).ifPresent(origin -> journal.release(new ProxyReleased(origin), releaser.id()));
        }
        // Subtypes before their supertypes (a type with subtypes can't go), then the traits they were built on.
        var items = schemaService.getAdminSchema().items();
        Map<UUID, UUID> supertypes = new java.util.HashMap<>();
        items.forEach(t -> { if (t.supertypeId() != null) supertypes.put(t.id(), t.supertypeId()); });
        List<UUID> types = new ArrayList<>(origins.lentTypesFrom(source));
        types.sort(java.util.Comparator.comparingInt((UUID t) -> depth(t, supertypes)).reversed());
        for (UUID type : types) {
            journal.releaseType(type);
        }
        for (UUID trait : origins.lentTraitsFrom(source)) {
            journal.releaseTrait(trait);
        }
        return before;
    }

    private static int depth(UUID type, Map<UUID, UUID> supertypes) {
        int depth = 0;
        for (UUID t = supertypes.get(type); t != null && depth < 64; t = supertypes.get(t)) depth++;
        return depth;
    }

    /**
     * What a release removes: counts of proxies and of links to them, and the names of lent types and of link types.
     *
     * @param proxies how many proxies
     * @param links how many links to them
     * @param types the lent types' names
     * @param linkTypes the link types' names
     */
    public record Release(int proxies, int links, List<String> types, List<String> linkTypes) {
        /**
         * Whether nothing would be removed.
         *
         * @return whether it's empty
         */
        public boolean isEmpty() {
            return proxies == 0 && links == 0 && types.isEmpty();
        }
    }
}
