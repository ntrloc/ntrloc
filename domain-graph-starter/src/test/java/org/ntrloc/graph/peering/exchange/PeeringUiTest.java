/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.ntrloc.graph.peering.exchange.PeeringDomain.Lend.placeholders;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.ntrloc.graph.peering.exchange.PeeringDomain.Lend;
import org.ntrloc.ui.UiBrowser;

/**
 * The Peering screen, in two peering domains' admin UIs: the source's admin asks for relationships and changes what
 * they lend, the target's admin decides. One browser plays both admins, signing in with a password at whichever domain
 * the test is acting in.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(UiBrowser.FailureCapture.class)
class PeeringUiTest implements UiBrowser.Holder {

    private static final Duration DELIVERY = Duration.ofSeconds(20);

    private PeeringDomain source;
    private PeeringDomain target;
    private PeeringDomain.LocalLogin sourceAdmin;
    private PeeringDomain.LocalLogin targetAdmin;
    /** One browser, signed in at both domains; this is it at the one acting. */
    private UiBrowser browser;
    private PeeringDomain at;
    private final Set<PeeringDomain> signedIn = new HashSet<>();
    private String testName;
    private int pageLoads;
    private String book;
    private String author;

    @BeforeAll
    void startDomains() {
        source = PeeringDomain.start("ui_source");
        target = PeeringDomain.start("ui_target");
        sourceAdmin = source.localAdmin();
        targetAdmin = target.localAdmin();
    }

    @AfterAll
    void stopDomains() {
        if (browser != null) browser.quit();
        if (target != null) target.close();
        if (source != null) source.close();
    }

    @BeforeEach
    void typesOfTheirOwn(TestInfo test) {
        testName = getClass().getSimpleName() + "-" + test.getTestMethod().orElseThrow().getName();
        pageLoads = 0;
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        book = "Book-" + suffix;
        author = "Author-" + suffix;
        source.itemType(book, "title");
        source.itemType(author, "name");
    }

    @AfterEach
    void saveCoverage() {
        saveCoverageSoFar();
    }

    @Override
    public UiBrowser uiBrowser() {
        return browser;
    }

    @Test
    void aPeerIsAskedForARelationship_andItsAdminAcceptsIt_havingCheckedTheFingerprint() {
        Set<UUID> before = outboundIds();
        PeeringPage sending = peeringAt(source);
        assertThat(sending.shownAs()).isEqualTo("ui_source");

        sending.addPeer(target.url());
        assertThat(sending.copiesNote()).contains("ui_target can't hold copies");
        assertThat(sending.copiesOffered(book)).isFalse();
        sending.send(book, "Placeholders");
        assertThat(sending.choiceOf(book)).isEqualTo("Lent as placeholders");
        sending.toggleAccess(book);
        assertThat(sending.problems()).singleElement().asString().contains("could never see into without access");
        assertThat(sending.canSubmit()).isFalse();
        sending.toggleAccess(book).send(author, "Nothing").toggleAccess(author);
        assertThat(sending.choiceOf(author)).isEqualTo("Lent as referenced");
        sending.submit();

        UUID id = newOutbound(before);
        var asked = sending.row(id);
        assertThat(asked.status()).isEqualTo("Waiting for their decision");
        assertThat(asked.grants()).containsExactlyInAnyOrder(author + " Nothing Yes", book + " Placeholders Yes");
        List<String> fingerprints = asked.fingerprints();

        PeeringPage receiving = peeringAt(target);
        var request = receiving.row(id);
        assertThat(request.status()).isEqualTo("Needs your decision");
        assertThat(request.fingerprints()).containsExactlyElementsOf(fingerprints);
        request.click("Accept");
        assertThat(receiving.confirm()).contains(fingerprints.getFirst()).contains(book + " (placeholders); " + author + " (referenced)");
        request.awaitStatus("Accepted");

        peeringAt(source).row(id).click("Check now").awaitStatus("Accepted");
    }

    @Test
    void aChangeToWhatsLentIsProposed_declined_proposedAgain_andAccepted() {
        UUID id = accepted(placeholders(book));

        PeeringPage sending = peeringAt(source);
        proposeLendingAuthorToo(sending, id);
        assertThat(sending.row(id).proposal()).contains("Change proposed: waiting for their decision");

        PeeringPage receiving = peeringAt(target);
        assertThat(receiving.row(id).proposal()).contains("Change proposed: needs your decision");
        receiving.row(id).click("Decline change");
        assertThat(receiving.confirm()).contains("What it lends stays as it is");
        assertThat(receiving.row(id).proposal()).contains("Change declined");

        PeeringPage sendingAgain = peeringAt(source);
        sendingAgain.row(id).click("Check now");
        browser.await().until(d -> sendingAgain.row(id).proposal().contains("Change declined by them"));
        proposeLendingAuthorToo(sendingAgain, id);

        PeeringPage receivingAgain = peeringAt(target);
        receivingAgain.row(id).click("Accept change");
        assertThat(receivingAgain.confirm()).contains(author + ": not lent → referenced");

        PeeringPage sendingLast = peeringAt(source);
        sendingLast.row(id).click("Check now");
        browser.await().until(d -> sendingLast.row(id).proposal().contains("Change accepted"));
        assertThat(sendingLast.row(id).grants()).contains(author + " Nothing Yes");
    }

    @Test
    void whatChangedAtTheSourceIsShownAtTheTarget() {
        UUID id = accepted(placeholders(book));
        UUID bookId = source.type(book).orElseThrow().id();
        await().atMost(DELIVERY).until(() -> target.lentType(id, bookId).isPresent());

        source.addProperty(bookId, "isbn");
        await().atMost(DELIVERY).until(() -> target.lentType(id, bookId).orElseThrow().properties().size() == 2);

        await().atMost(DELIVERY).until(() -> target.inbound(id).get("changesHere").toString().contains("isbn"));

        PeeringPage receiving = peeringAt(target);
        assertThat(receiving.row(id).text()).contains("Changed by ui_source").contains("isbn");
    }

    @Test
    void revokingSaysWhatItWillRemove_thenWhatItRemoved_andBothSidesKeepItAsHistory() {
        UUID dune = source.item(book, Map.of("title", "Dune"));
        UUID id = accepted(placeholders(book));
        await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isPresent());

        PeeringPage receiving = peeringAt(target);
        receiving.row(id).click("Revoke");
        assertThat(receiving.confirm()).contains("1 item").contains("the type " + book);
        assertThat(receiving.done()).isEqualTo("Revoked the relationship with \"ui_source\" and removed 1 item and the type " + book + ".");
        assertThat(receiving.past()).anyMatch(row -> row.contains("Receiving from ui_source") && row.contains(id.toString()));

        PeeringPage sending = peeringAt(source);
        sending.row(id).click("Check now");
        assertThat(sending.past()).anyMatch(row -> row.contains("Sending to ui_target") && row.contains("Revoked by them"));
    }

    @Test
    void aRejectedRequestIsKeptAsHistory() {
        UUID id = requested(placeholders(book));

        PeeringPage receiving = peeringAt(target);
        receiving.row(id).click("Reject");
        assertThat(receiving.confirm()).contains("It can't be accepted afterwards");

        assertThat(receiving.past()).anyMatch(row -> row.contains(id.toString()) && row.contains("Rejected"));
    }

    @Test
    void aPeerThatCantBeReachedIsSaidSo() {
        PeeringPage sending = peeringAt(source);

        sending.addPeer("http://localhost:1").send(book, "Placeholders");

        assertThat(sending.submitRefused()).contains("Couldn't reach http://localhost:1");
        sending.cancel();
    }

    @Test
    void aTargetDownForMaintenance_tellsTheSource_whichHoldsWhatItWouldSend() {
        UUID id = accepted(placeholders(book));
        PeeringPage receiving = peeringAt(target);
        try {
            receiving.takeDownForMaintenance("Moving to a new server");
            assertThat(receiving.maintenanceText()).contains("Down for maintenance since").contains("(“Moving to a new server”)");

            source.item(book, Map.of("title", "Dune"));
            await().atMost(DELIVERY).until(() -> source.peeringProblem(id).isPresent());
            assertThat(peeringAt(source).row(id).delivery()).startsWith("Down for maintenance: “Moving to a new server”.");

            var down = operationsAt(source).problem("peering.peer-in-maintenance", "ui_target is down for maintenance");
            assertThat(down.severity()).isEqualTo("NOTICE");
            assertThat(down.facts()).containsEntry("Back", "Not said").containsEntry("Its admin says", "Moving to a new server")
                    .containsEntry("Waiting to go", "1 change, once it’s back");
            assertThat(down.actions()).containsExactly("Try now");
            down.follow("Peering");
            PeeringPage.shown(browser).row(id);

            peeringAt(target).bringBack();
        } finally {
            target.delete("/api/admin/peering/maintenance");
        }
    }

    @Test
    void aTypeTheTargetRefuses_isAProblemOnBothSides_andTryAgainSendsItOnceTheCauseIsGone() {
        target.itemType(book, "isbn"); // the target's own type, by the same name
        source.item(book, Map.of("title", "Dune"));
        UUID id = accepted(placeholders(book));
        await().atMost(DELIVERY).until(() -> source.peeringProblem(id).isPresent() && target.peeringProblem(id).isPresent());

        var sending = peeringAt(source).row(id);
        assertThat(sending.problems()).startsWith("Changes held up: " + book + " can't be sent to ui_target.");
        sending.seeProblems();
        var held = ProblemsCard.shown(browser).problem("peering.type-held", book + " can't be sent to ui_target");
        assertThat(held.focused()).isTrue();
        assertThat(held.facts()).containsEntry("Why", "Its own type has that name: This domain already has its own type named " + book)
                .containsEntry("Waiting to go", "2 changes");
        assertThat(held.detail()).contains("its admin needs to rename theirs");

        assertThat(peeringAt(target).row(id).problems()).startsWith("Changes refused here: Refusing " + book + " from ui_source.");
        var refused = operationsAt(target).problem("peering.type-refused", "Refusing " + book + " from ui_source");
        assertThat(refused.facts()).containsKey("Why");
        assertThat(refused.actions()).isEmpty();

        target.renameType(book, book + "-own");
        var tried = operationsAt(source).problem("peering.type-held", book + " can't be sent to ui_target");
        tried.act("Try again");
        tried.awaitGone();
        await().atMost(DELIVERY).until(() -> target.peeringProblem(id).isEmpty());
    }

    @Test
    void aPeerThatCantBeReachedForAWhile_isAProblem_sayingWhatWasSeen() {
        UUID id = accepted(placeholders(book));
        String url = source.jdbc().sql("SELECT target_url FROM peering_outbound WHERE relationship_id = :id").param("id", id).query(String.class).single();
        await().atMost(DELIVERY).until(() -> source.outbox(id, "TYPE_LENT").stream().allMatch(m -> Boolean.TRUE.equals(m.get("delivered"))));
        moveTarget(id, "http://localhost:" + deadPort());
        try {
            source.item(book, Map.of("title", "Dune"));
            await().atMost(DELIVERY).until(() -> source.peeringProblem(id).isPresent());

            assertThat(peeringAt(source).row(id).delivery()).startsWith("Can’t reach it since").contains("Nothing answers at its address (Connection refused). 1 change waiting to go.");

            var unreachable = operationsAt(source).problem("peering.peer-unreachable", "Can't reach ui_target");
            assertThat(unreachable.severity()).isEqualTo("ALERT");
            assertThat(unreachable.facts()).containsKeys("Since", "Seen").containsEntry("Waiting to go", "1 change");
            assertThat(unreachable.facts().get("Address")).startsWith("http://localhost:");

            moveTarget(id, url);
            unreachable.act("Try now");
            unreachable.awaitGone();
        } finally {
            moveTarget(id, url);
        }
    }

    @Test
    void aPeerThatNoLongerRecognisesTheRelationship_isAProblemAtOnce_withNothingToDoFromHere() {
        UUID id = accepted(placeholders(book));
        target.jdbc().sql("DELETE FROM peering_inbound WHERE id = :id").param("id", id).update(); // reset, on its side

        source.item(book, Map.of("title", "Dune"));
        await().atMost(DELIVERY).until(() -> source.peeringProblem(id).isPresent());

        assertThat(peeringAt(source).row(id).delivery()).startsWith("It hasn’t recognised this domain since");
        var unknown = operationsAt(source).problem("peering.peer-not-recognised", "ui_target doesn't recognise this domain");
        assertThat(unknown.facts()).containsKeys("Since", "Waiting to go");
        assertThat(unknown.detail()).contains("asking for a new relationship may be needed");
        assertThat(unknown.actions()).isEmpty();
    }

    // ---- Helpers

    private void moveTarget(UUID id, String url) {
        source.jdbc().sql("UPDATE peering_outbound SET target_url = :url WHERE relationship_id = :id").param("url", url).param("id", id).update();
    }

    private static int deadPort() {
        try (var socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private ProblemsCard operationsAt(PeeringDomain domain) {
        signInAt(domain);
        return ProblemsCard.open(browser);
    }

    private void proposeLendingAuthorToo(PeeringPage sending, UUID id) {
        sending.row(id).click("Edit");
        sending.send(author, "Nothing").toggleAccess(author);
        assertThat(sending.ifTheyAccept()).containsExactly(author + ": not lent → referenced (they can see and search its items here)");
        sending.submit();
    }

    /**
     * The Peering screen at this domain, freshly loaded, signed in as its admin. One browser holds a session at each
     * domain, as it can now that each names its cookies for itself, so each is signed in to once.
     */
    private PeeringPage peeringAt(PeeringDomain domain) {
        signInAt(domain);
        return PeeringPage.open(browser);
    }

    private void signInAt(PeeringDomain domain) {
        saveCoverageSoFar();
        if (domain != at) {
            browser = browser == null ? new UiBrowser(domain.port()) : browser.at(domain.port());
            if (signedIn.add(domain)) {
                PeeringDomain.LocalLogin admin = domain == source ? sourceAdmin : targetAdmin;
                browser.openAdminUiAlsoAs(admin.email(), admin.password(), "/peering");
            }
            at = domain;
        }
    }

    /** A full page load starts the page's coverage afresh, so what it has so far is saved before each. */
    private void saveCoverageSoFar() {
        if (browser != null) browser.writeCoverage(testName + "-" + ++pageLoads);
    }

    private UUID requested(Lend... lends) {
        return UUID.fromString((String) source.request(target, lends).ok().get("relationshipId"));
    }

    private UUID accepted(Lend... lends) {
        UUID id = requested(lends);
        target.post("/api/admin/peering/inbound/" + id + "/accept", null).ok();
        source.check(id);
        return id;
    }

    @SuppressWarnings("unchecked")
    private Set<UUID> outboundIds() {
        return ((List<Map<String, Object>>) source.get("/api/admin/peering").ok().get("outbound")).stream()
                .map(r -> UUID.fromString((String) r.get("relationshipId"))).collect(Collectors.toSet());
    }

    private UUID newOutbound(Set<UUID> before) {
        return outboundIds().stream().filter(id -> !before.contains(id)).findFirst().orElseThrow();
    }
}
