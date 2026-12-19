package org.ntrloc.peering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.ntrloc.peering.PeeringDomain.Lend.copies;
import static org.ntrloc.peering.PeeringDomain.Lend.placeholders;
import static org.ntrloc.peering.PeeringDomain.Lend.referenced;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.ntrloc.graph.projection.ProjectedItem;
import org.ntrloc.graph.projection.ProjectedProxy;
import org.ntrloc.peering.PeeringDomain.Lend;
import org.ntrloc.peering.PeeringDomain.Response;

/**
 * Two domains peering, end to end: a source that lends some of its types, and a target that holds what's lent to it.
 * Each is a whole domain on its own port and database, so everything between them goes over HTTP, signed, as between
 * any two peers. Every test makes types of its own and its own relationship, so the domains are started once.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Two peering domains")
class PeeringIntegrationTest {

    private static final Duration DELIVERY = Duration.ofSeconds(20);

    private PeeringDomain source;
    private PeeringDomain target;

    @BeforeAll
    void startDomains() {
        source = PeeringDomain.start("source");
        target = PeeringDomain.start("target");
    }

    @AfterAll
    void stopDomains() {
        if (target != null) target.close();
        if (source != null) source.close();
    }

    @Nested
    @DisplayName("asking for a relationship:")
    class Asking {

        @Test
        @DisplayName("a domain says who it is to anyone who asks, before any relationship")
        void aDomainSaysWhoItIs() {
            assertThat(source.get("/api/admin/peering/about?url=" + target.url()).ok())
                    .containsEntry("name", "target").containsEntry("holdsCopies", false);
            assertThat(source.get("/api/admin/peering/self").ok()).containsEntry("name", "source");
            assertThat(source.get("/api/admin/peering/about?url=http://localhost:1").status()).isEqualTo(404);
        }

        @Test
        @DisplayName("a request waits for the target's admin, with both fingerprints shown on both sides")
        void aRequestWaitsForTheTargetsAdmin() {
            String book = type("Book", "title");

            Map<String, Object> asked = source.request(target, placeholders(book)).ok();
            UUID id = UUID.fromString((String) asked.get("relationshipId"));

            assertThat(asked).containsEntry("status", "REQUESTED").containsEntry("targetName", "target");
            assertThat(target.inbound(id))
                    .containsEntry("status", "PENDING")
                    .containsEntry("requesterName", "source")
                    .containsEntry("fingerprint", asked.get("fingerprint"))
                    .containsEntry("targetFingerprint", asked.get("targetFingerprint"));
            assertThat(source.check(id)).containsEntry("status", "REQUESTED");
        }

        @Test
        @DisplayName("a rejected request is final: it can't be accepted after, nor what it lends changed")
        void aRejectedRequestIsFinal() {
            UUID id = requested(placeholders(type("Book", "title")));

            target.post("/api/admin/peering/inbound/" + id + "/reject", null).ok();

            assertThat(source.check(id)).containsEntry("status", "REJECTED");
            assertThat(target.post("/api/admin/peering/inbound/" + id + "/accept", null).status()).isEqualTo(409);
            assertThat(source.post("/api/admin/peering/outbound/" + id + "/change",
                    Map.of("lends", List.of(placeholders(type("Book", "title")).asJson()))).status()).isEqualTo(409);
        }

        @Test
        @DisplayName("what's asked for is checked before anything is sent")
        void whatsAskedForIsChecked() {
            String book = type("Book", "title");

            assertThat(source.post("/api/admin/peering/outbound", Map.of("url", "ftp://elsewhere", "lends", List.of())).status()).isEqualTo(400);
            assertThat(source.request(target, placeholders("NoSuchType")).message()).contains("There's no type 'NoSuchType'");
            assertThat(source.request(target, new Lend(book, "PLACEHOLDER", false)).message()).contains("could never see into without access");
            assertThat(source.request(target, placeholders(book), placeholders(book)).message()).contains("lent twice");
            assertThat(source.post("/api/admin/peering/outbound", Map.of("url", "http://localhost:1", "lends", List.of())).status()).isEqualTo(502);
        }

        @Test
        @DisplayName("a domain that can't hold copies refuses to be lent them")
        void copiesAreRefusedByADomainThatCantHoldThem() {
            Response refused = source.request(target, copies(type("Book", "title")));

            assertThat(refused.status()).isEqualTo(502);
            assertThat(refused.message()).contains("can't hold copies");
        }

        @Test
        @DisplayName("only admins manage peering")
        void onlyAdminsManagePeering() {
            assertThat(source.getAsNonAdmin("/api/admin/peering").status()).isEqualTo(403);
        }
    }

    @Nested
    @DisplayName("over an accepted relationship:")
    class Lending {

        @Test
        @DisplayName("a lent type's items arrive as proxies, read at their source, and go when they go there")
        void itemsArriveAsProxies() {
            String book = type("Book", "title");
            UUID dune = source.item(book, Map.of("title", "Dune"));
            UUID id = accepted(placeholders(book));

            UUID duneHere = await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune), java.util.Optional::isPresent).orElseThrow();
            assertThat(read(book, duneHere)).satisfies(item -> {
                assertThat(item.properties()).containsEntry("title", "Dune");
                assertThat(item.proxy()).isEqualTo(ProjectedProxy.RESOLVED);
            });

            UUID emma = source.item(book, Map.of("title", "Emma"));
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, emma).isPresent());

            source.update(dune, Map.of("title", "Dune Messiah"));
            assertThat(read(book, duneHere).properties()).containsEntry("title", "Dune Messiah");

            source.delete(emma);
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, emma).isEmpty());
        }

        @Test
        @DisplayName("a lent type is searched at its source")
        void aLentTypeIsSearchedAtItsSource() {
            String book = type("Book", "title");
            source.item(book, Map.of("title", "Dune"));
            source.item(book, Map.of("title", "Emma"));
            UUID id = accepted(placeholders(book));
            await().atMost(DELIVERY).until(() -> target.lentType(id, source.type(book).orElseThrow().id()).isPresent());

            assertThat(target.search(book, "title", "Emma")).singleElement()
                    .satisfies(found -> assertThat(found.properties()).containsEntry("title", "Emma"));
        }

        @Test
        @DisplayName("a link type between lent types is lent too, and its links are followed at the source")
        void linksAreFollowedAtTheSource() {
            String author = type("Author", "name");
            String book = type("Book", "title");
            source.linkType(source.type(book).orElseThrow().id(), "writtenBy", source.type(author).orElseThrow().id(), "wrote");
            UUID herbert = source.item(author, Map.of("name", "Frank Herbert"));
            UUID dune = source.item(book, Map.of("title", "Dune"));
            source.link(dune, "writtenBy", herbert);

            UUID id = accepted(placeholders(book), referenced(author));

            UUID duneHere = await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune), java.util.Optional::isPresent).orElseThrow();
            await().atMost(DELIVERY).until(() -> target.read(book, duneHere, "writtenBy").map(item -> item.links().containsKey("writtenBy")).orElse(false));
            assertThat(target.read(book, duneHere, "writtenBy").orElseThrow().links().get("writtenBy")).singleElement().satisfies(link -> {
                assertThat(link.item().itemId()).isEqualTo(herbert);
                assertThat(link.item().properties()).containsEntry("name", "Frank Herbert");
                assertThat(link.item().proxy()).isEqualTo(ProjectedProxy.REACHED);
            });
        }

        @Test
        @DisplayName("a change to what's lent waits for the target's admin, who may decline it or accept it")
        void aChangeWaitsForTheTarget() {
            String book = type("Book", "title");
            String author = type("Author", "name");
            UUID id = accepted(placeholders(book));
            String change = "/api/admin/peering/outbound/" + id + "/change";

            assertThat(source.post(change, Map.of("lends", List.of(placeholders(book).asJson()))).message()).contains("lends already");
            assertThat(source.post(change, Map.of("lends", List.of())).status()).isEqualTo(400);

            source.post(change, Map.of("lends", List.of(placeholders(book).asJson(), referenced(author).asJson()))).ok();
            assertThat(proposalStatus(source.outbound(id))).isEqualTo("PENDING");
            assertThat(proposalStatus(target.inbound(id))).isEqualTo("PENDING");
            target.post("/api/admin/peering/inbound/" + id + "/change/decline", null).ok();
            assertThat(proposalStatus(source.check(id))).isEqualTo("DECLINED");

            source.post(change, Map.of("lends", List.of(placeholders(book).asJson(), referenced(author).asJson()))).ok();
            target.post("/api/admin/peering/inbound/" + id + "/change/accept", null).ok();
            assertThat(proposalStatus(source.check(id))).isEqualTo("ACCEPTED");
            await().atMost(DELIVERY).until(() -> target.lentType(id, source.type(author).orElseThrow().id()).isPresent());
            assertThat(target.post("/api/admin/peering/inbound/" + id + "/change/accept", null).status()).isEqualTo(409);
        }

        @Test
        @DisplayName("a type no longer lent is withdrawn, with its proxies")
        void aTypeNoLongerLentIsWithdrawn() {
            String book = type("Book", "title");
            String author = type("Author", "name");
            UUID dune = source.item(book, Map.of("title", "Dune"));
            UUID id = accepted(placeholders(book), referenced(author));
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isPresent());

            source.post("/api/admin/peering/outbound/" + id + "/change", Map.of("lends", List.of(referenced(author).asJson()))).ok();
            target.post("/api/admin/peering/inbound/" + id + "/change/accept", null).ok();
            source.check(id);

            await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isEmpty());
            assertThat(target.inbound(id).get("lends")).asList().hasSize(1);
        }

        @Test
        @DisplayName("a lent type's new property reaches the target")
        void aNewPropertyReachesTheTarget() {
            String book = type("Book", "title");
            UUID bookId = source.type(book).orElseThrow().id();
            UUID id = accepted(placeholders(book));
            await().atMost(DELIVERY).until(() -> target.lentType(id, bookId).isPresent());

            source.addProperty(bookId, "isbn");

            await().atMost(DELIVERY).untilAsserted(() -> assertThat(target.lentType(id, bookId).orElseThrow().properties())
                    .extracting(p -> p.name()).contains("title", "isbn"));
            await().atMost(DELIVERY).untilAsserted(() -> assertThat(target.inbound(id).get("changesHere")).asList().isNotEmpty());
        }

        @Test
        @DisplayName("revoking gives back everything received, and the source learns it's over")
        void revokingGivesBackEverything() {
            String book = type("Book", "title");
            UUID bookId = source.type(book).orElseThrow().id();
            UUID dune = source.item(book, Map.of("title", "Dune"));
            UUID id = accepted(placeholders(book));
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isPresent());

            assertThat(target.get("/api/admin/peering/inbound/" + id + "/revocation").ok()).containsEntry("proxies", 1);
            assertThat(target.post("/api/admin/peering/inbound/" + id + "/revoke", null).ok()).containsKey("released");

            assertThat(target.proxyFor(id, dune)).isEmpty();
            assertThat(target.type(book)).isEmpty();
            assertThat(source.check(id)).containsEntry("status", "REVOKED");
            assertThat(target.post("/api/admin/peering/inbound/" + id + "/revoke", null).status()).isEqualTo(409);
            assertThat(target.lentType(id, bookId)).isEmpty();
        }

        @Test
        @DisplayName("a source learns of a revocation when its next delivery is refused")
        void aRevocationIsLearnedByDelivering() {
            String book = type("Book", "title");
            UUID id = accepted(placeholders(book));
            await().atMost(DELIVERY).until(() -> target.lentType(id, source.type(book).orElseThrow().id()).isPresent());
            target.post("/api/admin/peering/inbound/" + id + "/revoke", null).ok();

            UUID emma = source.item(book, Map.of("title", "Emma"));

            await().atMost(DELIVERY).until(() -> "REVOKED".equals(source.outbound(id).get("status")));
            assertThat(target.proxyFor(id, emma)).isEmpty();
        }

        @Test
        @DisplayName("a lent type's properties renamed and removed at the source are renamed and removed at the target")
        void renamesAndRemovalsReachTheTarget() {
            String book = type("Book", "title", "subtitle");
            UUID bookId = source.type(book).orElseThrow().id();
            UUID dune = source.item(book, Map.of("title", "Dune"));
            UUID id = accepted(placeholders(book));
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isPresent());

            source.renameProperty(bookId, "title", "name");
            source.removeProperty(bookId, "subtitle");

            await().atMost(DELIVERY).untilAsserted(() -> assertThat(target.lentType(id, bookId).orElseThrow().properties())
                    .extracting(p -> p.name()).containsExactly("name"));
            assertThat(target.read(book, target.proxyFor(id, dune).orElseThrow()).orElseThrow().properties()).containsEntry("name", "Dune");
            await().atMost(DELIVERY).untilAsserted(() -> assertThat(target.inbound(id).get("changesHere").toString()).contains("renamed to"));
        }

        @Test
        @DisplayName("an item's display binary is fetched from its source, through the target")
        void aDisplayBinaryIsFetchedThroughTheTarget() {
            String book = type("Book", "title");
            UUID bookId = source.type(book).orElseThrow().id();
            source.coverAsDisplayBinary(bookId);
            UUID dune = source.item(book, Map.of("title", "Dune"));
            byte[] png = png();
            UUID cover = source.attach(dune, "cover", png);
            UUID id = accepted(placeholders(book));
            UUID duneHere = await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune), java.util.Optional::isPresent).orElseThrow();

            var shown = read(book, duneHere).displayBinary();

            assertThat(shown.id()).isEqualTo(cover.toString());
            assertThat(shown.url()).startsWith("/api/peering/binaries/" + id + "/");
            assertThat(target.getBytes(shown.url())).isEqualTo(png);
        }

        @Test
        @DisplayName("a type sent as placeholders and then as nothing keeps being seen, as referenced, and can be sent again")
        void aTypeMovesBetweenPlaceholdersAndReferenced() {
            String book = type("Book", "title");
            UUID dune = source.item(book, Map.of("title", "Dune"));
            UUID id = accepted(placeholders(book));
            String change = "/api/admin/peering/outbound/" + id + "/change";
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isPresent());

            source.post(change, Map.of("lends", List.of(referenced(book).asJson()))).ok();
            target.post("/api/admin/peering/inbound/" + id + "/change/accept", null).ok();
            source.check(id);
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isEmpty());
            assertThat(target.read(book, dune).orElseThrow().proxy()).isEqualTo(ProjectedProxy.REACHED);

            source.post(change, Map.of("lends", List.of(placeholders(book).asJson()))).ok();
            target.post("/api/admin/peering/inbound/" + id + "/change/accept", null).ok();
            source.check(id);
            await().atMost(DELIVERY).until(() -> target.proxyFor(id, dune).isPresent());
        }

        @Test
        @DisplayName("an item of a referenced type is read at its source, never held")
        void aReferencedItemIsReadAtItsSource() {
            String author = type("Author", "name");
            UUID herbert = source.item(author, Map.of("name", "Frank Herbert"));
            UUID id = accepted(referenced(author));
            await().atMost(DELIVERY).until(() -> target.lentType(id, source.type(author).orElseThrow().id()).isPresent());

            assertThat(target.read(author, herbert).orElseThrow()).satisfies(item -> {
                assertThat(item.properties()).containsEntry("name", "Frank Herbert");
                assertThat(item.proxy()).isEqualTo(ProjectedProxy.REACHED);
            });
            assertThat(target.proxyFor(id, herbert)).isEmpty();
        }
    }

    @Nested
    @DisplayName("what a peer sends is checked:")
    class Checked {

        @Test
        @DisplayName("a request must be signed with the key it carries")
        void aRequestMustBeSignedWithItsOwnKey() {
            var carried = RequestSigning.generateKeyPair();
            var other = RequestSigning.generateKeyPair();
            String body = PeeringDomain.json(Map.of("name", "impostor", "publicKey", RequestSigning.encode(carried.getPublic())));

            Response refused = target.peer("/peering/v1/requests", null, other.getPrivate(), body);

            assertThat(refused.status()).isEqualTo(401);
            assertThat(refused.message()).isEqualTo("The request isn't signed with the key it carries");
        }

        @Test
        @DisplayName("a request that isn't one, has no name, or carries no usable key is refused")
        void aMalformedRequestIsRefused() {
            var keys = RequestSigning.generateKeyPair();
            String key = RequestSigning.encode(keys.getPublic());

            assertThat(target.peer("/peering/v1/requests", null, keys.getPrivate(), "[]").message()).isEqualTo("Not a relationship request");
            assertThat(target.peer("/peering/v1/requests", null, keys.getPrivate(), PeeringDomain.json(Map.of("name", " ", "publicKey", key)))
                    .message()).contains("needs a name");
            assertThat(target.peer("/peering/v1/requests", null, keys.getPrivate(), PeeringDomain.json(Map.of("name", "someone", "publicKey", "not a key")))
                    .status()).isEqualTo(400);
            assertThat(target.peer("/peering/v1/requests", null, keys.getPrivate(), PeeringDomain.json(Map.of("name", "someone", "publicKey", key,
                    "lookups", true, "url", "ftp://elsewhere"))).message()).contains("needs the http(s) URL");
        }

        @Test
        @DisplayName("nothing is answered for a relationship this domain doesn't know, or not signed with its key")
        void unknownRelationshipsAreRefused() {
            var stranger = RequestSigning.generateKeyPair().getPrivate();
            UUID id = accepted(placeholders(type("Book", "title")));

            assertThat(target.peer("/peering/v1/status", UUID.randomUUID(), stranger, "").status()).isEqualTo(401);
            assertThat(target.peer("/peering/v1/deliveries", id, stranger, "{\"messages\":[]}").status()).isEqualTo(401);
            assertThat(source.peer("/peering/v1/lookups", id, stranger, "{\"itemIds\":[]}").status()).isEqualTo(401);
        }

        @Test
        @DisplayName("nothing is delivered over a relationship until it's accepted")
        void deliveriesWaitForAcceptance() {
            UUID id = requested(placeholders(type("Book", "title")));

            Response refused = target.peer("/peering/v1/deliveries", id, source.sourceKey(id), "{\"messages\":[]}");

            assertThat(refused.status()).isEqualTo(403);
            assertThat(refused.message()).isEqualTo("This relationship is pending");
        }

        @Test
        @DisplayName("a target looks up and searches only what's lent to it, and only by what's lent")
        void lookupsAndSearchesStayWithinWhatsLent() {
            String book = type("Book", "title");
            String unlent = type("Ledger", "amount");
            UUID secretLedger = source.item(unlent, Map.of("amount", "100"));
            UUID dune = source.item(book, Map.of("title", "Dune"));
            UUID id = accepted(placeholders(book));
            var key = target.targetKey(id);
            UUID bookId = source.type(book).orElseThrow().id();

            assertThat(source.peer("/peering/v1/lookups", id, key, PeeringDomain.json(Map.of("itemIds", List.of(dune, secretLedger)))).ok().get("items"))
                    .asList().singleElement().asString().contains(dune.toString());
            assertThat(source.peer("/peering/v1/lookups", id, key, "{}").status()).isEqualTo(400);
            assertThat(source.peer("/peering/v1/lookups", id, key, "not json").message()).isEqualTo("Not a lookup");
            assertThat(source.peer("/peering/v1/searches", id, key, PeeringDomain.json(Map.of("originTypeId", source.type(unlent).orElseThrow().id(),
                    "displayBinary", false))).status()).isEqualTo(404);
            assertThat(source.peer("/peering/v1/searches", id, key, PeeringDomain.json(Map.of("originTypeId", bookId, "sortField", "price",
                    "displayBinary", false))).message()).contains("isn't lent");
            assertThat(source.peer("/peering/v1/searches", id, key, "not json").message()).isEqualTo("Not a search");
            assertThat(source.peer("/peering/v1/binaries", id, key, PeeringDomain.json(Map.of("itemId", secretLedger, "binaryId", UUID.randomUUID())))
                    .status()).isEqualTo(404);
        }

        @Test
        @DisplayName("a URL that isn't a peer is said so")
        void aUrlThatIsntAPeerIsSaidSo() throws Exception {
            String book = type("Book", "title");
            HttpServer notAPeer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            answer(notAPeer, "/none", 404, "Not here");
            answer(notAPeer, "/web", 200, "<html>a web page</html>");
            answer(notAPeer, "/nameless", 200, "{\"status\":\"PENDING\"}");
            notAPeer.start();
            try {
                String at = "http://localhost:" + notAPeer.getAddress().getPort();
                assertThat(source.request(at + "/none", placeholders(book)).message()).contains("doesn't accept peering requests");
                assertThat(source.request(at + "/web", placeholders(book)).message()).contains("not as an ntrloc peer would");
                assertThat(source.request(at + "/nameless", placeholders(book)).message()).contains("without a relationship id");
                assertThat(source.get("/api/admin/peering/about?url=" + at + "/web").status()).isEqualTo(404);
            } finally {
                notAPeer.stop(0);
            }
        }

        @Test
        @DisplayName("a domain that can't hold copies refuses what only copies need, and its source won't propose them")
        void whatOnlyCopiesNeedIsRefused() {
            String book = type("Book", "title");
            UUID id = accepted(placeholders(book));
            var key = source.sourceKey(id);
            String typeLentAsCopies = PeeringDomain.json(Map.of("messages", List.of(Map.of("sequence", 1_000_000, "kind", "TYPE_MATERIALIZED",
                    "originTypeId", UUID.randomUUID(), "type", Map.of("name", "Copied", "description", "d", "properties", List.of())))));

            assertThat(target.peer("/peering/v1/content-needed", id, key, "[]").status()).isEqualTo(422);
            assertThat(target.peer("/peering/v1/deliveries", id, key, typeLentAsCopies).message()).contains("can't hold copies");
            assertThat(source.post("/api/admin/peering/outbound/" + id + "/change", Map.of("lends", List.of(copies(book).asJson()))).message())
                    .contains("can't hold copies");
        }
    }

    // ---- Helpers

    private static void answer(HttpServer server, String path, int status, String body) {
        server.createContext(path, exchange -> {
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
    }

    private String type(String name, String... properties) {
        String unique = name + "-" + UUID.randomUUID().toString().substring(0, 8);
        source.itemType(unique, properties);
        return unique;
    }

    private UUID requested(Lend... lends) {
        return UUID.fromString((String) source.request(target, lends).ok().get("relationshipId"));
    }

    // Asked for, accepted by the target's admin, and the source told so: what it lends is on its way.
    private UUID accepted(Lend... lends) {
        UUID id = requested(lends);
        target.post("/api/admin/peering/inbound/" + id + "/accept", null).ok();
        assertThat(source.check(id)).containsEntry("status", "ACCEPTED");
        return id;
    }

    private ProjectedItem read(String typeName, UUID itemId) {
        return target.read(typeName, itemId).orElseThrow();
    }

    // A PNG of its own: the header, then something unique.
    private static byte[] png() {
        byte[] header = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0};
        byte[] tail = UUID.randomUUID().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] bytes = java.util.Arrays.copyOf(header, header.length + tail.length);
        System.arraycopy(tail, 0, bytes, header.length, tail.length);
        return bytes;
    }

    @SuppressWarnings("unchecked")
    private static String proposalStatus(Map<String, Object> relationship) {
        return (String) ((Map<String, Object>) relationship.get("proposal")).get("status");
    }
}
