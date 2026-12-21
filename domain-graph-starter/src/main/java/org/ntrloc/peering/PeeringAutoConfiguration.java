package org.ntrloc.peering;

import org.ntrloc.graph.db.DisplayBinaries;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.projection.ProjectionEngine;
import org.ntrloc.graph.db.partition.binary.BinaryReadService;
import org.ntrloc.graph.db.partition.security.UserService;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.peering.ProxyReceiver;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.principal.InternalPrincipalResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ntrloc.graph.problems.ProblemsChanged;
import org.springframework.beans.factory.ObjectProvider;
import org.ntrloc.graph.peering.NoPeeringAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * The peering implementation, plugged into domain-graph-starter's peering framework. Registered through
 * META-INF/spring/...AutoConfiguration.imports and active only when this domain has a peering identity
 * (ntrloc.peering.domain): unconfigured, it does nothing. Every bean is declared here, for runtimes that don't scan org.ntrloc; the
 * controllers, which a scan of org.ntrloc also finds, carry the same condition, and the beans here replace them.
 */
@AutoConfiguration(before = NoPeeringAutoConfiguration.class)
@ConditionalOnProperty(prefix = "ntrloc.peering", name = "domain")
@EnableConfigurationProperties(PeeringProperties.class)
public class PeeringAutoConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(PeeringAutoConfiguration.class);

    PeeringAutoConfiguration(PeeringProperties properties) {
        LOG.info("Peering active as domain '{}', lending {}", properties.domain(), properties.lendTypes());
    }

    @Bean
    PeeringRelationshipStore peeringRelationshipStore(JdbcClient jdbc) {
        return new PeeringRelationshipStore(jdbc);
    }

    @Bean
    PeeringOutbox peeringOutbox(JdbcClient jdbc) {
        return new PeeringOutbox(jdbc);
    }

    @Bean
    PeeringClient peeringClient() {
        return new PeeringClient();
    }

    @Bean
    PeeringDispatcher peeringDispatcher(PeeringRelationshipStore relationships, PeeringOutbox outbox, PeeringClient client,
                                        PlatformTransactionManager transactions, ObjectMapper objectMapper,
                                        ObjectProvider<OutboundRelationships> outboundRelationships, ObjectProvider<PeeringTypeLending> lending,
                                        PeerStates peers, PeeringProperties properties, ObjectProvider<ProblemsChanged> problemsChanged) {
        return new PeeringDispatcher(relationships, outbox, client, new TransactionTemplate(transactions), objectMapper, outboundRelationships, lending,
                peers, properties.unreachableAfter(), problemsChanged,
                new Transfers(properties.transfers(), properties.transfersPerPeer(), properties.smallFile().toBytes()));
    }

    @Bean
    PeeringProblems peeringProblems(PeerStates peers, PeeringRelationshipStore relationships, PeeringOutbox outbox, PeeringProperties properties,
                                    PeeringDispatcher dispatcher, InboundRefusals inboundRefusals, SchemaService schemaService,
                                    RegisterStoreReader register, ProjectionEngine projections) {
        return new PeeringProblems(peers, relationships, outbox, properties, dispatcher, inboundRefusals,
                new PeeringProblems.Naming(schemaService, register, projections));
    }

    @Bean
    PeeringAdminViews peeringAdminViews(PeeringRelationshipStore store, InboundRelationships inbound, PeeringTypeLending lending, PeerStates peers,
                                        PeeringOutbox outbox, PeeringOrigins origins, PeeringProblems problems,
                                        org.ntrloc.graph.db.partition.register.WithheldItems withheld) {
        return new PeeringAdminViews(store, inbound, lending, peers, outbox, origins, problems, withheld);
    }

    @Bean
    PeerStates peeringPeerStates(JdbcClient jdbc) {
        return new PeerStates(jdbc);
    }

    @Bean
    PeeringOutboxObserver peeringOutboxObserver(PeeringRelationshipStore relationships, PeeringOutbox outbox, PeeringDispatcher dispatcher,
                                                org.springframework.beans.factory.ObjectProvider<PeeringTypeLending> lending) {
        return new PeeringOutboxObserver(relationships, outbox, dispatcher, lending);
    }

    @Bean
    PeeringTypeLending peeringTypeLending(PeeringProperties properties, PeeringRelationshipStore relationships, SchemaService schemaService,
                                          PeeringOutbox outbox, PeeringOrigins origins, RegisterStoreReader register, ObjectMapper objectMapper,
                                          PlatformTransactionManager transactions,
                                          org.ntrloc.graph.db.partition.binary.BinaryReadService binaries,
                                          org.ntrloc.graph.db.partition.register.BinaryLinkRegisterReader binaryLinks) {
        return new PeeringTypeLending(properties, relationships, schemaService, outbox, origins, register, objectMapper,
                new TransactionTemplate(transactions), binaries, binaryLinks);
    }

    @Bean
    OutboundRelationships outboundRelationships(PeeringProperties properties, PeeringRelationshipStore store, PeeringClient client,
                                                PeeringTypeLending lending, PeeringDispatcher dispatcher, ObjectMapper objectMapper,
                                                PlatformTransactionManager transactions) {
        return new OutboundRelationships(properties, store, client, lending, dispatcher, objectMapper, new TransactionTemplate(transactions));
    }

    // What's foreign here, and the journal of what was received: the peering tables in the baseline. Ordered before NoPeeringAutoConfiguration, whose defaults (nothing is foreign) give way to these.
    @Bean
    PeeringOriginStore peeringOriginStore(JdbcClient jdbcClient) {
        return new PeeringOriginStore(jdbcClient);
    }

    @Bean
    PeeringJournalStore peeringJournalStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        return new PeeringJournalStore(jdbcClient, objectMapper);
    }

    @Bean
    InboundRelationships inboundRelationships(PeeringProperties properties, PeeringRelationshipStore store, ProxyReceiver receiver,
                                              ObjectMapper objectMapper, PeeringOrigins origins, SchemaService schemaService,
                                              ObjectProvider<HeldCopies> copies) {
        return new InboundRelationships(properties, store, receiver, objectMapper, origins, schemaService, copies.getIfAvailable() != null);
    }

    @Bean
    PeeringCleanup peeringCleanup(PeeringRelationshipStore store, InboundRelationships inbound, PeerPrincipals peerPrincipals,
                                  InternalPrincipalResolver principals, PlatformTransactionManager transactions) {
        return new PeeringCleanup(store, inbound, peerPrincipals, principals, new TransactionTemplate(transactions));
    }

    @Bean
    PeerPrincipals peerPrincipals(UserStore userStore, UserService userService, InternalPrincipalResolver principals) {
        return new PeerPrincipals(userStore, userService, principals);
    }

    @Bean
    PeeringReceiverController peeringReceiverController(InboundRelationships relationships, PeeringRelationshipStore store,
                                                        ProxyReceiver receiver, PeeringOrigins origins, PeerPrincipals peerPrincipals,
                                                        ObjectMapper objectMapper, PeeringLookups lookups, ObjectProvider<HeldCopies> copies,
                                                        PeeringProperties properties, PlatformTransactionManager transactions,
                                                        InboundRefusals refusals, org.ntrloc.graph.db.partition.register.WithheldItems withheld) {
        return new PeeringReceiverController(relationships, store, receiver, origins, peerPrincipals, objectMapper, lookups, copies.getIfAvailable(),
                properties.domain(), new TransactionTemplate(transactions), refusals, withheld);
    }

    @Bean
    InboundRefusals peeringInboundRefusals(JdbcClient jdbc, PeeringOrigins origins, SchemaService schemaService,
                                           ObjectProvider<ProblemsChanged> problemsChanged) {
        return new InboundRefusals(jdbc, origins, schemaService, problemsChanged);
    }

    @Bean
    PeeringLookups peeringLookups(PeeringRelationshipStore store, PeeringTypeLending lending, RegisterStoreReader register, ProjectionEngine projections,
                                  SchemaService schemaService, ObjectMapper objectMapper, DisplayBinaries displayBinaries) {
        return new PeeringLookups(store, lending, register, projections, schemaService, objectMapper, displayBinaries);
    }

    /** The starter's projections look proxies up through this (§7, §11.9). */
    @Bean
    PeeringProxyResolver peeringProxyResolver(PeeringRelationshipStore store, PeeringClient client, PeeringOrigins origins,
                                              SchemaService schemaService, ObjectMapper objectMapper) {
        return new PeeringProxyResolver(store, client, origins, schemaService, objectMapper);
    }

    @Bean
    PeeringBinaryController peeringBinaryController(PeeringRelationshipStore store, PeeringClient client, ObjectMapper objectMapper,
                                                    ExternalPrincipalResolver principalResolver) {
        return new PeeringBinaryController(store, client, objectMapper, principalResolver);
    }

    @Bean
    PeeringAdminController peeringAdminController(PeeringProperties properties, OutboundRelationships outbound, InboundRelationships inbound,
                                                  ExternalPrincipalResolver principalResolver, PeeringTypeLending lending, PeerStates peers,
                                                  PeeringMaintenance maintenance, PeeringDispatcher dispatcher, PeeringAdminViews views) {
        return new PeeringAdminController(properties, outbound, inbound, principalResolver, lending, peers, maintenance, dispatcher, views);
    }

    // Every answer to a peer is signed (PeeringResponseSigning); nothing else this domain serves is.
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<PeeringResponseSigning> peeringResponseSigning(PeeringRelationshipStore store) {
        var registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(new PeeringResponseSigning(store));
        registration.addUrlPatterns("/peering/v1/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    PeeringMaintenance peeringMaintenance(JdbcClient jdbc) {
        return new PeeringMaintenance(jdbc);
    }

    // Down for maintenance, every peer is answered so (PeeringMaintenance); after signing, so the answer is signed.
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<PeeringMaintenance.Filter> peeringMaintenanceFilter(PeeringMaintenance maintenance,
                                                                                                                     ObjectMapper objectMapper) {
        var registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(new PeeringMaintenance.Filter(maintenance, objectMapper));
        registration.addUrlPatterns("/peering/v1/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }

    // Peers authenticate by request signature (PeeringReceiverController), not by logging in, so /peering/** gets a
    // chain of its own ahead of the starter's: no session, no CSRF, no login redirect.
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain peeringSecurityFilterChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/peering/**")
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
