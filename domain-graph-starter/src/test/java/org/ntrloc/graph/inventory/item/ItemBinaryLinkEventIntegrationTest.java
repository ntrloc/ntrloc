/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalApplicationListener;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

// Items attaching and detaching binaries publish ItemBinaryLinkEvent as the change commits, inside the committing
// transaction: Created for each link made, Deleted for each one removed, by a detach or the item's deletion; nothing for
// a change only staged. Listeners are registered on the running context (as BinaryContentEventPublishingIntegrationTest
// does, to keep sharing the cached one) and removed after each test.
class ItemBinaryLinkEventIntegrationTest extends AbstractIntegrationTest {

    @Autowired private SchemaService schemaService;
    @Autowired private MutationRequestProcessor processor;
    @Autowired private BinaryWriteService binaryWrite;
    @Autowired private UserStore userStore;
    @Autowired private ConfigurableApplicationContext context;

    private final List<ApplicationListener<?>> listeners = new ArrayList<>();
    private String bookName;
    private NtrlocPrincipal admin;

    @BeforeEach
    void booksWithCovers() {
        bookName = "Book" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(bookName, "d", List.of(new CreatePropertyDefinitionMutation(
                "title", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), null, false, null)));
        schemaService.applyMutations(List.of(new CreateBinaryLinkDefinitionMutation(
                new CreateBinaryLinkPerspectiveDefinitionMutation(book().id(), null, "cover", "d", 0, 1, null), List.of(), List.of())));
        var adminUser = userStore.createUser("Admin", "ible-admin-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(adminUser.id(), "Admin", adminUser.email(), Set.of(), true);
    }

    @AfterEach
    void removeListeners() {
        listeners.forEach(context::removeApplicationListener);
    }

    @Test
    void attachingABinary_publishesCreated_andDetachingIt_Deleted() throws Exception {
        List<ItemBinaryLinkEvent> events = record();
        UUID image = upload();

        var created = processor.process(new MutationRequest(List.of(new ItemCreateMutation("b", bookName, Map.of("title", "Dune"))),
                List.of(), List.of(new BinaryLinkCreateMutation(new NewItemReference("b"), "cover", new IdBinaryReference(image), Map.of())), null), admin);
        UUID book = created.items().getFirst().itemId();
        UUID link = created.binaryLinks().getFirst().linkId();
        processor.process(new MutationRequest(List.of(), List.of(), List.of(new BinaryLinkDeleteMutation(link)), null), admin);

        UUID cover = book().binaryLinks().get("cover").id();
        assertThat(events).containsExactly(
                new ItemBinaryLinkEvent.Created(book, book().id(), cover, link, image),
                new ItemBinaryLinkEvent.Deleted(book, book().id(), cover, link, image));
    }

    @Test
    void deletingAnItem_publishesDeleted_forEachBinaryItHeld() throws Exception {
        UUID image = upload();
        UUID book = createBook();
        UUID link = attach(book, image);
        List<ItemBinaryLinkEvent> events = record();

        processor.process(new MutationRequest(List.of(new ItemDeleteMutation(book)), List.of()), admin);

        assertThat(events).containsExactly(new ItemBinaryLinkEvent.Deleted(book, book().id(), book().binaryLinks().get("cover").id(), link, image));
    }

    @Test
    void aStagedChange_publishesNothing_untilItCommits() throws Exception {
        UUID image = upload();
        UUID book = createBook();
        List<ItemBinaryLinkEvent> events = record();

        var aborted = processor.process(new MutationRequest(List.of(), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of())), false), admin);
        processor.confirmAbort(aborted.transactionId());
        assertThat(events).as("staged, then aborted").isEmpty();

        var staged = processor.process(new MutationRequest(List.of(), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of())), false), admin);
        assertThat(events).as("staged").isEmpty();
        processor.confirmCommit(staged.transactionId());
        assertThat(events).hasSize(1).first().isInstanceOf(ItemBinaryLinkEvent.Created.class);
    }

    @Test
    void anAfterCommitListener_hearsOfTheChange_soItsPublishedInsideTheCommittingTransaction() throws Exception {
        List<ItemBinaryLinkEvent> afterCommit = new CopyOnWriteArrayList<>();
        listen(TransactionalApplicationListener.forPayload(TransactionPhase.AFTER_COMMIT,
                (ItemBinaryLinkEvent event) -> afterCommit.add(event)));
        UUID book = createBook();

        attach(book, upload());

        assertThat(afterCommit).hasSize(1);
    }

    private List<ItemBinaryLinkEvent> record() {
        List<ItemBinaryLinkEvent> events = new CopyOnWriteArrayList<>();
        listen((ApplicationListener<ApplicationEvent>) event -> {
            if (event instanceof PayloadApplicationEvent<?> payload && payload.getPayload() instanceof ItemBinaryLinkEvent e) events.add(e);
        });
        return events;
    }

    private void listen(ApplicationListener<?> listener) {
        listeners.add(listener);
        context.addApplicationListener(listener);
    }

    private UUID createBook() {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, bookName, Map.of("title", "Dune"))), List.of()), admin)
                .items().getFirst().itemId();
    }

    private UUID attach(UUID book, UUID image) {
        return processor.process(new MutationRequest(List.of(), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(book), "cover", new IdBinaryReference(image), Map.of())), null), admin)
                .binaryLinks().getFirst().linkId();
    }

    private UUID upload() throws Exception {
        return binaryWrite.store(BinaryProvenance.uploadedBy(admin.id()),
                new ByteArrayInputStream(("cover " + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
    }

    private AdminItemDefinitionView book() {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(bookName)).findFirst().orElseThrow();
    }
}
