package org.ntrloc.peering;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminScalarPropertyDefinitionView;
import org.ntrloc.peering.PeeringRelationshipStore.OutboundStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Schema lending (§3): what a relationship lends is chosen when it's asked for (§11.12) -- per type, what's sent of its
 * items and whether the target may see them -- and queued when it's accepted, after a change (§11.13), and again at
 * startup: types first, then every link type whose ends are all lent. Properties with controlled lists don't go.
 *
 * <p>What the target may see (visibleTypes) is every item of a type lent with access, sent or not; lookups, searches and
 * binaries check that, and that a value's property is lent.
 *
 * <p>Backfill: what's created after a type is lent goes through the outbox observer; what already existed is queued here,
 * right after the type, and again at every startup, so an item committed while its type was being lent is caught then.
 */
class PeeringTypeLending implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringTypeLending.class);

    private final PeeringProperties properties;
    private final PeeringRelationshipStore relationships;
    private final SchemaService schemaService;
    private final PeeringOutbox outbox;
    private final PeeringOrigins origins;
    private final RegisterStoreReader register;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactions;
    private final org.ntrloc.graph.db.partition.binary.BinaryReadService binaries;
    private final org.ntrloc.graph.db.partition.register.BinaryLinkRegisterReader binaryLinks;

    PeeringTypeLending(PeeringProperties properties, PeeringRelationshipStore relationships, SchemaService schemaService, PeeringOutbox outbox,
                       PeeringOrigins origins, RegisterStoreReader register, ObjectMapper objectMapper, TransactionTemplate transactions,
                       org.ntrloc.graph.db.partition.binary.BinaryReadService binaries,
                       org.ntrloc.graph.db.partition.register.BinaryLinkRegisterReader binaryLinks) {
        this.binaries = binaries;
        this.binaryLinks = binaryLinks;
        this.origins = origins;
        this.properties = properties;
        this.relationships = relationships;
        this.schemaService = schemaService;
        this.outbox = outbox;
        this.register = register;
        this.objectMapper = objectMapper;
        this.transactions = transactions;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        transactions.executeWithoutResult(_ -> relationships.outbound(OutboundStatus.ACCEPTED).forEach(r -> lendOver(r.relationshipId())));
    }

    /** Queues each type not yet lent over this relationship, then the link types between them, then what hasn't been sent. Joins the caller's transaction. */
    void lendOver(UUID relationshipId) {
        lendTypes(relationshipId);
        backfill(relationshipId);
    }

    /**
     * What a relationship lends, one Lend per type, in §11.12's terms: as chosen when it was asked for, a pre-§11.12 choice
     * (types with links to follow) read as placeholders and referenced types, or (asked for before any choice) the
     * configured types as placeholders. Every one with access.
     */
    List<Delivery.Lend> lendsOf(UUID relationshipId) {
        List<Delivery.Lend> chosen = relationships.outbound(relationshipId).map(PeeringRelationshipStore.Outbound::lends).orElse(null);
        if (chosen == null) {
            return properties.lendTypes().stream().map(t -> new Delivery.Lend(t, Delivery.Send.PLACEHOLDER, true)).toList();
        }
        return normalized(chosen);
    }

    // A pre-§11.12 Lend (no send, links to follow): its type as placeholders, the types its links reach as referenced.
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

    /** The types (by id here) whose items the target may see over a relationship: every one lent with access. */
    Set<UUID> visibleTypes(UUID relationshipId) {
        Set<String> names = new HashSet<>();
        lendsOf(relationshipId).stream().filter(Delivery.Lend::accessible).forEach(l -> names.add(l.type()));
        Set<UUID> ids = new HashSet<>();
        schemaService.getAdminSchema().items().stream().filter(t -> names.contains(t.name())).forEach(t -> ids.add(t.id()));
        return ids;
    }

    /**
     * The perspectives the target may follow from each visible type (by id): those of lent link types, every type they
     * lead to visible too. Followed either way, since a link type's perspectives are on both its ends.
     */
    Map<UUID, Set<String>> followable(UUID relationshipId) {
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

    /** What may be lent: this domain's own types (never one lent to it), for the Peering screen's choices. */
    List<String> lendable() {
        return schemaService.getAdminSchema().items().stream()
                .filter(t -> !origins.isForeignType(t.id()) && !t.abstractType())
                .map(t -> t.name()).sorted().toList();
    }

    /**
     * Checks lends against this domain's schema and §11.12's rules, as an admin chose them: each type its own, once;
     * something sent or accessible; placeholders and referenced types (sent as nothing) accessible, since otherwise the
     * target could never see them. Copies (MATERIALIZED) may be sent with or without access; whether the target can hold
     * them is the target's to say, and it refuses a request or change lending copies it can't hold.
     */
    void validate(List<Delivery.Lend> lends) {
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

    // Copies bring what their type is a kind of (§9.7), so that can't also go as placeholders or referenced.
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

    /** What lending a type as copies brings with it (§9.7): its supertypes, nearest first, and the traits it and they are built on. */
    record Brought(List<String> supertypes, List<String> traits) {
    }

    /** What each lendable type would bring as copies, by name; only types that bring something are present. For the Peering screen. */
    Map<String, Brought> broughtByCopies() {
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

    private static AdminItemDefinitionView supertypeOf(AdminSchemaView schema, AdminItemDefinitionView type) {
        if (type.supertypeId() == null) return null;
        return schema.items().stream().filter(t -> t.id().equals(type.supertypeId())).findFirst().orElse(null);
    }

    // Reconciles what's been sent of each type (its last type message) with what the relationship lends now -- the same
    // at acceptance, at startup, and after a change (§11.13): placeholders newly sent go as TYPE_LENT; a type newly
    // referenced as TYPE_REACHABLE, or, if it was sent as placeholders, as TYPE_WITHDRAWN kept as referenced; a type no
    // longer lent at all as TYPE_WITHDRAWN. Then link types between lent types: any not sent yet, and any touching a type
    // just lent again (the target may have removed it with a withdrawn type; it makes each once).
    private void lendTypes(UUID relationshipId) {
        var schema = schemaService.getAdminSchema();
        var r = new Reconciliation(relationshipId, schema, outbox.typeStates(relationshipId), new HashSet<>(outbox.lentLinkTypes(relationshipId)),
                new HashSet<>(), new HashSet<>(), new ArrayList<>());
        for (Delivery.Lend lend : lendsOf(relationshipId)) {
            var type = schema.items().stream().filter(t -> t.name().equals(lend.type())).findFirst();
            if (type.isPresent()) reconcile(r, lend, type.get());
            else LOG.warn("Type {} is to be lent over {} but doesn't exist here", lend.type(), relationshipId);
        }
        withdrawUnlent(r);
        // Withdrawals go before anything lent (§9.7): a type that stops going flat may arrive next as a copy's supertype.
        r.lending().forEach(Runnable::run);
        lendLinkTypes(r);
    }

    // One reconciliation of what's sent over a relationship with what it lends: what's been sent of each type, and its
    // link types; the types lent now, and those lent again after being withdrawn; and what's to be lent, after withdrawals.
    private record Reconciliation(UUID relationshipId, AdminSchemaView schema, Map<UUID, PeeringOutbox.Sent> sent, Set<UUID> linkTypesSent,
                                  Set<UUID> lentHere, Set<UUID> lentAgain, List<Runnable> lending) {
    }

    private void reconcile(Reconciliation r, Delivery.Lend lend, AdminItemDefinitionView type) {
        r.lentHere().add(type.id());
        PeeringOutbox.Sent now = r.sent().get(type.id());
        if (lend.send() == Delivery.Send.PLACEHOLDER || lend.send() == Delivery.Send.MATERIALIZED) {
            sendItems(r, type, now, lend.send() == Delivery.Send.MATERIALIZED);
        } else if (now == PeeringOutbox.Sent.PLACEHOLDER) {
            withdraw(r.relationshipId(), type.id(), LentKind.REFERENCED);
            LOG.info("Withdrawing type {}'s items over relationship {}; still referenced", type.name(), r.relationshipId());
        } else if (now != PeeringOutbox.Sent.REFERENCED) {
            reference(r, type, now);
        } else {
            redefineIfChanged(r.relationshipId(), type, definitionOf(type), false, r.lending());
        }
    }

    // A type whose items are sent, as placeholders or copies.
    private void sendItems(Reconciliation r, AdminItemDefinitionView type, @org.springframework.lang.Nullable PeeringOutbox.Sent now, boolean copies) {
        PeeringOutbox.Sent wanted = copies ? PeeringOutbox.Sent.MATERIALIZED : PeeringOutbox.Sent.PLACEHOLDER;
        Delivery.LentType definition = copies ? copiesDefinitionOf(r.schema(), type) : definitionOf(type);
        if (now == wanted) {
            redefineIfChanged(r.relationshipId(), type, definition, copies, r.lending());
            return;
        }
        // Placeholders become copies, or copies placeholders: what's held there goes, and is sent again.
        if (now == PeeringOutbox.Sent.PLACEHOLDER || now == PeeringOutbox.Sent.MATERIALIZED) withdraw(r.relationshipId(), type.id(), null);
        String json = objectMapper.writeValueAsString(definition);
        r.lending().add(() -> outbox.enqueue(r.relationshipId(), copies ? Delivery.Kind.TYPE_MATERIALIZED : Delivery.Kind.TYPE_LENT, type.id(), null, json));
        if (now != null) r.lentAgain().add(type.id());
        LOG.info("Lending type {} over relationship {}, its items as {}", type.name(), r.relationshipId(), copies ? "copies" : "placeholders");
    }

    // A type sent as nothing, but seen: referenced at the target.
    private void reference(Reconciliation r, AdminItemDefinitionView type, @org.springframework.lang.Nullable PeeringOutbox.Sent now) {
        // Copies carry structure a referenced type doesn't (§9.7): what's held there goes, and it's lent again, flat.
        if (now == PeeringOutbox.Sent.MATERIALIZED) withdraw(r.relationshipId(), type.id(), null);
        String json = objectMapper.writeValueAsString(definitionOf(type));
        r.lending().add(() -> outbox.enqueue(r.relationshipId(), Delivery.Kind.TYPE_REACHABLE, type.id(), null, json));
        if (now != null) r.lentAgain().add(type.id());
        LOG.info("Lending type {} over relationship {}, referenced", type.name(), r.relationshipId());
    }

    private void withdraw(UUID relationshipId, UUID typeId, @org.springframework.lang.Nullable LentKind keptAs) {
        outbox.enqueue(relationshipId, Delivery.Kind.TYPE_WITHDRAWN, typeId, null,
                objectMapper.writeValueAsString(new Delivery.Withdrawal(keptAs == null ? null : keptAs.name())));
    }

    // Types sent before that the relationship no longer lends, and that are still here.
    private void withdrawUnlent(Reconciliation r) {
        Map<UUID, String> names = new HashMap<>();
        r.schema().items().forEach(t -> names.put(t.id(), t.name()));
        r.sent().forEach((id, now) -> {
            if (now != PeeringOutbox.Sent.WITHDRAWN && !r.lentHere().contains(id) && names.containsKey(id)) {
                withdraw(r.relationshipId(), id, null);
                LOG.info("Withdrawing type {} over relationship {}; no longer lent", names.get(id), r.relationshipId());
            }
        });
    }

    // Every link type whose ends are all lent, after the types, so the target has them when it makes the link type: any
    // not sent yet, and any touching a type just lent again (the target may have removed it with a withdrawn type).
    private void lendLinkTypes(Reconciliation r) {
        Map<String, UUID> ids = new HashMap<>();
        r.schema().items().forEach(t -> ids.put(t.name(), t.id()));
        Set<UUID> toSend = new java.util.LinkedHashSet<>(); // a link type is seen from each of its ends: sent once
        for (var type : r.schema().items()) {
            if (!r.lentHere().contains(type.id()) || type.links() == null) continue;
            type.links().values().forEach(views -> views.forEach(view -> {
                boolean allLent = view.targets().stream().allMatch(t -> r.lentHere().contains(ids.get(t.name())));
                boolean again = r.lentAgain().contains(type.id()) || view.targets().stream().anyMatch(t -> r.lentAgain().contains(ids.get(t.name())));
                if (allLent && (!r.linkTypesSent().contains(view.linkId()) || again)) toSend.add(view.linkId());
            }));
        }
        for (UUID linkId : toSend) {
            outbox.enqueue(r.relationshipId(), Delivery.Kind.LINK_TYPE_LENT, linkId, null, objectMapper.writeValueAsString(linkDefinitionOf(r.schema(), linkId)));
            LOG.info("Lending link type {} over relationship {}", linkId, r.relationshipId());
        }
    }

    // A type lent as it was, whose definition has changed since it was last sent (§9.8): sent again, whole, after any
    // withdrawals. Copies go again too, with their values as they are now, so a new property's arrive.
    private void redefineIfChanged(UUID relationshipId, AdminItemDefinitionView type, Delivery.LentType now, boolean copies, List<Runnable> lending) {
        var last = outbox.lastDefinition(relationshipId, type.id()).map(json -> objectMapper.readValue(json, Delivery.LentType.class));
        if (last.isPresent() && last.get().equals(now)) return;
        String definition = objectMapper.writeValueAsString(now);
        lending.add(() -> {
            outbox.enqueue(relationshipId, Delivery.Kind.TYPE_REDEFINED, type.id(), null, definition);
            if (!copies) return;
            Set<UUID> sentItems = outbox.sentItems(relationshipId);
            register.itemIdsOfType(type.id(), Integer.MAX_VALUE).stream().filter(sentItems::contains)
                    .forEach(item -> outbox.enqueue(relationshipId, Delivery.Kind.ITEM_UPDATED, type.id(), item, null));
        });
        LOG.info("Type {} changed since it was lent over relationship {}; sending it again", type.name(), relationshipId);
    }

    /** A schema change here may change what's lent (§9.8): each accepted relationship's lent types are checked again. */
    @org.springframework.context.event.EventListener
    public void onSchemaApplied(org.ntrloc.graph.db.partition.schema.event.SchemaAppliedEvent event) {
        transactions.executeWithoutResult(_ -> relationships.outbound(OutboundStatus.ACCEPTED).forEach(r -> lendTypes(r.relationshipId())));
    }

    // Every perspective of the link type, on the type that defines it (not again on its subtypes).
    private static Delivery.LentLinkType linkDefinitionOf(org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView schema, UUID linkId) {
        Map<UUID, Delivery.LentPerspective> perspectives = new java.util.LinkedHashMap<>();
        for (var type : schema.items()) {
            if (type.links() == null) continue;
            type.links().forEach((name, views) -> views.stream().filter(v -> v.linkId().equals(linkId))
                    .forEach(v -> perspectives.putIfAbsent(v.id(), new Delivery.LentPerspective(type.id(), name, v.description(),
                            v.minCardinality(), v.maxCardinality()))));
        }
        return new Delivery.LentLinkType(List.copyOf(perspectives.values()));
    }

    private void backfill(UUID relationshipId) {
        Set<UUID> sent = outbox.sentItems(relationshipId);
        Map<UUID, UUID> copied = new java.util.LinkedHashMap<>(); // item -> type: copies sent now, settled after what goes with them
        var liveTypes = schemaService.getAdminSchema().items().stream().map(t -> t.id()).collect(java.util.stream.Collectors.toSet());
        for (var lent : outbox.lentTypes(relationshipId).entrySet()) {
            UUID type = lent.getKey();
            if (liveTypes.contains(type)) backfillItemsOf(relationshipId, type, lent.getValue(), sent, copied);
        }
        backfillLinks(relationshipId);
        backfillBinaryLinks(relationshipId);
        copied.forEach((item, type) -> outbox.enqueueSettled(relationshipId, type, item));
    }

    // A lent type's items not sent yet; each copy among them is added to copied.
    private void backfillItemsOf(UUID relationshipId, UUID type, PeeringOutbox.Sent sentAs, Set<UUID> sent, Map<UUID, UUID> copied) {
        boolean asCopies = sentAs == PeeringOutbox.Sent.MATERIALIZED;
        Delivery.Kind kind = asCopies ? Delivery.Kind.ITEM_COPIED : Delivery.Kind.ITEM_CREATED;
        int queued = 0;
        for (UUID item : register.itemIdsOfType(type, Integer.MAX_VALUE)) {
            if (!sent.contains(item)) {
                outbox.enqueue(relationshipId, kind, type, item, asCopies ? PeeringOutbox.ARRIVING : null);
                if (asCopies) copied.put(item, type);
                queued++;
            }
        }
        if (queued > 0) LOG.info("Queued {} existing item(s) of type {} over relationship {}", queued, type, relationshipId);
    }

    // The binaries copies already hold, not held there yet (§9.10).
    private void backfillBinaryLinks(UUID relationshipId) {
        var lentTypes = outbox.lentTypes(relationshipId);
        if (!lentTypes.containsValue(PeeringOutbox.Sent.MATERIALIZED)) return;
        Set<UUID> held = outbox.sentBinaryLinks(relationshipId);
        int queued = 0;
        for (UUID item : outbox.sentItems(relationshipId)) {
            UUID type = register.findItemTypeId(item).orElse(null);
            if (type == null || lentTypes.get(type) != PeeringOutbox.Sent.MATERIALIZED) continue;
            for (var link : binaryLinks.ofItem(item)) {
                if (held.contains(link.linkId())) continue;
                outbox.enqueueBinaryLink(relationshipId, type, link.linkId(), item, link.perspectiveId(), link.binaryId());
                sendDerived(relationshipId, type, link.binaryId());
                queued++;
            }
        }
        if (queued > 0) LOG.info("Queued {} existing binary link(s) over relationship {}", queued, relationshipId);
    }

    /** A copy's binary link as it's sent (§9.10): its binary as it's described now. Null if the binary's gone. */
    @org.springframework.lang.Nullable Delivery.SentBinary sentBinaryLink(PeeringOutbox.BinaryLinkEnds ends) {
        String perspective = null;
        UUID typeId = register.findItemTypeId(ends.itemId()).orElse(null);
        var type = typeId == null ? null : schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElse(null);
        if (type != null && type.binaryLinks() != null) {
            perspective = type.binaryLinks().entrySet().stream().filter(e -> e.getValue().id().equals(ends.perspectiveId()))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
        }
        return sentBinary(ends.itemId(), perspective, ends.binaryId());
    }

    /** A binary as it's described now, for BINARY_DESCRIBED and content pushes. Null if it's gone. */
    @org.springframework.lang.Nullable Delivery.SentBinary sentBinary(@org.springframework.lang.Nullable UUID itemId,
                                                                    @org.springframework.lang.Nullable String perspective, UUID binaryId) {
        var stored = binaries.binary(binaryId).orElse(null);
        if (stored == null) return null;
        Map<String, Object> metadata = stored.metadata() == null ? Map.of() : stored.metadata();
        return new Delivery.SentBinary(itemId, perspective, binaryId, stored.sha256(), stored.md5(), stored.length(), stored.mimeType(),
                new org.ntrloc.graph.db.partition.binary.BinaryWriteService.Description(binaries.typeName(binaryId).orElse(null),
                        binaries.knownProperties(binaryId), asMap(metadata.get(org.ntrloc.graph.db.partition.binary.ProjectedBinary.EXTRACTED)),
                        asMap(metadata.get(org.ntrloc.graph.db.partition.binary.ProjectedBinary.CALCULATED))),
                provenanceOf(stored.provenance()));
    }

    // How a derived binary was made (§9.11), with what it was made from, and that one's content if it's an original. A
    // binary received from elsewhere and lent on doesn't pass on where it was received from.
    private @org.springframework.lang.Nullable Delivery.SentProvenance provenanceOf(org.ntrloc.graph.db.partition.binary.BinaryProvenance provenance) {
        if (!(provenance instanceof org.ntrloc.graph.db.partition.binary.BinaryProvenance.MadeBySystem made) || made.madeFrom() == null) return null;
        Map<String, Object> parameters = new java.util.LinkedHashMap<>(made.parameters());
        parameters.keySet().removeIf(k -> k.startsWith("peering."));
        var from = binaries.binary(made.madeFrom()).orElse(null);
        boolean original = from != null && !(from.provenance() instanceof org.ntrloc.graph.db.partition.binary.BinaryProvenance.MadeBySystem m && m.madeFrom() != null);
        return new Delivery.SentProvenance(made.tool(), made.version(), made.profile(), parameters, made.madeFrom(),
                original ? from.sha256() : null, original ? from.md5() : null, original ? from.length() : null);
    }

    /**
     * Everything linked, directly or through other links, to a binary held at the target (§9.11), queued where it hasn't
     * been: each link, nearest first, so a binary goes before what's made from it. Joins the caller's transaction.
     */
    void sendDerived(UUID relationshipId, UUID typeId, UUID binaryId) {
        Set<UUID> sent = new java.util.HashSet<>(outbox.sentDerivations(relationshipId));
        Set<UUID> seen = new java.util.HashSet<>(Set.of(binaryId));
        java.util.ArrayDeque<UUID> next = new java.util.ArrayDeque<>(List.of(binaryId));
        while (!next.isEmpty()) {
            UUID binary = next.poll();
            for (var link : binaries.linksOf(binary)) {
                if (sent.add(link.linkId())) outbox.enqueueDerivation(relationshipId, typeId, link.linkId(), binary, link.otherBinaryId());
                if (seen.add(link.otherBinaryId())) next.add(link.otherBinaryId());
            }
        }
    }

    /** A link between binaries as it's sent (§9.11): both ends as they're described now. Null if it's gone. */
    @org.springframework.lang.Nullable Delivery.SentDerivation sentDerivation(UUID linkId, PeeringOutbox.DerivationEnds ends) {
        var link = binaries.linksOf(ends.binaryA()).stream().filter(l -> l.linkId().equals(linkId)).findFirst().orElse(null);
        if (link == null) return null;
        Delivery.SentBinary a = sentBinary(null, null, ends.binaryA());
        Delivery.SentBinary b = sentBinary(null, null, link.otherBinaryId());
        if (a == null || b == null) return null;
        return new Delivery.SentDerivation(a, link.perspective(), b, link.otherPerspective(), link.properties());
    }

    /** The system linked two binaries: sent wherever either is held, with whatever's linked to the other (§9.11). */
    @org.springframework.context.event.EventListener
    public void onBinaryLinked(org.ntrloc.graph.db.partition.binary.event.BinaryLinked event) {
        transactions.executeWithoutResult(_ -> relationships.outbound(OutboundStatus.ACCEPTED).forEach(r -> {
            var type = outbox.typeHoldingBinary(r.relationshipId(), event.binaryA()).or(() -> outbox.typeHoldingBinary(r.relationshipId(), event.binaryB()));
            type.ifPresent(t -> sendDerived(r.relationshipId(), t, outbox.typeHoldingBinary(r.relationshipId(), event.binaryA()).isPresent()
                    ? event.binaryA() : event.binaryB()));
        }));
    }

    @org.springframework.context.event.EventListener
    public void onBinaryUnlinked(org.ntrloc.graph.db.partition.binary.event.BinaryUnlinked event) {
        transactions.executeWithoutResult(_ -> relationships.outbound(OutboundStatus.ACCEPTED).forEach(r ->
                outbox.typeOfSentDerivation(r.relationshipId(), event.linkId()).ifPresent(type ->
                        outbox.enqueue(r.relationshipId(), Delivery.Kind.DERIVED_UNLINKED, type, event.linkId(), null))));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    /** A binary's bytes, to push. Empty if it's gone. */
    java.util.Optional<java.io.InputStream> binaryContent(UUID binaryId) throws java.io.IOException {
        return binaries.content(binaryId).map(org.ntrloc.graph.db.partition.binary.BinaryContentStream::stream);
    }

    /** A binary's description changed (extraction finished, say): sent again wherever a copy holds it (§9.10). */
    @org.springframework.context.event.EventListener
    public void onBinaryDescribed(org.ntrloc.graph.db.partition.binary.event.BinaryDescribed event) {
        transactions.executeWithoutResult(_ -> relationships.outbound(OutboundStatus.ACCEPTED).forEach(r ->
                outbox.typeHoldingBinary(r.relationshipId(), event.binaryId()).ifPresent(type ->
                        outbox.enqueue(r.relationshipId(), Delivery.Kind.BINARY_DESCRIBED, type, event.binaryId(), null))));
    }

    // The links already there between items sent, at least one as a copy, of link types lent, not held there yet (§9.9).
    private void backfillLinks(UUID relationshipId) {
        var lentTypes = outbox.lentTypes(relationshipId);
        if (!lentTypes.containsValue(PeeringOutbox.Sent.MATERIALIZED)) return;
        Set<UUID> lentLinkTypes = outbox.lentLinkTypes(relationshipId);
        if (lentLinkTypes.isEmpty()) return;
        Set<UUID> sent = outbox.sentItems(relationshipId);
        Set<UUID> held = new java.util.HashSet<>(outbox.sentLinks(relationshipId));
        int queued = 0;
        for (UUID item : sent) {
            UUID type = register.findItemTypeId(item).orElse(null);
            if (type != null && lentTypes.get(type) == PeeringOutbox.Sent.MATERIALIZED) {
                queued += backfillLinksOf(relationshipId, item, lentTypes, lentLinkTypes, sent, held);
            }
        }
        if (queued > 0) LOG.info("Queued {} existing link(s) over relationship {}", queued, relationshipId);
    }

    // A copy's links to other items sent, not held there yet; how many were queued.
    private int backfillLinksOf(UUID relationshipId, UUID copy, Map<UUID, PeeringOutbox.Sent> lentTypes, Set<UUID> lentLinkTypes,
                                Set<UUID> sent, Set<UUID> held) {
        int queued = 0;
        for (var linked : register.findLinksForItem(copy)) {
            if (held.contains(linked.linkId()) || !sent.contains(linked.connectedItemId())) continue;
            if (backfillLink(relationshipId, lentTypes, lentLinkTypes, linked.linkId(), linked.connectedItemId())) {
                held.add(linked.linkId());
                queued++;
            }
        }
        return queued;
    }

    // Queues a link from a copy to an item sent too, if its other end's type and its own type are lent; whether it did.
    private boolean backfillLink(UUID relationshipId, Map<UUID, PeeringOutbox.Sent> lentTypes, Set<UUID> lentLinkTypes, UUID linkId, UUID otherItem) {
        UUID otherType = register.findItemTypeId(otherItem).orElse(null);
        UUID linkType = register.findLinkTypeId(linkId).orElse(null);
        if (otherType == null || !lentTypes.containsKey(otherType) || linkType == null || !lentLinkTypes.contains(linkType)) return false;
        var ends = register.findLinkEndpoints(linkId);
        if (ends.size() != 2) return false;
        outbox.enqueueLink(relationshipId, linkType, linkId, new PeeringOutbox.LinkEnds(ends.get(0).itemId(),
                ends.get(0).perspectiveId(), ends.get(1).itemId(), ends.get(1).perspectiveId()));
        return true;
    }

    /** A link as it's sent (§9.9): its ends' perspectives by name, as they are now. */
    Delivery.SentLink sentLink(PeeringOutbox.LinkEnds ends) {
        Map<UUID, String> names = new HashMap<>();
        for (var type : schemaService.getAdminSchema().items()) {
            if (type.links() != null) type.links().forEach((name, views) -> views.forEach(v -> names.putIfAbsent(v.id(), name)));
        }
        return new Delivery.SentLink(ends.itemA(), names.get(ends.perspectiveA()), ends.itemB(), names.get(ends.perspectiveB()));
    }

    /**
     * An item's values as they are now, for its copy: each lent property's, by name. Empty for an item that's gone, or a
     * type that is.
     */
    Map<String, Object> lentValues(UUID typeId, UUID itemId) {
        var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst();
        if (type.isEmpty() || register.findItemTypeId(itemId).isEmpty()) return Map.of();
        Map<UUID, String> names = new HashMap<>();
        lentProperties(type.get()).forEach(p -> names.put(p.id(), p.name()));
        Map<String, Object> values = new LinkedHashMap<>();
        register.currentPropertiesById(itemId, typeId).forEach((id, value) -> {
            if (names.containsKey(id) && value != null) values.put(names.get(id), value);
        });
        return values;
    }

    // A type as sent as copies (§9.7): its own lent properties, its display-label pattern, its supertype (the same way, up
    // the chain) and its traits. A supertype or trait goes with every lent property it has, so one shared by several
    // types holds the union of what they lend.
    private static Delivery.LentType copiesDefinitionOf(AdminSchemaView schema, AdminItemDefinitionView type) {
        var own = lentProperties(type).filter(p -> p.definedIn() == null).map(PeeringTypeLending::lentProperty).toList();
        var supertype = supertypeOf(schema, type);
        List<Delivery.LentTrait> traits = type.traits().stream()
                .map(ref -> schema.traits().stream().filter(t -> t.id().equals(ref.id())).findFirst().orElseThrow())
                .map(t -> new Delivery.LentTrait(t.id(), t.name(), t.description(),
                        t.properties().stream().filter(p -> p.controlledListId() == null).map(PeeringTypeLending::lentProperty).toList()))
                .toList();
        // Its own binary links (§9.10), and its display binary by name (its own or inherited).
        List<org.ntrloc.graph.peering.LentBinaryLink> binaryLinks = new java.util.ArrayList<>();
        String displayBinary = null;
        if (type.binaryLinks() != null) {
            for (var entry : new java.util.TreeMap<>(type.binaryLinks()).entrySet()) {
                var v = entry.getValue();
                if (v.definedIn() == null) binaryLinks.add(new org.ntrloc.graph.peering.LentBinaryLink(entry.getKey(),
                        java.util.Objects.toString(v.description(), ""), v.minCardinality(), v.maxCardinality(), v.accepts()));
                if (v.id().equals(type.displayBinaryPerspectiveId())) displayBinary = entry.getKey();
            }
        }
        return new Delivery.LentType(type.name(), type.description(), own, type.displayLabelPattern(),
                supertype == null ? null : new Delivery.LentSupertype(supertype.id(), copiesDefinitionOf(schema, supertype)), traits,
                binaryLinks, displayBinary);
    }

    private static Delivery.LentProperty lentProperty(org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView p) {
        return new Delivery.LentProperty(p.name(), p.description(), p.type().name(), p.cardinality().name(), p.usage().name(), p.id());
    }

    private static Delivery.LentType definitionOf(AdminItemDefinitionView type) {
        var lent = lentProperties(type)
                .map(PeeringTypeLending::lentProperty)
                .toList();
        return new Delivery.LentType(type.name(), type.description(), lent);
    }

    /** The names of the properties a type lends: what a lookup may answer with. Empty for a type that doesn't exist. */
    Set<String> lentPropertyNames(UUID typeId) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst()
                .map(type -> lentProperties(type).map(p -> p.name()).collect(java.util.stream.Collectors.toSet()))
                .orElse(Set.of());
    }

    // Properties without controlled lists go, for now. Binaries aren't properties: binary links aren't lent yet, and a
    // type's display binary comes with each item a lookup answers (PeeringLookups).
    private static java.util.stream.Stream<? extends org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView> lentProperties(
            AdminItemDefinitionView type) {
        return type.properties().stream().filter(p -> p.controlledListId() == null);
    }
}
