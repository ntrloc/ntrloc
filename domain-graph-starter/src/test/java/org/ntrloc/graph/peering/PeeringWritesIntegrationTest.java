package org.ntrloc.graph.peering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.partition.journal.JournalStoreReader;
import org.ntrloc.graph.db.partition.journal.ProxyReceived;
import org.ntrloc.graph.db.partition.journal.ProxyReclaimed;
import org.ntrloc.graph.db.partition.journal.ProxyReleased;
import org.ntrloc.graph.db.partition.schema.SchemaRemovals;
import org.ntrloc.graph.db.partition.schema.definition.mutation.RestoreDefinitionMutation;
import org.ntrloc.graph.db.partition.journal.ProxyUpdated;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerStoreReader;
import org.ntrloc.graph.db.partition.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.db.partition.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.PropertyCardinality;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.db.partition.schema.definition.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.mutation.ExistingItemReference;
import org.ntrloc.graph.mutation.ItemCreateMutation;
import org.ntrloc.graph.mutation.ItemDeleteMutation;
import org.ntrloc.graph.mutation.ItemUpdateMutation;
import org.ntrloc.graph.mutation.ItemLinkCreateMutation;
import org.ntrloc.graph.mutation.MutationRequest;
import org.ntrloc.graph.mutation.MutationRequestProcessor;
import org.ntrloc.graph.mutation.MutationValidationException;
import org.ntrloc.graph.mutation.ValidationError;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.ntrloc.graph.principal.TestPrincipals;
import org.ntrloc.graph.projection.ProjectionEngine;
import org.springframework.beans.factory.annotation.Autowired;

// The peering framework's write side, as a peering implementation uses it. Proxies live in the journal, not the ledger:
// ProxyReceiver is the only way they're made, changed or removed; MutationRequestProcessor refuses every write to one
// (admins included); links to proxies are ordinary, ledgered local facts; and commit observers hear only of this
// domain's own changes. Tested as an admin only (docs/domain-peering-design-summary.md §11.5 defers non-admins).
class PeeringWritesIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private ProxyReceiver receiver;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private PeeringOrigins origins;

    @Autowired
    private PeeringOriginWriter originWriter;

    @Autowired
    private LedgerStoreReader ledger;

    @Autowired
    private JournalStoreReader journal;

    @Autowired
    private ProjectionEngine projectionEngine;

    @Autowired
    private RecordingPeeringObserver observer;

    @Autowired
    private UserStore userStore;

    @Autowired
    private SchemaRemovals schemaRemovals;

    private NtrlocPrincipal admin;
    private String productType;
    private UUID productTypeId;
    private UUID namePropertyId;
    private String shelfType;
    private UUID shelfTypeId;
    private static final String HOLDS = "holds";

    @BeforeEach
    void setUp() {
        var user = userStore.createUser("Peering Admin", "peering-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        productType = "Product-" + suffix;
        shelfType = "Shelf-" + suffix;
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation(productType, "lent by the product domain",
                        List.of(new CreatePropertyDefinitionMutation("name", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                                PropertyUsage.OPTIONAL, false)), null, false, null),
                new CreateItemDefinitionMutation(shelfType, "local", List.of(), null, false, null)));
        var product = schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(productType)).findFirst().orElseThrow();
        productTypeId = product.id();
        namePropertyId = product.properties().stream().filter(p -> p.name().equals("name")).findFirst().orElseThrow().id();
        shelfTypeId = typeId(shelfType);
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(shelfTypeId, HOLDS, "d", 0, null),
                new CreatePerspectiveDefinitionMutation(productTypeId, "heldOn", "d", 0, null)))));
        // Held as copies, so its proxies may carry values (placeholdersRefuseValues: a placeholder type's may not).
        originWriter.recordTypeOrigin(productTypeId, new ForeignOrigin("product", UUID.randomUUID()), LentKind.MATERIALIZED);
        observer.start();
    }

    @AfterEach
    void tearDown() {
        observer.stop();
    }

    // ---- Receiving ----

    @Test
    void aReceivedProxyIsAnItemWithItsOrigin_journaledNotLedgered_andUnheardByObservers() {
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());

        UUID proxy = receiver.receive(origin, productTypeId, Map.of(namePropertyId, "Widget"), admin);

        assertThat(origins.itemOrigin(proxy)).contains(origin);
        assertThat(projectionEngine.projectOne(productTypeId, proxy).orElseThrow().properties())
                .containsEntry("name", "Widget");
        assertThat(journal.readOriginStream(origin)).containsExactly(new ProxyReceived(origin, productTypeId, Map.of(namePropertyId, "Widget")));
        assertThat(ledger.readItemStream(proxy)).isEmpty();
        assertThat(observer.committed()).isEmpty();
    }

    @Test
    void anEmptyProxyIsAnItemWithNoProperties() {
        UUID proxy = receiver.receive(new ForeignOrigin("product", UUID.randomUUID()), productTypeId, Map.of(), admin);

        assertThat(projectionEngine.projectOne(productTypeId, proxy).orElseThrow().properties()).isEmpty();
    }

    @Test
    void receivingTheSameItemAgainReturnsTheSameProxy() {
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        UUID proxy = receiver.receive(origin, productTypeId, Map.of(), admin);

        assertThat(receiver.receive(origin, productTypeId, Map.of(), admin)).isEqualTo(proxy);
        assertThat(journal.readOriginStream(origin)).hasSize(1);
    }

    @Test
    void aProxyMustBeOfATypeLentByItsOwnDomain() {
        assertThatThrownBy(() -> receiver.receive(new ForeignOrigin("product", UUID.randomUUID()), shelfTypeId, Map.of(), admin))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("isn't lent by any domain");
        assertThatThrownBy(() -> receiver.receive(new ForeignOrigin("supplier", UUID.randomUUID()), productTypeId, Map.of(), admin))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is lent from source 'product', not 'supplier'");
    }

    @Test
    void anUpdateChangesTheProxyAndIsJournaled() {
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        UUID proxy = receiver.receive(origin, productTypeId, Map.of(namePropertyId, "Widget"), admin);

        receiver.update(origin, Map.of(namePropertyId, "Widget Pro"), admin);

        assertThat(projectionEngine.projectOne(productTypeId, proxy).orElseThrow().properties())
                .containsEntry("name", "Widget Pro");
        assertThat(journal.readOriginStream(origin)).last().isEqualTo(new ProxyUpdated(origin, Map.of(namePropertyId, "Widget Pro")));
    }

    // ---- Read-only to everyone else ----

    @Test
    void noOneMayCreateItemsOfALentType() {
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, productType, Map.of())), List.of()), admin))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message)
                        .containsExactly("Items of type " + productType + " are lent by another domain (source 'product') and can't be created here"));
    }

    @Test
    void aProxyIsReadOnlyToAnAdmin() {
        UUID proxy = receiver.receive(new ForeignOrigin("product", UUID.randomUUID()), productTypeId, Map.of(), admin);

        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(new ItemUpdateMutation(proxy, Map.of("name", "Renamed"))),
                List.of()), admin))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message)
                        .containsExactly("This item is a proxy for an item from source 'product' and can't be changed here"));
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(new ItemDeleteMutation(proxy)), List.of()), admin))
                .isInstanceOf(MutationValidationException.class);
        assertThat(origins.isProxy(proxy)).isTrue();
    }

    // ---- Links: local facts, in the ledger ----

    @Test
    void aLocalItemLinksToAProxy_andTheLinkIsLedgeredAndObserved() {
        UUID proxy = receiver.receive(new ForeignOrigin("product", UUID.randomUUID()), productTypeId, Map.of(), admin);
        UUID shelf = createShelf();

        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(shelf), HOLDS, new ExistingItemReference(proxy), Map.of()))), admin);

        var projected = projectionEngine.projectOne(shelfTypeId, shelf).orElseThrow();
        assertThat(projected.links().get(HOLDS)).extracting(link -> link.item().itemId()).containsExactly(proxy);
        assertThat(observer.committed()).hasSize(2);
        assertThat(observer.committed().get(0).entries()).singleElement()
                .isInstanceOfSatisfying(ItemCreateEntry.class, e -> assertThat(e.itemId()).isEqualTo(shelf));
        assertThat(observer.committed().get(1).entries()).singleElement().isInstanceOf(ItemLinkCreateEntry.class);
    }

    // ---- Reclaiming: lending, not giving ----

    @Test
    void reclaimingRemovesTheLinksThroughTheLedger_thenTheProxyAndWhatWasReceived() {
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        UUID proxy = receiver.receive(origin, productTypeId, Map.of(namePropertyId, "Widget"), admin);
        receiver.update(origin, Map.of(namePropertyId, "Widget Pro"), admin);
        UUID shelf = createShelf();
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(shelf), HOLDS, new ExistingItemReference(proxy), Map.of()))), admin);

        receiver.reclaim(origin, admin);

        assertThat(projectionEngine.projectOne(productTypeId, proxy)).isEmpty();
        assertThat(projectionEngine.projectOne(shelfTypeId, shelf).orElseThrow().links().getOrDefault(HOLDS, List.of())).isEmpty();
        assertThat(origins.isProxy(proxy)).isFalse();
        assertThat(journal.readOriginStream(origin)).containsExactly(new ProxyReclaimed(origin));
        assertThat(observer.committed().getLast().entries()).singleElement().isInstanceOf(ItemLinkDeleteEntry.class);
    }

    @Test
    void reclaimingSomethingAlreadyGoneDoesNothing() {
        ForeignOrigin origin = new ForeignOrigin("product", UUID.randomUUID());
        receiver.receive(origin, productTypeId, Map.of(), admin);
        receiver.reclaim(origin, admin);

        receiver.reclaim(origin, admin);

        assertThat(journal.readOriginStream(origin)).containsExactly(new ProxyReclaimed(origin));
    }

    // ---- Lent types (schema lending, §3) ----

    @Test
    void aLentTypeIsMadeFromThePeersDefinition_markedLent_andReceivedOnce() {
        String name = "Supply-" + UUID.randomUUID().toString().substring(0, 8);
        ForeignOrigin typeOrigin = new ForeignOrigin("supplier", UUID.randomUUID());
        var definition = new CreateItemDefinitionMutation(name, "lent by the supplier domain",
                List.of(new CreatePropertyDefinitionMutation("sku", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                        PropertyUsage.OPTIONAL, false)), null, false, null);

        UUID lent = receiver.receiveLentType(typeOrigin, definition);

        assertThat(typeId(name)).isEqualTo(lent);
        assertThat(origins.typeOrigin(lent)).contains(typeOrigin);
        assertThat(receiver.receiveLentType(typeOrigin, definition)).isEqualTo(lent);
        // Proxies of it can now be received; local creates of it can't.
        UUID proxy = receiver.receive(new ForeignOrigin("supplier", UUID.randomUUID()), lent, Map.of(), admin);
        assertThat(origins.isProxy(proxy)).isTrue();
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, name, Map.of())), List.of()), admin))
                .isInstanceOf(MutationValidationException.class);
    }

    @Test
    void aLentTypeWhoseNameIsTakenLocallyIsRefused_andLeavesNothingBehind() {
        ForeignOrigin typeOrigin = new ForeignOrigin("supplier", UUID.randomUUID());

        assertThatThrownBy(() -> receiver.receiveLentType(typeOrigin,
                new CreateItemDefinitionMutation(shelfType, "d", List.of(), null, false, null)))
                .isInstanceOf(RuntimeException.class);
        assertThat(origins.localTypeId(typeOrigin)).isEmpty();
        assertThat(origins.isForeignType(shelfTypeId)).isFalse();
    }

    // ---- Releasing: the relationship ended, so everything that came over it goes back ----

    @Test
    void releasingASourceGivesBackItsProxies_theLinksToThem_andItsLentTypes() {
        String source = "relationship-" + UUID.randomUUID();
        Lent lent = lendTypeFrom(source);
        ForeignOrigin first = new ForeignOrigin(source, UUID.randomUUID());
        ForeignOrigin second = new ForeignOrigin(source, UUID.randomUUID());
        UUID linked = receiver.receive(first, lent.id(), Map.of(), admin);
        UUID unlinked = receiver.receive(second, lent.id(), Map.of(), admin);
        UUID shelf = createShelf();
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(shelf), lent.perspective(), new ExistingItemReference(linked), Map.of()))), admin);

        assertThat(receiver.preview(source)).isEqualTo(new ProxyReceiver.Release(2, 1, List.of(lent.name()),
                List.of(shelfType + " " + lent.perspective() + " " + lent.name())));

        receiver.release(source, admin);

        assertThat(origins.proxiesFrom(source)).isEmpty();
        assertThat(projectionEngine.projectOne(lent.id(), linked)).isEmpty();
        assertThat(projectionEngine.projectOne(lent.id(), unlinked)).isEmpty();
        assertThat(journal.readOriginStream(first)).containsExactly(new ProxyReleased(first));
        assertThat(journal.readOriginStream(second)).containsExactly(new ProxyReleased(second));
        // The link was this domain's own fact: removed through the ledger, so its history stays.
        assertThat(observer.committed()).anySatisfy(c -> assertThat(c.entries()).singleElement().isInstanceOf(ItemLinkDeleteEntry.class));
        assertThat(schemaService.getAdminSchema().items()).noneMatch(i -> i.id().equals(lent.id()));
        assertThat(origins.lentTypesFrom(source)).isEmpty();
        assertThat(origins.isForeignType(lent.id())).as("still known as lent once removed").isTrue();
        assertThat(projectionEngine.projectOne(shelfTypeId, shelf)).isPresent();
    }

    @Test
    void releasingAgainDoesNothing_soAnInterruptedReleaseCanBeFinished() {
        String source = "relationship-" + UUID.randomUUID();
        Lent lent = lendTypeFrom(source);
        receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), lent.id(), Map.of(), admin);
        receiver.release(source, admin);

        assertThat(receiver.preview(source).isEmpty()).isTrue();
        assertThat(receiver.release(source, admin).isEmpty()).isTrue();
    }

    @Test
    void releasingOneSourceLeavesAnothersAlone() {
        String released = "relationship-" + UUID.randomUUID();
        String kept = "relationship-" + UUID.randomUUID();
        Lent gone = lendTypeFrom(released);
        Lent stays = lendTypeFrom(kept);
        receiver.receive(new ForeignOrigin(released, UUID.randomUUID()), gone.id(), Map.of(), admin);
        UUID keptProxy = receiver.receive(new ForeignOrigin(kept, UUID.randomUUID()), stays.id(), Map.of(), admin);

        receiver.release(released, admin);

        assertThat(origins.proxiesFrom(kept)).containsExactly(keptProxy);
        assertThat(origins.lentTypesFrom(kept)).containsExactly(stays.id());
    }

    @Test
    void aReleasedLentTypeCantBeRestored() {
        String source = "relationship-" + UUID.randomUUID();
        Lent lent = lendTypeFrom(source);
        receiver.release(source, admin);

        var removal = schemaRemovals.all().stream().filter(r -> r.element().id().equals(lent.id())).findFirst().orElseThrow();
        assertThat(removal.restorable()).isFalse();
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new RestoreDefinitionMutation(lent.id(), Map.of()))))
                .hasMessageContaining("was lent by another domain");
    }

    // ---- Withdrawing: a change to what a relationship lends (§11.13) ----

    @Test
    void withdrawingToReferenced_removesItsProxiesAndTheirLinks_andKeepsTheTypeAsReferenced() {
        String source = "relationship-" + UUID.randomUUID();
        Lent lent = lendTypeFrom(source);
        ForeignOrigin typeOrigin = origins.typeOrigin(lent.id()).orElseThrow();
        UUID linked = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), lent.id(), Map.of(), admin);
        receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), lent.id(), Map.of(), admin);
        Lent other = lendTypeFrom(source);
        UUID otherProxy = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), other.id(), Map.of(), admin);
        UUID shelf = createShelf();
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                new ExistingItemReference(shelf), lent.perspective(), new ExistingItemReference(linked), Map.of()))), admin);

        var removed = receiver.withdraw(typeOrigin, LentKind.REFERENCED, admin);

        assertThat(removed).isEqualTo(new ProxyReceiver.Release(2, 1, List.of(), List.of()));
        assertThat(origins.proxiesFrom(source)).containsExactly(otherProxy);
        assertThat(origins.kind(lent.id())).contains(LentKind.REFERENCED);
        assertThat(schemaService.getAdminSchema().items()).anyMatch(i -> i.id().equals(lent.id()));
        assertThat(projectionEngine.projectOne(shelfTypeId, shelf)).isPresent();
        assertThat(receiver.withdraw(typeOrigin, LentKind.REFERENCED, admin)).isEqualTo(new ProxyReceiver.Release(0, 0, List.of(), List.of()));
    }

    @Test
    void withdrawingEntirely_removesTheType_andLendingItAgainMakesItAnew() {
        String source = "relationship-" + UUID.randomUUID();
        String name = "Lent-" + UUID.randomUUID().toString().substring(0, 8);
        ForeignOrigin typeOrigin = new ForeignOrigin(source, UUID.randomUUID());
        var definition = new CreateItemDefinitionMutation(name, "lent", List.of(), null, false, null);
        UUID first = receiver.receiveLentType(typeOrigin, definition, LentKind.REFERENCED);

        assertThat(receiver.withdraw(typeOrigin, null, admin).types()).containsExactly(name);
        assertThat(schemaService.getAdminSchema().items()).noneMatch(i -> i.id().equals(first));

        UUID again = receiver.receiveLentType(typeOrigin, definition, LentKind.PLACEHOLDER);

        assertThat(again).isNotEqualTo(first);
        assertThat(origins.localTypeId(typeOrigin)).contains(again);
        assertThat(origins.kind(again)).contains(LentKind.PLACEHOLDER);
        assertThat(receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), again, Map.of(), admin)).isNotNull();
    }

    @Test
    void aReferencedTypeLentAgainAsPlaceholders_becomesAPlaceholderType() {
        String source = "relationship-" + UUID.randomUUID();
        ForeignOrigin typeOrigin = new ForeignOrigin(source, UUID.randomUUID());
        var definition = new CreateItemDefinitionMutation("Lent-" + UUID.randomUUID().toString().substring(0, 8), "lent", List.of(), null, false, null);
        UUID type = receiver.receiveLentType(typeOrigin, definition, LentKind.REFERENCED);
        assertThatThrownBy(() -> receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), type, Map.of(), admin))
                .hasMessageContaining("referenced");

        assertThat(receiver.receiveLentType(typeOrigin, definition, LentKind.PLACEHOLDER)).isEqualTo(type);

        assertThat(origins.kind(type)).contains(LentKind.PLACEHOLDER);
        assertThat(receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), type, Map.of(), admin)).isNotNull();
    }

    @Test
    void placeholdersRefuseValues_onlyCopiesHoldThem() {
        String source = "relationship-" + UUID.randomUUID();
        ForeignOrigin typeOrigin = new ForeignOrigin(source, UUID.randomUUID());
        var definition = new CreateItemDefinitionMutation("Lent-" + UUID.randomUUID().toString().substring(0, 8), "lent",
                List.of(new CreatePropertyDefinitionMutation("name", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                        PropertyUsage.OPTIONAL, false)), null, false, null);
        UUID type = receiver.receiveLentType(typeOrigin, definition, LentKind.PLACEHOLDER);
        UUID name = schemaService.getAdminSchema().items().stream().filter(i -> i.id().equals(type)).findFirst().orElseThrow()
                .properties().getFirst().id();
        ForeignOrigin origin = new ForeignOrigin(source, UUID.randomUUID());

        assertThatThrownBy(() -> receiver.receive(origin, type, Map.of(name, "Widget"), admin)).hasMessageContaining("isn't held as copies");
        receiver.receive(origin, type, Map.of(), admin);
        assertThatThrownBy(() -> receiver.update(origin, Map.of(name, "Widget"), admin)).hasMessageContaining("isn't held as copies");
    }

    private record Lent(UUID id, String name, String perspective) {
    }

    // A type lent from source, and a link type from this domain's Shelf to it.
    private Lent lendTypeFrom(String source) {
        String name = "Lent-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = receiver.receiveLentType(new ForeignOrigin(source, UUID.randomUUID()),
                new CreateItemDefinitionMutation(name, "lent", List.of(), null, false, null));
        String perspective = "stocks" + name.substring(5);
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(shelfTypeId, perspective, "d", 0, null),
                new CreatePerspectiveDefinitionMutation(id, "stockedOn" + name.substring(5), "d", 0, null)))));
        return new Lent(id, name, perspective);
    }

    private UUID createShelf() {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, shelfType, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }
}
