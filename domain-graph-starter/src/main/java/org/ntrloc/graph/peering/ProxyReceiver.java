package org.ntrloc.graph.peering;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.TreeMap;

import org.ntrloc.graph.db.coordinator.JournalRegisterCoordinator;
import org.ntrloc.graph.db.partition.journal.ProxyReceived;
import org.ntrloc.graph.db.partition.journal.ProxyReclaimed;
import org.ntrloc.graph.db.partition.journal.ProxyReleased;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.journal.ProxyUpdated;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.mutation.ItemLinkDeleteMutation;
import org.ntrloc.graph.mutation.ItemLinkMutation;
import org.ntrloc.graph.mutation.MutationRequest;
import org.ntrloc.graph.mutation.MutationRequestProcessor;
import org.ntrloc.graph.principal.NtrlocPrincipal;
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

    private final JournalRegisterCoordinator journal;
    private final PeeringOrigins origins;
    private final RegisterStoreReader registerStore;
    private final MutationRequestProcessor mutations;
    private final SchemaService schemaService;

    public ProxyReceiver(JournalRegisterCoordinator journal, PeeringOrigins origins, RegisterStoreReader registerStore,
                         MutationRequestProcessor mutations, SchemaService schemaService) {
        this.journal = journal;
        this.origins = origins;
        this.registerStore = registerStore;
        this.mutations = mutations;
        this.schemaService = schemaService;
    }

    /**
     * The local item type a peer lends (§3, schema lending): made if it isn't here yet, from the peer's definition of
     * it, and marked as lent so it's read-only here. Returns the local type id. A local type already using the name
     * fails it: the two domains' names collide, and that's for an admin to resolve, not to be guessed at.
     */
    public UUID receiveLentType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition) {
        return receiveLentType(typeOrigin, definition, LentKind.PLACEHOLDER);
    }

    /**
     * As receiveLentType(typeOrigin, definition), held here as kind says (§11.12): REFERENCED for a type whose items are
     * never held here, lent for its definition alone, so projections can read and search its items at their source.
     */
    public UUID receiveLentType(ForeignOrigin typeOrigin, CreateItemDefinitionMutation definition, LentKind kind) {
        var existing = origins.localTypeId(typeOrigin);
        if (existing.isEmpty()) return journal.receiveType(typeOrigin, definition, kind);
        UUID typeId = existing.get();
        boolean live = schemaService.getAdminSchema().items().stream().anyMatch(t -> t.id().equals(typeId));
        if (!live) return journal.receiveTypeAgain(typeOrigin, definition, kind); // withdrawn (§11.13), now lent again
        // Lent again as something else (§11.13): a referenced type now sent as placeholders or copies. Anything else
        // comes as a withdrawal first, which removes its proxies.
        if (kind != LentKind.REFERENCED && origins.isReferenced(typeId)) journal.changeKind(typeId, kind);
        return typeId;
    }

    /**
     * A lent type is withdrawn (§11.13): its items are no longer sent here. Its proxies go as release removes them (links
     * through the ledger first). keptAs REFERENCED: the type stays, its items read and searched at their source; null:
     * it isn't lent at all any more, and goes from the schema, with the link types on it (still known as lent; lending
     * it again makes it anew). Safe to repeat. Returns what it removed.
     */
    public Release withdraw(ForeignOrigin typeOrigin, @Nullable LentKind keptAs, NtrlocPrincipal releaser) {
        var typeId = origins.localTypeId(typeOrigin);
        if (typeId.isEmpty() || schemaService.getAdminSchema().items().stream().noneMatch(t -> t.id().equals(typeId.get()))) {
            return new Release(0, 0, List.of(), List.of());
        }
        Set<UUID> ofType = new HashSet<>(registerStore.itemIdsOfType(typeId.get(), Integer.MAX_VALUE));
        List<UUID> proxies = origins.proxiesFrom(typeOrigin.source()).stream().filter(ofType::contains).toList();
        int links = 0;
        for (UUID proxy : proxies) {
            List<ItemLinkMutation> linkDeletes = registerStore.findLinksForItem(proxy).stream()
                    .<ItemLinkMutation>map(link -> new ItemLinkDeleteMutation(link.linkId()))
                    .toList();
            links += linkDeletes.size();
            if (!linkDeletes.isEmpty()) {
                mutations.process(new MutationRequest(List.of(), linkDeletes), releaser);
            }
            origins.itemOrigin(proxy).ifPresent(origin -> journal.release(new ProxyReleased(origin), releaser.id()));
        }
        String name = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId.get())).findFirst()
                .map(t -> t.name()).orElse(typeId.get().toString());
        if (keptAs != null) {
            journal.changeKind(typeId.get(), keptAs);
            return new Release(proxies.size(), links, List.of(), List.of());
        }
        journal.releaseType(typeId.get());
        return new Release(proxies.size(), links, List.of(name), List.of());
    }

    /**
     * A link type between two lent types from the same source, as lent with them: its perspectives name local (lent)
     * type ids. Made once; one whose first perspective already exists on its type is taken to be here already. It goes
     * with its types when they're released. No links of it are ever held here: they're reached at the source.
     */
    public void receiveLentLinkType(CreateLinkDefinitionMutation definition) {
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

    /** New values for some of a proxy's properties, by local property id. Only for a copy (its type MATERIALIZED). */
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
     */
    public void reclaim(ForeignOrigin origin, NtrlocPrincipal receiver) {
        var proxy = origins.localItemId(origin);
        if (proxy.isEmpty()) return;
        List<ItemLinkMutation> linkDeletes = registerStore.findLinksForItem(proxy.get()).stream()
                .<ItemLinkMutation>map(link -> new ItemLinkDeleteMutation(link.linkId()))
                .toList();
        if (!linkDeletes.isEmpty()) {
            mutations.process(new MutationRequest(List.of(), linkDeletes), receiver);
        }
        journal.reclaim(new ProxyReclaimed(origin), receiver.id());
    }

    /**
     * What releasing a source would remove: its proxies, the links to them (this domain's own, in the ledger), its
     * lent types, and the link types defined on those (which go with them, ending any local type's links to them).
     */
    public Release preview(String source) {
        List<UUID> proxies = origins.proxiesFrom(source);
        int links = proxies.stream().mapToInt(proxy -> registerStore.findLinksForItem(proxy).size()).sum();
        List<UUID> types = origins.lentTypesFrom(source);
        var schema = schemaService.getAdminSchema();
        List<String> typeNames = schema.items().stream().filter(t -> types.contains(t.id())).map(t -> t.name()).sorted().toList();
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
        return new Release(proxies.size(), links, typeNames, linkTypes.values().stream().sorted().toList());
    }

    /**
     * Gives back everything that came from a source, when this domain ends the relationship it came over: each proxy as
     * reclaim does (its links through the ledger, then the proxy, leaving a data-free ProxyReleased), then the lent
     * types, which are removed from the schema (as an ordinary removal, which can't be restored: they're still known
     * as lent). Lending, not giving (§6): a borrower can always hand back what it borrowed.
     *
     * <p>Safe to repeat, and resumable: each proxy and each type is its own transaction, and whatever an interrupted
     * release left is what the next one does. Returns what it removed.
     */
    public Release release(String source, NtrlocPrincipal releaser) {
        Release before = preview(source);
        for (UUID proxy : origins.proxiesFrom(source)) {
            List<ItemLinkMutation> linkDeletes = registerStore.findLinksForItem(proxy).stream()
                    .<ItemLinkMutation>map(link -> new ItemLinkDeleteMutation(link.linkId()))
                    .toList();
            if (!linkDeletes.isEmpty()) {
                mutations.process(new MutationRequest(List.of(), linkDeletes), releaser);
            }
            origins.itemOrigin(proxy).ifPresent(origin -> journal.release(new ProxyReleased(origin), releaser.id()));
        }
        for (UUID type : origins.lentTypesFrom(source)) {
            journal.releaseType(type);
        }
        return before;
    }

    /** What a release removes: counts of proxies and of links to them, and the names of lent types and of link types. */
    public record Release(int proxies, int links, List<String> types, List<String> linkTypes) {
        public boolean isEmpty() {
            return proxies == 0 && links == 0 && types.isEmpty();
        }
    }
}
