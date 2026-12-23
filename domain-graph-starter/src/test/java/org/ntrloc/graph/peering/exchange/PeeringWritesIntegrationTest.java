/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.peering.exchange.inbound.PeeringOriginWriter;
import org.ntrloc.graph.peering.exchange.inbound.ProxyReceiver;
import org.ntrloc.graph.peering.exchange.inbound.journal.JournalStoreReader;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReceived;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReclaimed;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyReleased;
import org.ntrloc.graph.peering.exchange.inbound.journal.ProxyUpdated;
import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.RecordingPeeringObserver;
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
import org.ntrloc.graph.configuration.schema.history.SchemaRemovals;
import org.ntrloc.graph.configuration.schema.mutation.RestoreDefinitionMutation;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkDeleteEntry;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.inventory.item.mutation.MutationValidationException;
import org.ntrloc.graph.inventory.item.mutation.lang.ValidationError;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;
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
    private org.ntrloc.graph.inventory.binary.BinaryWriteService binaryWrite;

    @Autowired
    private org.ntrloc.graph.inventory.binary.BinaryReadService binaryRead;

    @Autowired
    private org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader binaryLinks;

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
    private ItemProjectionEngine projectionEngine;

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

    // ---- Copies carry their structure (materialized-proxies-design §9.7) ----

    @Test
    void aCopysTypeComesWithItsSupertypeAndTraits_labelledFromThem_andTheyGoWhenNothingNeedsThem() {
        String source = "relationship-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        ForeignOrigin taggedOrigin = new ForeignOrigin(source, UUID.randomUUID());
        ForeignOrigin offeringOrigin = new ForeignOrigin(source, UUID.randomUUID());
        ForeignOrigin widgetOrigin = new ForeignOrigin(source, UUID.randomUUID());
        ForeignOrigin serviceOrigin = new ForeignOrigin(source, UUID.randomUUID());

        UUID tagged = receiver.receiveLentTrait(taggedOrigin, new CreateTraitDefinitionMutation("Tagged-" + suffix, "d", List.of(property("tags"))));
        UUID offering = receiver.receiveLentType(offeringOrigin, new CreateItemDefinitionMutation("Offering-" + suffix, "d",
                List.of(property("title")), null, true, "title", List.of(tagged)), LentKind.MATERIALIZED);
        UUID widget = receiver.receiveLentType(widgetOrigin, new CreateItemDefinitionMutation("Widget-" + suffix, "d",
                List.of(property("sku")), offering, false, null, List.of()), LentKind.MATERIALIZED);

        var widgetType = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(widget)).findFirst().orElseThrow();
        assertThat(widgetType.supertypeId()).isEqualTo(offering);
        assertThat(widgetType.properties()).extracting(p -> p.name()).contains("sku", "title", "tags");
        Map<UUID, Object> values = new java.util.HashMap<>();
        widgetType.properties().forEach(p -> values.put(p.id(), switch (p.name()) {
            case "title" -> "Gizmo";
            case "sku" -> "G-1";
            default -> "new";
        }));
        UUID copy = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), widget, values, admin);
        // Labelled by the pattern its supertype brought, from the values held here.
        assertThat(projectionEngine.projectOne(widget, copy).orElseThrow().displayLabel()).isEqualTo("Gizmo");

        // Sent again, as another type's supertype, with a property this one doesn't have: it gains it (the union), and
        // stays abstract.
        receiver.receiveLentType(offeringOrigin, new CreateItemDefinitionMutation("Offering-" + suffix, "d",
                List.of(property("title"), property("price")), null, true, "title", List.of(tagged)), LentKind.MATERIALIZED);
        UUID service = receiver.receiveLentType(serviceOrigin, new CreateItemDefinitionMutation("Service-" + suffix, "d",
                List.of(), offering, false, null, List.of()), LentKind.MATERIALIZED);
        var offeringType = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(offering)).findFirst().orElseThrow();
        assertThat(offeringType.properties()).extracting(p -> p.name()).contains("title", "price", "tags");
        assertThat(offeringType.abstractType()).isTrue();

        // Widget withdrawn: Offering stays, since Service is still built on it.
        receiver.withdraw(widgetOrigin, null, admin);
        assertThat(typeExists(widget)).isFalse();
        assertThat(typeExists(offering)).isTrue();
        // Service withdrawn too: nothing needs Offering or Tagged any more, so they go with it.
        var removed = receiver.withdraw(serviceOrigin, null, admin);
        assertThat(removed.types()).containsExactly("Service-" + suffix, "Offering-" + suffix, "Tagged-" + suffix);
        assertThat(typeExists(offering)).isFalse();
        assertThat(schemaService.getAdminSchema().traits()).noneMatch(t -> t.id().equals(tagged));
        assertThat(service).isNotNull();
    }

    @Test
    void aSupertypeLentInItsOwnRight_becomesConcrete_andWithdrawnStaysAsStructureForItsSubtypes() {
        String source = "relationship-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        ForeignOrigin offeringOrigin = new ForeignOrigin(source, UUID.randomUUID());
        ForeignOrigin widgetOrigin = new ForeignOrigin(source, UUID.randomUUID());
        var asStructure = new CreateItemDefinitionMutation("Offering-" + suffix, "d", List.of(property("title")), null, true, null, List.of());
        UUID offering = receiver.receiveLentType(offeringOrigin, asStructure, LentKind.MATERIALIZED);
        receiver.receiveLentType(widgetOrigin, new CreateItemDefinitionMutation("Widget-" + suffix, "d", List.of(), offering, false, null,
                List.of()), LentKind.MATERIALIZED);

        receiver.receiveLentType(offeringOrigin, new CreateItemDefinitionMutation("Offering-" + suffix, "d", List.of(property("title")), null,
                false, null, List.of()), LentKind.MATERIALIZED);
        assertThat(abstractType(offering)).isFalse();

        receiver.withdraw(offeringOrigin, null, admin);
        assertThat(typeExists(offering)).isTrue();
        assertThat(abstractType(offering)).isTrue();

        // Ending the relationship removes the subtype before its supertype.
        var released = receiver.release(source, admin);
        assertThat(released.types()).containsExactlyInAnyOrder("Offering-" + suffix, "Widget-" + suffix);
        assertThat(typeExists(offering)).isFalse();
    }

    // ---- A lent type changes at its source (§9.8) ----

    @Test
    void aRedefinedType_matchesItsSource_aRenameKeepsItsValues_andEachChangeIsSaid() {
        String source = "relationship-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String name = "Gear-" + suffix;
        ForeignOrigin origin = new ForeignOrigin(source, UUID.randomUUID());
        UUID skuOrigin = UUID.randomUUID(), colourOrigin = UUID.randomUUID(), weightOrigin = UUID.randomUUID();
        UUID type = receiver.lendType(origin, new CreateItemDefinitionMutation(name, "d", List.of(property("sku"), property("colour")), null,
                false, "sku", List.of()), LentKind.MATERIALIZED, Map.of("sku", skuOrigin, "colour", colourOrigin)).id();
        UUID skuId = propertyId(type, "sku");
        UUID copy = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), type, Map.of(skuId, "G-1"), admin);

        var lent = receiver.lendType(origin, new CreateItemDefinitionMutation(name, "d", List.of(property("code"), property("weight")), null,
                false, "code", List.of()), LentKind.MATERIALIZED, Map.of("code", skuOrigin, "weight", weightOrigin));

        assertThat(lent.changes()).containsExactlyInAnyOrder(name + ": removed colour", name + ": added weight", name + ": sku renamed to code",
                name + ": its label changed");
        assertThat(propertyId(type, "code")).isEqualTo(skuId);
        assertThat(schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(type)).findFirst().orElseThrow().properties())
                .extracting(p -> p.name()).containsExactlyInAnyOrder("code", "weight");
        var read = projectionEngine.projectOne(type, copy).orElseThrow();
        assertThat(read.properties()).containsEntry("code", "G-1");
        assertThat(read.displayLabel()).isEqualTo("G-1");
        // Sent again unchanged: nothing to say.
        assertThat(receiver.lendType(origin, new CreateItemDefinitionMutation(name, "d", List.of(property("code"), property("weight")), null,
                false, "code", List.of()), LentKind.MATERIALIZED, Map.of("code", skuOrigin, "weight", weightOrigin)).changes()).isEmpty();
    }

    @Test
    void lentSchemaIsReadOnlyHere_butWhetherItsPropertiesAreFacetableIsThisDomainsChoice() {
        String source = "relationship-" + UUID.randomUUID();
        String name = "Gear-" + UUID.randomUUID().toString().substring(0, 8);
        UUID type = receiver.lendType(new ForeignOrigin(source, UUID.randomUUID()), new CreateItemDefinitionMutation(name, "d",
                List.of(property("sku")), null, false, null, List.of()), LentKind.PLACEHOLDER, Map.of("sku", UUID.randomUUID())).id();
        UUID sku = propertyId(type, "sku");

        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation(
                sku, "code", "d", PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false))))
                .hasMessageContaining(name + " is lent by another domain, so it changes only when that domain changes it.");
        assertThatThrownBy(() -> schemaService.applyMutations(List.of(new org.ntrloc.graph.configuration.schema.mutation.DeleteItemDefinitionMutation(type))))
                .hasMessageContaining("goes only when that domain stops lending it");
        schemaService.applyMutations(List.of(new org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation(
                sku, "sku", "d", PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, true)));
        assertThat(propertyId(type, "sku")).isEqualTo(sku);
    }

    // ---- A copy's links (§9.9) ----

    @Test
    void aLinkBetweenACopyAndAnotherHeldItem_isHeldHere_readOnly_andGoesWithItsEnd() {
        String source = "relationship-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UUID widget = receiver.lendType(new ForeignOrigin(source, UUID.randomUUID()), new CreateItemDefinitionMutation("Kit-" + suffix, "d",
                List.of(property("name")), null, false, "name", List.of()), LentKind.MATERIALIZED, Map.of("name", UUID.randomUUID())).id();
        UUID part = receiver.lendType(new ForeignOrigin(source, UUID.randomUUID()), new CreateItemDefinitionMutation("Part-" + suffix, "d",
                List.of(), null, false, null, List.of()), LentKind.PLACEHOLDER, Map.of()).id();
        receiver.receiveLentLinkType(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(widget, "parts", "d", 0, null),
                new CreatePerspectiveDefinitionMutation(part, "usedIn", "d", 0, null))));
        UUID partsPerspective = perspective(widget, "parts"), usedInPerspective = perspective(part, "usedIn");
        UUID kit = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), widget, Map.of(propertyId(widget, "name"), "Starter Kit"), admin);
        ForeignOrigin boltOrigin = new ForeignOrigin(source, UUID.randomUUID());
        UUID bolt = receiver.receive(boltOrigin, part, Map.of(), admin);
        UUID nut = receiver.receive(new ForeignOrigin(source, UUID.randomUUID()), part, Map.of(), admin);
        ForeignOrigin linkOrigin = new ForeignOrigin(source, UUID.randomUUID());

        UUID link = receiver.receiveLink(linkOrigin, kit, partsPerspective, bolt, usedInPerspective, admin);

        assertThat(receiver.receiveLink(linkOrigin, kit, partsPerspective, bolt, usedInPerspective, admin)).as("received once").isEqualTo(link);
        assertThat(projectionEngine.projectOne(widget, kit, Map.of("parts", new org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec(null)))
                .orElseThrow().links().get("parts")).extracting(l -> l.item().itemId()).containsExactly(bolt);
        assertThat(journal.readOriginStream(linkOrigin)).singleElement().isInstanceOf(org.ntrloc.graph.peering.exchange.inbound.journal.LinkReceived.class);
        // Nobody here changes it.
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(
                new org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkDeleteMutation(link))), admin))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message).singleElement().asString().contains("can't be changed here"));
        // Between two placeholders, it stays the source's.
        assertThatThrownBy(() -> receiver.receiveLink(new ForeignOrigin(source, UUID.randomUUID()), bolt, usedInPerspective, nut,
                usedInPerspective, admin)).hasMessageContaining("Neither end");
        // Its end reclaimed: it goes with it, through the journal.
        receiver.reclaim(boltOrigin, admin);
        assertThat(origins.localLinkId(linkOrigin)).isEmpty();
        assertThat(journal.readOriginStream(linkOrigin)).singleElement().isInstanceOf(org.ntrloc.graph.peering.exchange.inbound.journal.LinkRemoved.class);
        assertThat(projectionEngine.projectOne(widget, kit, Map.of("parts", new org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec(null)))
                .orElseThrow().links().getOrDefault("parts", List.of())).isEmpty();
    }

    // ---- A copy's binaries (§9.10) ----

    @Test
    void aCopysBinary_isHeldHereWithItsSourcesDescription_readOnly_andItsLinkGoesWithTheCopy() throws Exception {
        String source = "relationship-" + UUID.randomUUID();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UUID book = receiver.lendType(new ForeignOrigin(source, UUID.randomUUID()), new CreateItemDefinitionMutation("Book-" + suffix, "d",
                List.of(property("name")), null, false, "name", List.of()), LentKind.MATERIALIZED, Map.of("name", UUID.randomUUID())).id();
        List<org.ntrloc.graph.peering.exchange.inbound.LentBinaryLink> links = List.of(
                new org.ntrloc.graph.peering.exchange.inbound.LentBinaryLink("cover", "its cover", 0, 1, "image"),
                new org.ntrloc.graph.peering.exchange.inbound.LentBinaryLink("scan", "scans", 0, null, "no-such-binary-type"));

        assertThat(receiver.lendBinaryLinks(book, links, "cover", admin)).contains("Book-" + suffix + ": binary link cover added",
                "Book-" + suffix + ": shown by its cover");
        var type = schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(book)).findFirst().orElseThrow();
        assertThat(type.binaryLinks().get("cover").accepts()).isEqualTo("image");
        assertThat(type.binaryLinks().get("scan").accepts()).as("a binary type this domain doesn't have: any").isNull();
        assertThat(type.displayBinaryPerspectiveId()).isEqualTo(type.binaryLinks().get("cover").id());
        assertThat(receiver.lendBinaryLinks(book, links, "cover", admin)).as("nothing changed").isEmpty();

        byte[] png = java.util.Arrays.copyOf(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'}, 64);
        System.arraycopy(UUID.randomUUID().toString().getBytes(), 0, png, 16, 36);
        UUID binary = binaryWrite.receive(org.ntrloc.graph.inventory.binary.BinaryWriteService.receivedFrom(source, UUID.randomUUID()),
                new java.io.ByteArrayInputStream(png), new org.ntrloc.graph.inventory.binary.BinaryWriteService.Description("image",
                        Map.of("width", 640, "notHere", 1), Map.of("exif", Map.of("Make", "Canon")), Map.of()));
        assertThat(binaryRead.knownProperties(binary)).containsEntry("width", 640).doesNotContainKey("notHere");
        assertThat(binaryRead.binary(binary).orElseThrow().metadata()).containsKey("extracted");

        ForeignOrigin copyOrigin = new ForeignOrigin(source, UUID.randomUUID());
        UUID copy = receiver.receive(copyOrigin, book, Map.of(propertyId(book, "name"), "Dune"), admin);
        ForeignOrigin linkOrigin = new ForeignOrigin(source, UUID.randomUUID());
        UUID link = receiver.receiveBinaryLink(linkOrigin, copyOrigin, "cover", binary, admin);
        assertThat(receiver.receiveBinaryLink(linkOrigin, copyOrigin, "cover", binary, admin)).as("received once").isEqualTo(link);
        assertThat(binaryLinks.ofItem(copy)).extracting(l -> l.binaryId()).containsExactly(binary);

        // Nobody here changes a copy's binaries.
        assertThatThrownBy(() -> processor.process(new MutationRequest(List.of(), List.of(), List.of(
                new org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkDeleteMutation(link)), null), admin))
                .isInstanceOfSatisfying(MutationValidationException.class, e -> assertThat(e.errors())
                        .extracting(ValidationError::message).singleElement().asString().contains("can't be changed here"));
        // Its source's description, sent again, replaces it.
        binaryWrite.describeReceived(binary, new org.ntrloc.graph.inventory.binary.BinaryWriteService.Description("image",
                Map.of("width", 800), Map.of(), Map.of()));
        assertThat(binaryRead.knownProperties(binary)).containsEntry("width", 800);

        // The copy reclaimed: its binary link goes with it, through the journal; the binary stays, as content does.
        receiver.reclaim(copyOrigin, admin);
        assertThat(origins.localLinkId(linkOrigin)).isEmpty();
        assertThat(journal.readOriginStream(linkOrigin)).singleElement().isInstanceOf(org.ntrloc.graph.peering.exchange.inbound.journal.BinaryLinkRemoved.class);
        assertThat(binaryRead.binary(binary)).isPresent();

        // A binary link no longer sent goes.
        assertThat(receiver.lendBinaryLinks(book, links.subList(0, 1), null, admin)).contains("Book-" + suffix + ": binary link scan removed",
                "Book-" + suffix + ": no display binary");
    }

    @Test
    void aDerivedBinary_receivedWithItsSourcesProvenance_isFoundByItsIdThere_andLinkedToItsOriginal() throws Exception {
        String source = "relationship-" + UUID.randomUUID();
        UUID originalAtSource = UUID.randomUUID(), renditionAtSource = UUID.randomUUID();
        UUID original = binaryWrite.receive(org.ntrloc.graph.inventory.binary.BinaryWriteService.receivedFrom(source, originalAtSource),
                new java.io.ByteArrayInputStream(uniquePng()), new org.ntrloc.graph.inventory.binary.BinaryWriteService.Description("image", Map.of(), Map.of(), Map.of()));
        UUID rendition = binaryWrite.receive(org.ntrloc.graph.inventory.binary.BinaryWriteService.receivedFrom(source, renditionAtSource,
                        "dam-renditions", "1", "400", Map.of("format", "jpg"), original),
                new java.io.ByteArrayInputStream(uniquePng()), new org.ntrloc.graph.inventory.binary.BinaryWriteService.Description("image", Map.of(), Map.of(), Map.of()));

        assertThat(binaryWrite.received(source, renditionAtSource)).contains(rendition);
        assertThat(binaryWrite.received(source, originalAtSource)).contains(original);
        assertThat(binaryWrite.received("elsewhere", renditionAtSource)).isEmpty();
        var provenance = (org.ntrloc.graph.inventory.binary.BinaryProvenance.MadeBySystem) binaryRead.binary(rendition).orElseThrow().provenance();
        assertThat(provenance.tool()).isEqualTo("dam-renditions");
        assertThat(provenance.profile()).isEqualTo("400");
        assertThat(provenance.madeFrom()).isEqualTo(original);
        assertThat(provenance.parameters()).containsEntry("format", "jpg");

        UUID link = binaryWrite.link(original, "imageConversions", rendition, Map.of());
        assertThat(binaryRead.linksOf(original)).singleElement().satisfies(l -> {
            assertThat(l.linkId()).isEqualTo(link);
            assertThat(l.perspective()).isEqualTo("imageConversions");
            assertThat(l.otherBinaryId()).isEqualTo(rendition);
            assertThat(l.otherPerspective()).isEqualTo("convertedFrom");
        });
        // Received, so its source's description, sent again, replaces it.
        binaryWrite.describeReceived(rendition, new org.ntrloc.graph.inventory.binary.BinaryWriteService.Description("image",
                Map.of("width", 400), Map.of(), Map.of()));
        assertThat(binaryRead.knownProperties(rendition)).containsEntry("width", 400);
    }

    private static byte[] uniquePng() {
        byte[] png = java.util.Arrays.copyOf(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'}, 64);
        System.arraycopy(UUID.randomUUID().toString().getBytes(), 0, png, 16, 36);
        return png;
    }

    private UUID perspective(UUID typeId, String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow()
                .links().get(name).getFirst().id();
    }

    private UUID propertyId(UUID typeId, String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow()
                .properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow().id();
    }

    private static CreatePropertyDefinitionMutation property(String name) {
        return new CreatePropertyDefinitionMutation(name, "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false);
    }

    private boolean typeExists(UUID typeId) {
        return schemaService.getAdminSchema().items().stream().anyMatch(t -> t.id().equals(typeId));
    }

    private boolean abstractType(UUID typeId) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.id().equals(typeId)).findFirst().orElseThrow().abstractType();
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
