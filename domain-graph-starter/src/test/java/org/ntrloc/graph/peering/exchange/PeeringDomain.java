/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.PrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.ntrloc.graph.TestDatabases;
import org.ntrloc.graph.inventory.item.projection.ItemReadService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyContainerKind;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.inventory.binary.BinaryProvenance;
import org.ntrloc.graph.inventory.binary.BinaryWriteService;
import org.ntrloc.graph.configuration.schema.mutation.AddPropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateBinaryLinkPerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DeletePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.SetDisplayBinaryMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.PersonalAccessTokenService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.BinaryLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.IdBinaryReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * One whole domain with peering on, in its own Spring context and database, reached over HTTP like any peer. Its admin
 * (the seeded root user) drives the Peering screen's API with a real personal access token; its schema and items are
 * made the way a domain's own code makes them. Each domain is its own Hazelcast cluster of one.
 */
final class PeeringDomain implements AutoCloseable {

    static final String BINARY_BASE = "http://binary";
    private static final String ADMIN = "root@example.com";
    private static final String NON_ADMIN = "carol@example.com";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String name;
    private final int port;
    private final ConfigurableApplicationContext context;
    private final WebTestClient http;
    private final NtrlocPrincipal admin;
    private final String adminToken;
    private final String nonAdminToken;

    private PeeringDomain(String name) {
        this.name = name;
        this.port = freePort();
        this.context = new SpringApplicationBuilder(PeeringDomainApplication.class).run(
                "--server.port=" + port,
                "--spring.datasource.url=" + TestDatabases.create("peering_" + name),
                "--spring.datasource.username=" + TestDatabases.username(),
                "--spring.datasource.password=" + TestDatabases.password(),
                "--spring.application.name=peering-" + name,
                "--binary.storage.block.location=target/test-binary-storage-peering-" + name,
                // Tests ask for a relationship's status themselves, when they mean to learn it.
                "--ntrloc.peering.request-poll-interval=3600000",
                "--ntrloc.peering.accepted-poll-interval=3600000",
                // A peer that can't be reached is a problem after seconds, not minutes, so tests needn't wait.
                "--ntrloc.peering.unreachable-after=PT3S",
                "--ntrloc.peering.failing-after=PT2S",
                "--ntrloc.peering.poll-interval=1000");
        this.http = WebTestClient.bindToServer().baseUrl(url()).responseTimeout(Duration.ofSeconds(30)).build();
        var root = bean(UserStore.class).findUserByEmail(ADMIN).orElseThrow();
        this.admin = TestPrincipals.of(root.id(), root.displayName(), root.email(), Set.of(), true);
        this.adminToken = tokenFor(ADMIN);
        this.nonAdminToken = tokenFor(NON_ADMIN);
        // Named and reachable, as its admin sets it up on the Peering screen.
        put("/api/admin/peering/self", Map.of("name", name, "url", url())).ok();
    }

    static PeeringDomain start(String name) {
        return new PeeringDomain(name);
    }

    String name() {
        return name;
    }

    String url() {
        return "http://localhost:" + port;
    }

    int port() {
        return port;
    }

    /** A new admin who signs in with a password, as a person at this domain's admin UI would. */
    LocalLogin localAdmin() {
        String email = "peering-ui-" + UUID.randomUUID() + "@example.com";
        String password = UUID.randomUUID().toString();
        var store = bean(UserStore.class);
        var user = store.createUser("Peering Admin", email, true);
        store.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(password));
        return new LocalLogin(email, password);
    }

    record LocalLogin(String email, String password) {
    }

    <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    // ---- The Peering screen's API, as this domain's admin

    Response get(String path) {
        return call(HttpMethod.GET, path, null, adminToken);
    }

    Response delete(String path) {
        return call(HttpMethod.DELETE, path, null, adminToken);
    }

    Response post(String path, @Nullable Object body) {
        return call(HttpMethod.POST, path, body, adminToken);
    }

    Response put(String path, @Nullable Object body) {
        return call(HttpMethod.PUT, path, body, adminToken);
    }

    /** What a GET answers, as bytes; it must succeed. */
    byte[] getBytes(String path) {
        return http.get().uri(path).header(HttpHeaders.AUTHORIZATION, adminToken).exchange().expectStatus().isOk()
                .expectBody(byte[].class).returnResult().getResponseBody();
    }

    Response getAsNonAdmin(String path) {
        return call(HttpMethod.GET, path, null, nonAdminToken);
    }

    /** Asks the target for a relationship lending what's given; the answer, as this domain records it. */
    Response request(PeeringDomain target, Lend... lends) {
        return request(target.url(), lends);
    }

    Response request(String targetUrl, Lend... lends) {
        return post("/api/admin/peering/outbound", Map.of("url", targetUrl, "lends", Arrays.stream(lends).map(Lend::asJson).toList()));
    }

    Map<String, Object> outbound(UUID relationshipId) {
        return relationships("outbound").stream().filter(r -> relationshipId.toString().equals(r.get("relationshipId"))).findFirst().orElseThrow();
    }

    Map<String, Object> inbound(UUID relationshipId) {
        return relationships("inbound").stream().filter(r -> relationshipId.toString().equals(r.get("relationshipId"))).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> relationships(String direction) {
        return (List<Map<String, Object>>) get("/api/admin/peering").json().get(direction);
    }

    /** Asks the target how the relationship stands, as the source's scheduled check would; the relationship as it is now. */
    Map<String, Object> check(UUID relationshipId) {
        return post("/api/admin/peering/outbound/" + relationshipId + "/check", null).ok();
    }

    // ---- As a peer calls it

    /**
     * Calls a peer endpoint as a peer would: signed with the key given, for the relationship given (null: a request for
     * a new relationship, signed for that).
     */
    Response peer(String path, @Nullable UUID relationshipId, PrivateKey key, String body) {
        Instant now = Instant.now();
        String subject = relationshipId == null ? RequestSigning.REQUEST_SUBJECT : relationshipId.toString();
        var request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .header(RequestSigning.TIMESTAMP_HEADER, Long.toString(now.toEpochMilli()))
                .header(RequestSigning.SIGNATURE_HEADER, RequestSigning.sign(key, subject, now, body));
        if (relationshipId != null) request = request.header(RequestSigning.RELATIONSHIP_HEADER, subject);
        var result = request.bodyValue(body).exchange().expectBody(String.class).returnResult();
        return new Response(result.getStatus().value(), result.getResponseBody());
    }

    /** The key this domain signs with as the source of a relationship it asked for. */
    PrivateKey sourceKey(UUID relationshipId) {
        PeeringRelationshipStore store = bean(PeeringRelationshipStore.class);
        return RequestSigning.decodePrivateKey(store.privateKey(store.outbound(relationshipId).orElseThrow()));
    }

    /** The key this domain signs with as the target of a relationship asked of it. */
    PrivateKey targetKey(UUID relationshipId) {
        PeeringRelationshipStore store = bean(PeeringRelationshipStore.class);
        return RequestSigning.decodePrivateKey(store.targetPrivateKey(store.inbound(relationshipId).orElseThrow()));
    }

    static String json(Object value) {
        return JSON.writeValueAsString(value);
    }

    // ---- Its own schema and items

    UUID itemType(String typeName, String... properties) {
        bean(SchemaService.class).applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "made by a peering test",
                Arrays.stream(properties).map(p -> new CreatePropertyDefinitionMutation(p, p, PropertyType.STRING, PropertyCardinality.SINGLE,
                        PropertyUsage.OPTIONAL, false)).toList(), null, false, null)));
        return type(typeName).orElseThrow().id();
    }

    void renameType(String from, String to) {
        var type = type(from).orElseThrow();
        bean(SchemaService.class).applyMutations(List.of(new UpdateItemDefinitionMutation(type.id(), to, type.description(), type.supertypeId(),
                type.abstractType(), type.displayLabelPattern())));
    }

    /** The Operations screen's problems, as this domain's admin sees them. */
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> problems() {
        var response = get("/api/admin/operations/problems");
        if (response.status() != 200) throw new AssertionError("Expected success, got " + response.status() + ": " + response.body());
        return JSON.readValue(response.body(), List.class);
    }

    /** This domain's own peering problem about a relationship, if there is one. */
    Optional<Map<String, Object>> peeringProblem(UUID relationshipId) {
        return problems().stream().filter(p -> "peering".equals(p.get("area")) && String.valueOf(p.get("key")).contains(":" + relationshipId))
                .findFirst();
    }

    org.springframework.jdbc.core.simple.JdbcClient jdbc() {
        return bean(org.springframework.jdbc.core.simple.JdbcClient.class);
    }

    /** What this domain's outbox holds of a kind over a relationship, oldest first: each message's refusal, if any, and text. */
    List<Map<String, Object>> outbox(UUID relationshipId, String kind) {
        return bean(org.springframework.jdbc.core.simple.JdbcClient.class).sql("""
                SELECT refusal, last_error, delivered_at IS NOT NULL AS delivered FROM peering_outbox
                WHERE relationship_id = :id AND kind = :kind ORDER BY sequence_number
                """).param("id", relationshipId).param("kind", kind).query().listOfRows();
    }

    void addProperty(UUID itemTypeId, String property) {
        bean(SchemaService.class).applyMutations(List.of(new AddPropertyDefinitionMutation(PropertyContainerKind.ITEM, itemTypeId, property, property,
                PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)));
    }

    void renameProperty(UUID itemTypeId, String from, String to) {
        var property = type(itemTypeId).properties().stream().filter(p -> p.name().equals(from)).findFirst().orElseThrow();
        bean(SchemaService.class).applyMutations(List.of(new UpdatePropertyDefinitionMutation(property.id(), to, to, PropertyCardinality.SINGLE,
                PropertyUsage.OPTIONAL, false)));
    }

    void removeProperty(UUID itemTypeId, String property) {
        bean(SchemaService.class).applyMutations(List.of(new DeletePropertyDefinitionMutation(
                type(itemTypeId).properties().stream().filter(p -> p.name().equals(property)).findFirst().orElseThrow().id())));
    }

    /** Gives the type a "cover" binary link for images, shown as its items' display binary. */
    void coverAsDisplayBinary(UUID itemTypeId) {
        SchemaService schema = bean(SchemaService.class);
        schema.applyMutations(List.of(new CreateBinaryLinkDefinitionMutation(new CreateBinaryLinkPerspectiveDefinitionMutation(itemTypeId, null,
                "cover", "made by a peering test", 0, 1, "image"), List.of(), List.of())));
        schema.applyMutations(List.of(new SetDisplayBinaryMutation(itemTypeId, type(itemTypeId).binaryLinks().get("cover").id())));
    }

    /** Stores the content and attaches it to the item through the binary link; the binary's id. */
    UUID attach(UUID itemId, String binaryLink, byte[] content) {
        UUID binary;
        try {
            binary = bean(BinaryWriteService.class).store(BinaryProvenance.uploadedBy(admin.id()), new ByteArrayInputStream(content));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        bean(MutationRequestProcessor.class).process(new MutationRequest(List.of(), List.of(),
                List.of(new BinaryLinkCreateMutation(new ExistingItemReference(itemId), binaryLink, new IdBinaryReference(binary), Map.of())), null), admin);
        return binary;
    }

    void linkType(UUID typeA, String perspectiveA, UUID typeB, String perspectiveB) {
        bean(SchemaService.class).applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(typeA, perspectiveA, "made by a peering test", 0, null),
                new CreatePerspectiveDefinitionMutation(typeB, perspectiveB, "made by a peering test", 0, null)))));
    }

    AdminItemDefinitionView type(UUID itemTypeId) {
        return bean(SchemaService.class).getAdminSchema().items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst().orElseThrow();
    }

    Optional<AdminItemDefinitionView> type(String typeName) {
        return bean(SchemaService.class).getAdminSchema().items().stream().filter(t -> t.name().equals(typeName)).findFirst();
    }

    UUID item(String typeName, Map<String, Object> values) {
        return bean(MutationRequestProcessor.class).process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, values)), List.of()), admin)
                .items().getFirst().itemId();
    }

    void update(UUID itemId, Map<String, Object> values) {
        bean(MutationRequestProcessor.class).process(new MutationRequest(List.of(new ItemUpdateMutation(itemId, values)), List.of()), admin);
    }

    void delete(UUID itemId) {
        bean(MutationRequestProcessor.class).process(new MutationRequest(List.of(new ItemDeleteMutation(itemId)), List.of()), admin);
    }

    void link(UUID itemId, String perspective, UUID targetId) {
        bean(MutationRequestProcessor.class).process(new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(new ExistingItemReference(itemId), perspective, new ExistingItemReference(targetId), Map.of()))), admin);
    }

    // ---- What it holds of another domain's, and reading it

    /** The proxy held here for an item at the other end of the relationship, if one is. */
    Optional<UUID> proxyFor(UUID relationshipId, UUID originItemId) {
        return bean(PeeringOrigins.class).localItemId(new ForeignOrigin(relationshipId.toString(), originItemId));
    }

    /** The type held here for a type lent over the relationship, if one is. */
    Optional<AdminItemDefinitionView> lentType(UUID relationshipId, UUID originTypeId) {
        return bean(PeeringOrigins.class).localTypeId(new ForeignOrigin(relationshipId.toString(), originTypeId))
                .flatMap(id -> bean(SchemaService.class).getAdminSchema().items().stream().filter(t -> t.id().equals(id)).findFirst());
    }

    Optional<ProjectedItem> read(String typeName, UUID itemId, String... links) {
        Map<String, LinkProjectionSpec> followed = new java.util.LinkedHashMap<>();
        for (String link : links) followed.put(link, new LinkProjectionSpec(null));
        return bean(ItemReadService.class).project(new ItemProjectionSpec(typeName, itemId, followed, null, null, null, true), BINARY_BASE, admin);
    }

    List<ProjectedItem> search(String typeName, String property, String value) {
        return bean(ItemReadService.class).project(new CollectionProjectionSpec(typeName, null, null, null,
                new PropertyValuePredicate(property, Operator.EQUALS, value), null, null, null, 0, 10, null, null, null, null, null, true), BINARY_BASE, admin).items();
    }

    @Override
    public void close() {
        context.close();
    }

    private String tokenFor(String email) {
        var user = bean(UserStore.class).findUserByEmail(email).orElseThrow();
        return "Bearer " + bean(PersonalAccessTokenService.class).issueForUser(user.id(), "peering-test", null).rawToken();
    }

    private Response call(HttpMethod method, String path, @Nullable Object body, String token) {
        var request = http.method(method).uri(path).header(HttpHeaders.AUTHORIZATION, token);
        var sent = body == null ? request : request.contentType(MediaType.APPLICATION_JSON).bodyValue(body);
        var result = sent.exchange().expectBody(String.class).returnResult();
        return new Response(result.getStatus().value(), result.getResponseBody());
    }

    private static int freePort() {
        return org.ntrloc.graph.TestPorts.unused();
    }

    /** What a type is lent as: what's sent of its items, and whether the target may see them. */
    record Lend(String type, String send, boolean access) {
        static Lend placeholders(String type) {
            return new Lend(type, "PLACEHOLDER", true);
        }

        static Lend referenced(String type) {
            return new Lend(type, "NONE", true);
        }

        static Lend copies(String type) {
            return new Lend(type, "MATERIALIZED", false);
        }

        Map<String, Object> asJson() {
            return Map.of("type", type, "send", send, "access", access);
        }
    }

    /** An HTTP answer: its status, and its body as JSON. */
    record Response(int status, @Nullable String body) {
        @SuppressWarnings("unchecked")
        Map<String, Object> json() {
            return body == null || body.isBlank() ? Map.of() : JSON.readValue(body, Map.class);
        }

        Map<String, Object> ok() {
            if (status / 100 != 2) throw new AssertionError("Expected success, got " + status + ": " + body);
            return json();
        }

        String message() {
            return String.valueOf(json().get("message"));
        }
    }
}
