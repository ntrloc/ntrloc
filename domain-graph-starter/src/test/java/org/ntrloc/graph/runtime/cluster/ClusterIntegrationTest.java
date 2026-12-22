package org.ntrloc.graph.runtime.cluster;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.ntrloc.graph.configuration.access.lang.predicate.AddCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.End;
import org.ntrloc.graph.configuration.access.lang.predicate.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.predicate.Route;
import org.ntrloc.graph.configuration.access.lang.predicate.Start;
import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.ntrloc.graph.configuration.access.category.CategoryRecalculationStore;
import org.ntrloc.graph.inventory.item.conformance.ConformancePromotionStore;
import org.ntrloc.graph.inventory.item.conformance.ConformancePromotions;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.pipeline.PipelineService;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import com.hazelcast.core.HazelcastInstance;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.ntrloc.graph.TestApplication;
import org.ntrloc.graph.TestDatabases;
import org.ntrloc.graph.inventory.item.conformance.LinkConformancePromotionStore;
import org.ntrloc.graph.inventory.item.conformance.LinkConformancePromotions;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.conformance.LinkConformanceRegister;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.security.identity.user.PersonalAccessTokenService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.security.identity.signin.KeycloakContainers;
import org.ntrloc.graph.security.identity.signin.OidcProviderService;
import org.ntrloc.graph.security.identity.signin.SamlProviderService;
import org.ntrloc.graph.security.identity.signin.SamlProviderService.SamlProvider;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.GenericContainer;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Two complete ntrloc nodes in one JVM, joined into one Hazelcast cluster through the tcp-ip
 * strategy on localhost, sharing one Postgres -- the shape of a real deployment behind a load
 * balancer. Started once for every scenario here. Each node has its own HTTP and Hazelcast port;
 * the nodes start one after the other, and only node A seeds the test data (seeding isn't
 * something two nodes should race to do).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("A two-node cluster")
class ClusterIntegrationTest {

    // One database for every node: they're one cluster.
    private static final String DATABASE = TestDatabases.create("cluster");
    private static final GenericContainer<?> KEYCLOAK = KeycloakContainers.shared();
    private static final String ROOT = "root@example.com";
    private static final String PASSWORD = "s3cret!";
    private static final String SSO_USER = "existing.user";
    private static final String SSO_EMAIL = "existing.user@example.org";
    private static final String SAML_ID = "corporate-saml";
    private static final Duration PROPAGATION = Duration.ofSeconds(10);

    private String members;
    private ConfigurableApplicationContext nodeA;
    private ConfigurableApplicationContext nodeB;
    private WebTestClient a;
    private WebTestClient b;
    private String rootToken;
    private LoadBalancer loadBalancer;

    @BeforeAll
    void startCluster() throws IOException {
        int hazelcastPortA = freePort();
        int hazelcastPortB = freePort();
        members = "127.0.0.1:" + hazelcastPortA + ",127.0.0.1:" + hazelcastPortB;
        nodeA = startNode(hazelcastPortA, members, true);
        nodeB = startNode(hazelcastPortB, members, false);
        a = clientFor(nodeA);
        b = clientFor(nodeB);
        rootToken = tokenFor(ROOT);
        loadBalancer = new LoadBalancer(httpPort(nodeA), httpPort(nodeB));
    }

    @AfterAll
    void stopCluster() throws IOException {
        if (loadBalancer != null) {
            loadBalancer.close();
        }
        if (nodeB != null) {
            nodeB.close();
        }
        if (nodeA != null) {
            nodeA.close();
        }
    }

    @Nested
    @DisplayName("keeps its nodes in step:")
    class Coordination {

        @Test
        @DisplayName("one cluster with exactly one leader")
        void formsOneClusterWithOneLeader() {
            ClusterService clusterA = nodeA.getBean(ClusterService.class);
            ClusterService clusterB = nodeB.getBean(ClusterService.class);

            assertThat(clusterA.getClusterMembers()).hasSize(2).isEqualTo(clusterB.getClusterMembers());
            assertThat(clusterA.isLeaderNode()).isNotEqualTo(clusterB.isLeaderNode());
        }

        @Test
        @DisplayName("a schema change made on one node shows on the other")
        void schemaChangeReachesTheOtherNode() {
            String itemType = "ClusterTest-" + UUID.randomUUID();

            createItemType(a, itemType);

            await().atMost(PROPAGATION).untilAsserted(() -> assertThat(schemaAs(b, "/api/admin/schema", rootToken)).contains(itemType));
        }

        @Test
        @DisplayName("a role assigned on one node is enforced on the other")
        void permissionGrantReachesTheOtherNode() {
            UUID carol = nodeA.getBean(UserStore.class).findUserByEmail("carol@example.com").orElseThrow().id();
            UUID publicDoc = itemTypeId("AclTestPublicDoc");
            String carolsToken = tokenFor("carol@example.com");
            assertThat(schemaAs(b, "/api/schema/projection", carolsToken)).doesNotContain("AclTestPublicDoc");

            UUID role = publicDocViewersRole(publicDoc);
            changeAssignment(true, role, carol);
            try {
                await().atMost(PROPAGATION).untilAsserted(() -> assertThat(schemaAs(b, "/api/schema/projection", carolsToken)).contains("AclTestPublicDoc"));
            } finally {
                changeAssignment(false, role, carol);
            }
            await().atMost(PROPAGATION).untilAsserted(() -> assertThat(schemaAs(b, "/api/schema/projection", carolsToken)).doesNotContain("AclTestPublicDoc"));
        }

        @Test
        @DisplayName("a group membership changed on one node applies on the other at once")
        void membershipChangeReachesTheOtherNode() {
            UUID carol = nodeA.getBean(UserStore.class).findUserByEmail("carol@example.com").orElseThrow().id();
            UUID viewers = nodeA.getBean(UserGroupStore.class).findUserGroupByName("viewers").orElseThrow().id();
            String carolsToken = tokenFor("carol@example.com");
            // Carol is now cached on node B, without viewers, whose grants include AclTestPublicDoc.
            assertThat(schemaAs(b, "/api/schema/projection", carolsToken)).doesNotContain("AclTestPublicDoc");

            nodeA.getBean(UserService.class).addMember(carol, viewers);
            try {
                await().atMost(PROPAGATION).untilAsserted(() -> assertThat(schemaAs(b, "/api/schema/projection", carolsToken)).contains("AclTestPublicDoc"));
            } finally {
                nodeA.getBean(UserService.class).removeMember(carol, viewers);
            }
            await().atMost(PROPAGATION).untilAsserted(() -> assertThat(schemaAs(b, "/api/schema/projection", carolsToken)).doesNotContain("AclTestPublicDoc"));
        }

        @Test
        @DisplayName("an event published on one node reaches live connections on the other")
        void eventReachesLiveConnectionsOnTheOtherNode() throws Exception {
            HttpResponse<Stream<String>> events = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create(baseUrl(nodeB) + "/api/events?types=schemaChanged"))
                            .header(HttpHeaders.AUTHORIZATION, rootToken).GET().build(),
                    HttpResponse.BodyHandlers.ofLines());
            assertThat(events.statusCode()).isEqualTo(200);
            try (Stream<String> lines = events.body()) {
                CompletableFuture<Boolean> received = CompletableFuture.supplyAsync(
                        () -> lines.anyMatch(line -> line.replace(" ", "").equals("event:schemaChanged")));

                createItemType(a, "ClusterEventTest-" + UUID.randomUUID());

                assertThat(received.get(PROPAGATION.toSeconds(), TimeUnit.SECONDS)).isTrue();
            }
        }
    }

    @Nested
    @DisplayName("shares sessions between its nodes:")
    class Sessions {

        @Test
        @DisplayName("a session started on one node is honored on the other")
        void sessionStartedOnOneNodeIsValidOnTheOther() {
            String email = createLocalUser();

            ResponseCookie session = logIn(a, email);

            me(b, session.getValue()).expectStatus().isOk().expectBody().jsonPath("$.email").isEqualTo(email);
        }

        @Test
        @DisplayName("signing out on any node ends the session everywhere")
        void signingOutOnOneNodeEndsTheSessionEverywhere() {
            ResponseCookie session = logIn(a, createLocalUser());
            me(a, session.getValue()).expectStatus().isOk();
            me(b, session.getValue()).expectStatus().isOk();

            b.get().uri("/logout").cookie(session.getName(), session.getValue()).exchange().expectStatus().is3xxRedirection();

            me(a, session.getValue()).expectStatus().is3xxRedirection();
            me(b, session.getValue()).expectStatus().is3xxRedirection();
        }

        // The sign-in's state -- which request the provider is answering -- lives in the session.
        @Test
        @DisplayName("an OIDC sign-in started on one node can finish on the other")
        void oidcSignInCanFinishOnTheOtherNode() {
            assertSignInFinishesOnTheOtherNode("/oauth2/authorization/" + KeycloakContainers.REGISTRATION_ID);
        }

        // SAML also has the provider's response arrive as a POST, checked against the saved request.
        @Test
        @DisplayName("a SAML sign-in started on one node can finish on the other")
        void samlSignInCanFinishOnTheOtherNode() {
            assertSignInFinishesOnTheOtherNode("/saml2/authenticate/" + SAML_ID);
        }

        private void assertSignInFinishesOnTheOtherNode(String signInPath) {
            registerSsoProviders();
            SsoBrowser browser = new SsoBrowser(loadBalancer);

            browser.sendTo(LoadBalancer.NODE_A);
            HttpResponse<String> loginForm = browser.open(loadBalancer.url(signInPath));
            browser.sendTo(LoadBalancer.NODE_B);
            HttpResponse<String> end = browser.signIn(loginForm, SSO_USER, KeycloakContainers.USER_PASSWORD);

            assertThat(end.uri().toString()).as("where the sign-in ended").doesNotContain("error");
            String session = browser.session(loadBalancer.url("/")).orElseThrow();
            me(a, session).expectStatus().isOk().expectBody().jsonPath("$.email").isEqualTo(SSO_EMAIL);
            me(b, session).expectStatus().isOk();
        }
    }

    @Nested
    @DisplayName("applies sign-in provider changes on every node:")
    class SignInProviders {

        @BeforeEach
        void registerProviders() {
            registerSsoProviders();
        }

        // Each node caches a provider's settings until it's saved again. Node B has them cached
        // from a sign-in it already started, so only a save made on node A can change its mind.
        @Test
        @DisplayName("an OIDC provider edited on one node signs in with the new settings on the other")
        void editingAnOidcProviderReachesTheOtherNode() {
            String signIn = "/oauth2/authorization/" + KeycloakContainers.REGISTRATION_ID;
            assertThat(reachesTheProviderThroughNodeB(signIn)).isTrue();

            OidcProviderService providers = nodeA.getBean(OidcProviderService.class);
            var current = providers.list().stream()
                    .filter(p -> p.provider().registrationId().equals(KeycloakContainers.REGISTRATION_ID))
                    .findFirst().orElseThrow().provider();
            providers.update(current.registrationId(), new OidcProviderService.OidcProvider(current.registrationId(),
                    current.displayName(), current.issuerUri(), "a-client-keycloak-doesnt-know", current.scopes(), true), null, null);

            assertThat(reachesTheProviderThroughNodeB(signIn)).as("Keycloak's login form, for an unknown client").isFalse();
        }

        @Test
        @DisplayName("a SAML provider edited on one node signs in with the new settings on the other")
        void editingASamlProviderReachesTheOtherNode() {
            String signIn = "/saml2/authenticate/" + SAML_ID;
            assertThat(reachesTheProviderThroughNodeB(signIn)).isTrue();

            nodeA.getBean(SamlProviderService.class).update(SAML_ID, new SamlProvider(SAML_ID, "Corporate SSO",
                    KeycloakContainers.samlMetadataUri(KEYCLOAK).replace("/realms/ntrloc/", "/realms/no-such-realm/"),
                    "email", "displayName", true), null);

            assertThat(reachesTheProviderThroughNodeB(signIn)).as("Keycloak's login form, for metadata that isn't there").isFalse();
        }

        private boolean reachesTheProviderThroughNodeB(String signInPath) {
            SsoBrowser browser = new SsoBrowser(loadBalancer);
            browser.sendTo(LoadBalancer.NODE_B);
            return browser.showsLoginForm(browser.open(loadBalancer.url(signInPath)));
        }
    }

    // The load balancer terminates HTTPS; the nodes see plain HTTP plus its X-Forwarded-* headers,
    // and must describe themselves by the public address the browser used.
    @Nested
    @DisplayName("behind an HTTPS load balancer:")
    class BehindTheLoadBalancer {

        @Test
        @DisplayName("sends the browser to the login page at the public address")
        void redirectsToThePublicAddress() {
            HttpResponse<String> response = new SsoBrowser(loadBalancer).get(loadBalancer.url("/api/account/me"));

            assertThat(response.statusCode()).isEqualTo(302);
            assertThat(response.headers().firstValue("Location")).hasValue(loadBalancer.url("/login"));
        }

        @Test
        @DisplayName("marks the session cookie Secure")
        void sessionCookieIsSecure() {
            String email = createLocalUser();

            HttpResponse<String> response = new SsoBrowser(loadBalancer).post(loadBalancer.url("/login"),
                    "username=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password=" + PASSWORD);

            assertThat(response.headers().allValues("Set-Cookie"))
                    .anySatisfy(cookie -> assertThat(cookie).startsWith("SESSION=").containsIgnoringCase("; Secure"));
        }

        @Test
        @DisplayName("gives the OIDC provider a redirect URI at the public address")
        void oidcRedirectUriIsPublic() {
            registerSsoProviders();

            HttpResponse<String> response = new SsoBrowser(loadBalancer)
                    .get(loadBalancer.url("/oauth2/authorization/" + KeycloakContainers.REGISTRATION_ID));

            String redirectUri = UriComponentsBuilder.fromUriString(response.headers().firstValue("Location").orElseThrow())
                    .build().getQueryParams().getFirst("redirect_uri");
            assertThat(URLDecoder.decode(redirectUri, StandardCharsets.UTF_8))
                    .isEqualTo(loadBalancer.url("/login/oauth2/code/" + KeycloakContainers.REGISTRATION_ID));
        }

        @Test
        @DisplayName("publishes SAML metadata at the public address")
        void samlMetadataIsPublic() {
            registerSsoProviders();

            String metadata = new SsoBrowser(loadBalancer).get(loadBalancer.url("/saml2/metadata/" + SAML_ID)).body();

            assertThat(metadata)
                    .contains("entityID=\"" + loadBalancer.url("/saml2/metadata/" + SAML_ID) + "\"")
                    .contains("Location=\"" + loadBalancer.url("/login/saml2/sso/" + SAML_ID) + "\"");
        }

        // No pinning: nginx's round-robin decides, and its access log shows both nodes took part.
        @Test
        @DisplayName("keeps a browser signed in whichever node serves it")
        void staysSignedInAcrossRoundRobin() {
            String email = createLocalUser();
            SsoBrowser browser = new SsoBrowser(loadBalancer);
            browser.post(loadBalancer.url("/login"), "username=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password=" + PASSWORD);
            String me = "/api/account/me?check=" + UUID.randomUUID();

            for (int i = 0; i < 6; i++) {
                HttpResponse<String> response = browser.get(loadBalancer.url(me));
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).contains(email);
            }

            assertThat(loadBalancer.nodesThatServed(me)).containsExactlyInAnyOrder(httpPort(nodeA), httpPort(nodeB));
        }
    }

    @Nested
    @DisplayName("survives losing a node:")
    class LosingANode {

        // A third node joins, holds some of the sessions, and crashes -- no graceful hand-off, so
        // only the backup copies Hazelcast keeps on the other nodes can save those sessions.
        @Test
        @DisplayName("sessions held by a crashed node live on in the others")
        void sessionsSurviveANodeCrash() throws IOException {
            int hazelcastPortC = freePort();
            ConfigurableApplicationContext nodeC = startNode(hazelcastPortC, members + ",127.0.0.1:" + hazelcastPortC, false);
            try {
                HazelcastInstance hazelcastC = nodeC.getBean(ClusterService.class).getHazelcastInstance();
                await().atMost(PROPAGATION).until(() -> nodeA.getBean(ClusterService.class).getClusterMembers().size() == 3);
                String email = createLocalUser();
                List<String> sessions = IntStream.range(0, 20).mapToObj(i -> logIn(a, email).getValue()).toList();
                assertThat(sessions).as("sessions node C holds").anyMatch(session -> heldBy(hazelcastC, session));

                hazelcastC.getLifecycleService().terminate();

                await().atMost(Duration.ofSeconds(30)).until(() -> nodeA.getBean(ClusterService.class).getClusterMembers().size() == 2);
                for (String session : sessions) {
                    me(a, session).expectStatus().isOk();
                    me(b, session).expectStatus().isOk();
                }
                assertThat(nodeA.getBean(ClusterService.class).isLeaderNode())
                        .isNotEqualTo(nodeB.getBean(ClusterService.class).isLeaderNode());
            } finally {
                nodeC.close();
            }
        }

        // A third node works a category recalculation alone (the others' workers stopped) and dies midway: once items
        // past its saved cursor have committed, the database ends its connections at once, as a killed pod's are, and
        // its batch rolls back. The others go on from the saved cursor, and every item ends as an uninterrupted pass
        // leaves it: categorized once (docs/ntrloc-changesets-plan.md step 5.6).
        @Test
        @DisplayName("a category recalculation a crashed node was working is finished by the others")
        void aRecalculationSurvivesANodeCrash() throws Exception {
            String itemType = "RecalcTest-" + UUID.randomUUID();
            createItemType(a, itemType);
            UUID itemTypeId = itemTypeId(itemType);
            UUID category = nodeA.getBean(AccessService.class).createCategory("Recalc " + UUID.randomUUID(), null, "ITEM_TYPE", itemTypeId).id();
            UUID root = nodeA.getBean(UserStore.class).findUserByEmail(ROOT).orElseThrow().id();
            // Enough items that the crashing node is still under way when it's caught mid-batch, however warm the JVM is
            // (all nodes share it, and earlier tests warm it up).
            List<UUID> items = createItems(itemTypeId, 3000, root);
            List<BackgroundWorker> others = List.of(nodeA.getBean(BackgroundWorker.class), nodeB.getBean(BackgroundWorker.class));
            others.forEach(BackgroundWorker::stop);
            int hazelcastPortC = freePort();
            ConfigurableApplicationContext nodeC = startNode(hazelcastPortC, members + ",127.0.0.1:" + hazelcastPortC, false,
                    "--ntrloc.background.batch-size=50", "--ntrloc.background.poll=PT0.2S",
                    "--spring.datasource.hikari.data-source-properties.ApplicationName=" + CRASHING_NODE);
            CategoryRecalculationStore passes = nodeA.getBean(CategoryRecalculationStore.class);
            try {
                assertThat(nodeA.getBean(PipelineService.class).save(itemTypeId, addsAlways(category),
                        new PipelineLayout(Map.of(), Map.of()), root)).isPresent();
                await().atMost(PROPAGATION).until(() -> passOf(passes, itemTypeId).map(p -> p.itemsDone() >= 50).orElse(false));
                await().atMost(PROPAGATION).pollInterval(Duration.ofMillis(5))
                        .until(() -> isMidBatch(itemTypeId) && categorized(itemTypeId, category) > passOf(passes, itemTypeId).orElseThrow().itemsDone());

                cutConnections(CRASHING_NODE);
                nodeC.getBean(ClusterService.class).getHazelcastInstance().getLifecycleService().terminate();
                nodeC.getBean(javax.sql.DataSource.class).unwrap(HikariDataSource.class).close();

                CategoryRecalculationStore.Pass left = passOf(passes, itemTypeId).orElseThrow();
                assertThat(left.itemsLeft()).as("items the crashed node left").isPositive();
                assertThat(categorized(itemTypeId, category)).as("items done past the saved cursor: the crash came mid-batch")
                        .isGreaterThan(left.itemsDone());
            } finally {
                nodeC.close();
                others.forEach(BackgroundWorker::start);
            }

            await().atMost(Duration.ofSeconds(60)).until(() -> passOf(passes, itemTypeId).isEmpty());
            RegisterStoreReader register = nodeA.getBean(RegisterStoreReader.class);
            LedgerStoreReader ledger = nodeA.getBean(LedgerStoreReader.class);
            assertThat(items).allSatisfy(item -> {
                assertThat(register.getCategoryIdsForItem(item)).containsExactly(category);
                assertThat(ledger.readItemStream(item)).as("the item's entries: created, then categorized once").hasSize(2);
            });
            assertThat(passes.failures()).isEmpty();
        }

        // A third node works a promotion alone and dies partway (docs/ntrloc-schema-evolution-plan.md step 2.4). A batch
        // is one transaction, so nothing past the saved cursor was promoted; the others go on from there, and every
        // item ends where its values put it.
        @Test
        @DisplayName("a promotion a crashed node was working is finished by the others")
        void aPromotionSurvivesANodeCrash() throws Exception {
            SchemaService schema = nodeA.getBean(SchemaService.class);
            String itemType = "PromotionTest-" + UUID.randomUUID();
            schema.applyMutations(List.of(new CreateItemDefinitionMutation(itemType, "d", List.of(new CreatePropertyDefinitionMutation(
                    "notes", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), null, false, null)));
            UUID itemTypeId = itemTypeId(itemType);
            UUID notes = schema.getAdminSchema().items().stream().filter(t -> t.id().equals(itemTypeId)).findFirst().orElseThrow()
                    .properties().getFirst().id();
            UUID root = nodeA.getBean(UserStore.class).findUserByEmail(ROOT).orElseThrow().id();
            List<UUID> withNotes = createItems(itemTypeId, 1500, root, Map.of(notes, "Signed"));
            List<UUID> withoutNotes = createItems(itemTypeId, 1500, root, Map.of());
            List<BackgroundWorker> others = List.of(nodeA.getBean(BackgroundWorker.class), nodeB.getBean(BackgroundWorker.class));
            others.forEach(BackgroundWorker::stop);
            int hazelcastPortC = freePort();
            ConfigurableApplicationContext nodeC = startNode(hazelcastPortC, members + ",127.0.0.1:" + hazelcastPortC, false,
                    "--ntrloc.background.promotion-batch-size=50", "--ntrloc.background.poll=PT0.2S",
                    "--spring.datasource.hikari.data-source-properties.ApplicationName=" + CRASHING_NODE);
            ConformancePromotions promotions = nodeA.getBean(ConformancePromotions.class);
            List<UUID> all = Stream.concat(withNotes.stream(), withoutNotes.stream()).sorted(IN_THE_DATABASES_ORDER).toList();
            try (var _ = holdRow("register_item_conformance", "item_id", all.get(all.size() / 2))) {
                schema.applyMutations(List.of(new UpdatePropertyDefinitionMutation(notes, "notes", "d", PropertyCardinality.SINGLE,
                        PropertyUsage.REQUIRED, false)));
                await().atMost(PROPAGATION).until(() -> promotionOf(promotions, itemTypeId).map(p -> p.itemsChecked() >= 100).orElse(false));

                cutConnections(CRASHING_NODE);
                nodeC.getBean(ClusterService.class).getHazelcastInstance().getLifecycleService().terminate();
                nodeC.getBean(javax.sql.DataSource.class).unwrap(HikariDataSource.class).close();

                ConformancePromotionStore.Pass left = promotionOf(promotions, itemTypeId).orElseThrow();
                assertThat(left.itemsLeft()).as("items the crashed node left").isPositive();
                assertThat(atRevision(itemTypeId, 2)).as("promoted: exactly those up to the saved cursor").isEqualTo(left.itemsPromoted());
            } finally {
                nodeC.close();
                others.forEach(BackgroundWorker::start);
            }

            await().atMost(Duration.ofSeconds(60)).until(() -> promotionOf(promotions, itemTypeId).isEmpty());
            ConformanceRegister conformance = nodeA.getBean(ConformanceRegister.class);
            assertThat(withNotes).allSatisfy(item -> assertThat(conformance.current(item).orElseThrow().revision()).isEqualTo(2));
            assertThat(withoutNotes).allSatisfy(item -> assertThat(conformance.current(item).orElseThrow().revision()).isEqualTo(1));
        }

        @Test
        @DisplayName("a link promotion a crashed node was working is finished by the others")
        void aLinkPromotionSurvivesANodeCrash() throws Exception {
            SchemaService schema = nodeA.getBean(SchemaService.class);
            String product = "LinkPromotionProduct-" + UUID.randomUUID();
            String contributor = "LinkPromotionContributor-" + UUID.randomUUID();
            schema.applyMutations(List.of(new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null),
                    new CreateItemDefinitionMutation(contributor, "d", List.of(), null, false, null)));
            schema.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(new CreatePropertyDefinitionMutation(
                    "role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), List.of(
                    new CreatePerspectiveDefinitionMutation(itemTypeId(product), "contributors", "d", 0, null),
                    new CreatePerspectiveDefinitionMutation(itemTypeId(contributor), "products", "d", 0, null)), List.of())));
            var contributors = schema.getAdminSchema().items().stream().filter(t -> t.name().equals(product)).findFirst().orElseThrow()
                    .links().get("contributors").getFirst();
            UUID linkTypeId = contributors.linkId();
            UUID products = schema.getAdminSchema().items().stream().filter(t -> t.name().equals(contributor)).findFirst().orElseThrow()
                    .links().get("products").getFirst().id();
            UUID role = schema.getAdminSchema().links().stream().filter(l -> l.id().equals(linkTypeId)).findFirst().orElseThrow()
                    .properties().getFirst().id();
            UUID root = nodeA.getBean(UserStore.class).findUserByEmail(ROOT).orElseThrow().id();
            List<UUID> withRole = createLinks(linkTypeId, itemTypeId(product), contributors.id(), itemTypeId(contributor), products, 1500, root,
                    Map.of(role, "author"));
            List<UUID> withoutRole = createLinks(linkTypeId, itemTypeId(product), contributors.id(), itemTypeId(contributor), products, 1500, root,
                    Map.of());
            List<BackgroundWorker> others = List.of(nodeA.getBean(BackgroundWorker.class), nodeB.getBean(BackgroundWorker.class));
            others.forEach(BackgroundWorker::stop);
            int hazelcastPortC = freePort();
            ConfigurableApplicationContext nodeC = startNode(hazelcastPortC, members + ",127.0.0.1:" + hazelcastPortC, false,
                    "--ntrloc.background.promotion-batch-size=50", "--ntrloc.background.poll=PT0.2S",
                    "--spring.datasource.hikari.data-source-properties.ApplicationName=" + CRASHING_NODE);
            LinkConformancePromotions promotions = nodeA.getBean(LinkConformancePromotions.class);
            List<UUID> all = Stream.concat(withRole.stream(), withoutRole.stream()).sorted(IN_THE_DATABASES_ORDER).toList();
            try (var _ = holdRow("register_item_item_link_conformance", "link_id", all.get(all.size() / 2))) {
                schema.applyMutations(List.of(new UpdatePropertyDefinitionMutation(role, "role", "d", PropertyCardinality.SINGLE,
                        PropertyUsage.REQUIRED, false)));
                await().atMost(PROPAGATION).until(() -> linkPromotionOf(promotions, linkTypeId).map(p -> p.linksChecked() >= 100).orElse(false));

                cutConnections(CRASHING_NODE);
                nodeC.getBean(ClusterService.class).getHazelcastInstance().getLifecycleService().terminate();
                nodeC.getBean(javax.sql.DataSource.class).unwrap(HikariDataSource.class).close();

                LinkConformancePromotionStore.Pass left = linkPromotionOf(promotions, linkTypeId).orElseThrow();
                assertThat(left.linksLeft()).as("links the crashed node left").isPositive();
                assertThat(linksAtRevision(linkTypeId, 2)).as("promoted: exactly those up to the saved cursor").isEqualTo(left.linksPromoted());
            } finally {
                nodeC.close();
                others.forEach(BackgroundWorker::start);
            }

            await().atMost(Duration.ofSeconds(60)).until(() -> linkPromotionOf(promotions, linkTypeId).isEmpty());
            LinkConformanceRegister conformance = nodeA.getBean(LinkConformanceRegister.class);
            assertThat(withRole).allSatisfy(link -> assertThat(conformance.current(link).orElseThrow().revision()).isEqualTo(2));
            assertThat(withoutRole).allSatisfy(link -> assertThat(conformance.current(link).orElseThrow().revision()).isEqualTo(1));
        }

        private long linksAtRevision(UUID linkTypeId, int revision) {
            return nodeA.getBean(JdbcClient.class).sql("SELECT COUNT(*) FROM register_item_item_link_conformance WHERE link_type_id = :type AND revision = :revision")
                    .param("type", linkTypeId).param("revision", revision).query(Long.class).single();
        }

        private static Optional<LinkConformancePromotionStore.Pass> linkPromotionOf(LinkConformancePromotions promotions, UUID linkTypeId) {
            return promotions.passes().stream().filter(p -> p.linkTypeId().equals(linkTypeId)).findFirst();
        }

        // Each link between a new item of each type, all in one transaction.
        private List<UUID> createLinks(UUID linkTypeId, UUID typeA, UUID perspectiveA, UUID typeB, UUID perspectiveB, int count, UUID by,
                                       Map<UUID, Object> properties) {
            List<LedgerEntry> entries = new java.util.ArrayList<>();
            List<UUID> links = new java.util.ArrayList<>();
            for (int i = 0; i < count; i++) {
                UUID a = UUID.randomUUID();
                UUID b = UUID.randomUUID();
                UUID link = UUID.randomUUID();
                entries.add(new ItemCreateEntry(a, typeA, Map.of(), Map.of(), Set.of()));
                entries.add(new ItemCreateEntry(b, typeB, Map.of(), Map.of(), Set.of()));
                entries.add(new ItemLinkCreateEntry(link, linkTypeId, new ItemLinkEndpoint(perspectiveA, a), new ItemLinkEndpoint(perspectiveB, b), properties));
                links.add(link);
            }
            LedgerRegisterCoordinator coordinator = nodeA.getBean(LedgerRegisterCoordinator.class);
            UUID txn = UUID.randomUUID();
            coordinator.prepare(entries, txn, by, OffsetDateTime.now());
            coordinator.commit(txn, UUID.randomUUID());
            return links;
        }

        private long atRevision(UUID itemTypeId, int revision) {
            return nodeA.getBean(JdbcClient.class).sql(
                            "SELECT COUNT(*) FROM register_item_conformance WHERE item_type_id = :type AND structural_revision = :revision")
                    .param("type", itemTypeId).param("revision", revision).query(Long.class).single();
        }

        private static Optional<ConformancePromotionStore.Pass> promotionOf(ConformancePromotions promotions, UUID itemTypeId) {
            return promotions.passes().stream().filter(p -> p.itemTypeId().equals(itemTypeId)).findFirst();
        }

        // The database ends every connection of the named node, as when its pod is killed.
        // Postgres orders uuids byte by byte; UUID.compareTo compares signed halves.
        private static final java.util.Comparator<UUID> IN_THE_DATABASES_ORDER = java.util.Comparator.comparing(UUID::toString);

        // Holds one row locked, as a write in flight would, until closed: a pass working in id order stops there, with the
        // batches before it committed, so the crash comes mid-pass however fast the batches go.
        private AutoCloseable holdRow(String table, String idColumn, UUID id) throws java.sql.SQLException {
            java.sql.Connection connection = nodeA.getBean(javax.sql.DataSource.class).getConnection();
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("SELECT 1 FROM " + table + " WHERE " + idColumn + " = ? FOR UPDATE")) {
                lock.setObject(1, id);
                lock.executeQuery().close();
            }
            return () -> {
                connection.rollback();
                connection.close();
            };
        }

        private void cutConnections(String node) {
            nodeA.getBean(JdbcClient.class).sql("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE application_name = :node")
                    .param("node", node).query((rs, _) -> rs.getBoolean(1)).list();
        }

        // A batch holds its pass's row lock until it commits.
        private boolean isMidBatch(UUID itemTypeId) {
            try {
                new TransactionTemplate(nodeA.getBean(PlatformTransactionManager.class)).executeWithoutResult(_ ->
                        nodeA.getBean(JdbcClient.class).sql("SELECT 1 FROM category_recalculation WHERE item_type_id = :type FOR UPDATE NOWAIT")
                                .param("type", itemTypeId).query(Integer.class).list());
                return false;
            } catch (UncategorizedSQLException e) {
                if ("55P03".equals(e.getSQLException().getSQLState())) return true; // lock_not_available
                throw e;
            }
        }

        private long categorized(UUID itemTypeId, UUID category) {
            return nodeA.getBean(JdbcClient.class).sql("""
                    SELECT COUNT(*) FROM register_item_category c JOIN register_item ri ON ri.id = c.register_item_id
                    WHERE ri.item_type_id = :type AND c.category_id = :category
                    """).param("type", itemTypeId).param("category", category).query(Long.class).single();
        }

        private static Optional<CategoryRecalculationStore.Pass> passOf(CategoryRecalculationStore passes, UUID itemTypeId) {
            return passes.passes().stream().filter(p -> p.itemTypeId().equals(itemTypeId)).findFirst();
        }

        private List<UUID> createItems(UUID itemTypeId, int count, UUID by) {
            return createItems(itemTypeId, count, by, Map.of());
        }

        private List<UUID> createItems(UUID itemTypeId, int count, UUID by, Map<UUID, Object> properties) {
            List<LedgerEntry> creates = IntStream.range(0, count)
                    .<LedgerEntry>mapToObj(_ -> new ItemCreateEntry(UUID.randomUUID(), itemTypeId, properties, Map.of(), Set.of())).toList();
            LedgerRegisterCoordinator coordinator = nodeA.getBean(LedgerRegisterCoordinator.class);
            UUID txn = UUID.randomUUID();
            coordinator.prepare(creates, txn, by, OffsetDateTime.now());
            coordinator.commit(txn, UUID.randomUUID());
            return creates.stream().map(e -> ((ItemCreateEntry) e).itemId()).toList();
        }

        // Start -> Add(category) -> End: every item gets it.
        private static Pipeline addsAlways(UUID category) {
            AddCategories add = new AddCategories(UUID.randomUUID(), Gate.UNCONDITIONAL, List.of(category));
            Start start = new Start(UUID.randomUUID());
            End end = new End(UUID.randomUUID());
            return new Pipeline(UUID.randomUUID(), List.of(), List.of(add), start, end,
                    List.of(new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
        }

        // The cookie carries the session ID base64-encoded; Hazelcast keys the session by the ID.
        private boolean heldBy(HazelcastInstance node, String sessionCookie) {
            String sessionId = new String(Base64.getDecoder().decode(sessionCookie), StandardCharsets.UTF_8);
            return node.getCluster().getLocalMember().equals(node.getPartitionService().getPartition(sessionId).getOwner());
        }
    }

    private static final String CRASHING_NODE = "ntrloc-crashing-node";

    private static ConfigurableApplicationContext startNode(int hazelcastPort, String members, boolean seed, String... more) {
        return new SpringApplicationBuilder(TestApplication.class).run(Stream.concat(Stream.of(
                "--server.port=0",
                "--spring.datasource.url=" + DATABASE,
                "--spring.datasource.username=" + TestDatabases.username(),
                "--spring.datasource.password=" + TestDatabases.password(),
                "--graph.security.seed-test-data=" + seed,
                "--cluster.name=cluster-test",
                "--cluster.strategy=tcp-ip",
                "--cluster.port=" + hazelcastPort,
                "--cluster.tcp-ip.members=" + members,
                "--cluster.tcp-ip.interface=127.0.0.1"), Stream.of(more)).toArray(String[]::new));
    }

    private static int freePort() {
        return org.ntrloc.graph.TestPorts.unused();
    }

    private static String baseUrl(ConfigurableApplicationContext node) {
        return "http://localhost:" + httpPort(node);
    }

    private static WebTestClient clientFor(ConfigurableApplicationContext node) {
        return WebTestClient.bindToServer().baseUrl(baseUrl(node)).responseTimeout(Duration.ofSeconds(30)).build();
    }

    private static int httpPort(ConfigurableApplicationContext node) {
        return Integer.parseInt(node.getEnvironment().getProperty("local.server.port"));
    }

    private String tokenFor(String email) {
        var user = nodeA.getBean(UserStore.class).findUserByEmail(email).orElseThrow();
        return "Bearer " + nodeA.getBean(PersonalAccessTokenService.class)
                .issueForUser(user.id(), "cluster-test", null).rawToken();
    }

    private UUID itemTypeId(String name) {
        return nodeA.getBean(SchemaService.class).getAdminSchema().items().stream()
                .filter(item -> item.name().equals(name)).findFirst().orElseThrow().id();
    }

    private void createItemType(WebTestClient node, String name) {
        node.post().uri("/api/admin/schema/mutations")
                .header(HttpHeaders.AUTHORIZATION, rootToken)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        [{"type":"CREATE_ITEM","name":"%s","description":"d","properties":[],"supertypeId":null,"abstractType":false}]
                        """.formatted(name))
                .exchange()
                .expectStatus().isNoContent();
    }

    // Access comes from roles (docs/ntrloc-roles-plan.md A.4): the seeded role that makes public docs visible.
    @SuppressWarnings("unchecked")
    private UUID publicDocViewersRole(UUID itemTypeId) {
        List<Map<String, Object>> roles = (List<Map<String, Object>>) (List<?>) a.get().uri("/api/admin/roles?itemTypeId={id}", itemTypeId)
                .header(HttpHeaders.AUTHORIZATION, rootToken).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        return UUID.fromString((String) roles.getFirst().get("id"));
    }

    // Roles change through a changeset (docs/ntrloc-changesets-plan.md step 1.3): one made, applied, on node a.
    @SuppressWarnings("unchecked")
    private void changeAssignment(boolean assign, UUID roleId, UUID userId) {
        String changesetId = (String) a.post().uri("/api/changesets").header(HttpHeaders.AUTHORIZATION, rootToken)
                .bodyValue(Map.of("name", "Cluster assignment")).exchange().expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        // Who holds a role is saved with the rest of it: the role as read in the changeset, its assignments changed.
        Map<String, Object> role = new java.util.HashMap<>(a.get().uri("/api/changesets/{changesetId}/roles/{roleId}", changesetId, roleId)
                .header(HttpHeaders.AUTHORIZATION, rootToken).exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody());
        List<Map<String, Object>> held = new java.util.ArrayList<>((List<Map<String, Object>>) role.get("assignments"));
        held.removeIf(h -> "USER".equals(h.get("principalType")) && userId.toString().equals(h.get("principalId")));
        if (assign) held.add(Map.of("principalType", "USER", "principalId", userId.toString()));
        role.put("assignments", held);
        a.put().uri("/api/changesets/{changesetId}/roles/{roleId}", changesetId, roleId)
                .header(HttpHeaders.AUTHORIZATION, rootToken)
                .bodyValue(role)
                .exchange()
                .expectStatus().isOk();
        a.post().uri("/api/changesets/{changesetId}/apply", changesetId).header(HttpHeaders.AUTHORIZATION, rootToken)
                .exchange().expectStatus().isOk();
    }

    private static String schemaAs(WebTestClient node, String path, String token) {
        return node.get().uri(path).header(HttpHeaders.AUTHORIZATION, token).exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
    }

    private String createLocalUser() {
        UserStore users = nodeA.getBean(UserStore.class);
        var user = users.createUser("Cluster User", "cluster-" + UUID.randomUUID() + "@example.com", false);
        users.createLocalCredentials(user.id(), "{bcrypt}" + new BCryptPasswordEncoder().encode(PASSWORD));
        return user.email();
    }

    private static ResponseCookie logIn(WebTestClient node, String email) {
        ResponseCookie session = node.post().uri("/login")
                .body(BodyInserters.fromFormData("username", email).with("password", PASSWORD))
                .exchange()
                .expectStatus().is3xxRedirection()
                .returnResult(Void.class)
                .getResponseCookies().getFirst("SESSION");
        assertThat(session).isNotNull();
        return session;
    }

    private static WebTestClient.ResponseSpec me(WebTestClient node, String session) {
        return node.get().uri("/api/account/me").cookie("SESSION", session).exchange();
    }

    // Keycloak as both an OIDC and a SAML provider, saved through node A as an admin would, and
    // ntrloc registered at Keycloak by its metadata at the load balancer's address. Re-enables
    // whatever a previous scenario changed.
    private void registerSsoProviders() {
        KeycloakContainers.register(nodeA.getBean(OidcProviderService.class), KeycloakContainers.issuerUri(KEYCLOAK));
        SamlProviderService saml = nodeA.getBean(SamlProviderService.class);
        if (saml.list().stream().anyMatch(p -> p.provider().registrationId().equals(SAML_ID))) {
            saml.update(SAML_ID, samlProvider(true), null);
        } else {
            saml.create(samlProvider(true), null);
        }
        String metadata = new SsoBrowser(loadBalancer).get(loadBalancer.url("/saml2/metadata/" + SAML_ID)).body();
        KeycloakContainers.registerSamlClientFromMetadata(KEYCLOAK, metadata, false);
        UserStore users = nodeA.getBean(UserStore.class);
        users.findUserByEmail(SSO_EMAIL).orElseGet(() -> users.createUser("SSO User", SSO_EMAIL, false));
    }

    private static SamlProvider samlProvider(boolean enabled) {
        return new SamlProvider(SAML_ID, "Corporate SSO", KeycloakContainers.samlMetadataUri(KEYCLOAK), "email", "displayName", enabled);
    }
}
