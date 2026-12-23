package org.ntrloc.graph.peering.exchange;

import org.ntrloc.graph.peering.exchange.inbound.HeldCopies;
import org.ntrloc.graph.peering.exchange.inbound.InboundRefusalService;
import org.ntrloc.graph.peering.exchange.inbound.InboundRefusalStore;
import org.ntrloc.graph.peering.exchange.inbound.InboundStateStore;
import org.ntrloc.graph.peering.exchange.inbound.PeeringBinaryController;
import org.ntrloc.graph.peering.exchange.inbound.PeeringOriginStore;
import org.ntrloc.graph.peering.exchange.inbound.PeeringProxyResolver;
import org.ntrloc.graph.peering.exchange.inbound.InboundContentService;
import org.ntrloc.graph.peering.exchange.inbound.InboundDeliveryService;
import org.ntrloc.graph.peering.exchange.inbound.InboundMessageApplier;
import org.ntrloc.graph.peering.exchange.inbound.PeeringReceiverController;
import org.ntrloc.graph.peering.exchange.inbound.ProxyReceiver;
import org.ntrloc.graph.peering.exchange.outbound.OutboundStateStore;
import org.ntrloc.graph.peering.exchange.outbound.PeeringContentOutboxStore;
import org.ntrloc.graph.peering.exchange.outbound.PeeringDispatcher;
import org.ntrloc.graph.peering.exchange.outbound.PeeringLookups;
import org.ntrloc.graph.peering.exchange.outbound.PeeringOutboxObserver;
import org.ntrloc.graph.peering.exchange.outbound.PeeringOutboxStore;
import org.ntrloc.graph.peering.exchange.outbound.PeeringTypeLending;
import org.ntrloc.graph.peering.exchange.outbound.Transfers;
import org.ntrloc.graph.peering.exchange.inbound.journal.PeeringJournalStore;
import org.ntrloc.graph.peering.NoPeeringAutoConfiguration;
import org.ntrloc.graph.peering.PeeringOrigins;
import org.ntrloc.graph.configuration.peering.PeerPrincipals;
import org.ntrloc.graph.configuration.peering.PeeringAdminController;
import org.ntrloc.graph.configuration.peering.PeeringAdminViews;
import org.ntrloc.graph.configuration.peering.PeeringLendingService;
import org.ntrloc.graph.configuration.peering.PeeringMaintenanceStore;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipService;
import org.ntrloc.graph.configuration.peering.PeeringRelationshipStore;
import org.ntrloc.graph.inventory.item.projection.DisplayBinaries;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.security.identity.user.UserService;
import org.ntrloc.graph.security.secret.SecretStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ntrloc.graph.runtime.problem.ProblemsChanged;
import org.springframework.beans.factory.ObjectProvider;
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
    PeeringRelationshipStore peeringRelationshipStore(JdbcClient jdbc, SecretStore secrets) {
        return new PeeringRelationshipStore(jdbc, secrets);
    }

    @Bean
    PeeringLendingService peeringLendingService(PeeringProperties properties, PeeringRelationshipService relationships,
                                                SchemaService schemaService, PeeringOrigins origins) {
        return new PeeringLendingService(properties, relationships, schemaService, origins);
    }

    @Bean
    PeeringRelationshipService peeringRelationshipService(PeeringRelationshipStore store, ObjectProvider<ProxyReceiver> receiver) {
        return new PeeringRelationshipService(store, receiver);
    }

    @Bean
    PeeringOutboxStore peeringOutboxStore(JdbcClient jdbc) {
        return new PeeringOutboxStore(jdbc);
    }

    @Bean
    PeeringContentOutboxStore peeringContentOutboxStore(JdbcClient jdbc) {
        return new PeeringContentOutboxStore(jdbc);
    }

    @Bean
    PeeringClient peeringClient() {
        return new PeeringClient();
    }

    @Bean
    PeeringDispatcher peeringDispatcher(PeeringRelationshipService relationships, PeeringOutboxStore outbox, PeeringContentOutboxStore content,
                                        PeeringClient client,
                                        PlatformTransactionManager transactions, ObjectMapper objectMapper,
                                        ObjectProvider<OutboundHandshake> outboundHandshake, ObjectProvider<PeeringTypeLending> lending,
                                        OutboundStateStore peers, PeeringProperties properties, ObjectProvider<ProblemsChanged> problemsChanged) {
        return new PeeringDispatcher(relationships, outbox, content, client, new TransactionTemplate(transactions), objectMapper, outboundHandshake, lending,
                peers, properties.unreachableAfter(), problemsChanged,
                new Transfers(properties.transfers(), properties.transfersPerPeer(), properties.smallBinary().toBytes()));
    }

    @Bean
    PeeringProblems peeringProblems(OutboundStateStore peers, PeeringRelationshipService relationships, PeeringOutboxStore outbox,
                                    PeeringContentOutboxStore content, PeeringProperties properties,
                                    PeeringDispatcher dispatcher, InboundRefusalService inboundRefusals, SchemaService schemaService,
                                    RegisterStoreReader register, ItemProjectionEngine projections) {
        return new PeeringProblems(peers, relationships, outbox, content, properties, dispatcher, inboundRefusals,
                new PeeringProblems.Naming(schemaService, register, projections));
    }

    @Bean
    PeeringAdminViews peeringAdminViews(PeeringRelationshipService store, OutboundStateStore peers,
                                        PeeringOutboxStore outbox, PeeringOrigins origins, PeeringProblems problems,
                                        org.ntrloc.graph.inventory.item.WithheldItems withheld, InboundStateStore states, PeeringLendingService lendingService) {
        return new PeeringAdminViews(store, peers, outbox, origins, problems, withheld, states, lendingService);
    }

    @Bean
    OutboundStateStore outboundStateStore(JdbcClient jdbc) {
        return new OutboundStateStore(jdbc);
    }

    @Bean
    InboundStateStore inboundStateStore(JdbcClient jdbc) {
        return new InboundStateStore(jdbc);
    }

    @Bean
    PeeringOutboxObserver peeringOutboxObserver(PeeringRelationshipService relationships, PeeringOutboxStore outbox, PeeringDispatcher dispatcher,
                                                org.springframework.beans.factory.ObjectProvider<PeeringTypeLending> lending) {
        return new PeeringOutboxObserver(relationships, outbox, dispatcher, lending);
    }

    @Bean
    PeeringTypeLending peeringTypeLending(PeeringRelationshipService relationships, SchemaService schemaService,
                                          PeeringOutboxStore outbox, PeeringContentOutboxStore content,
                                          RegisterStoreReader register, ObjectMapper objectMapper,
                                          PlatformTransactionManager transactions,
                                          org.ntrloc.graph.inventory.binary.BinaryReadService binaries,
                                          org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader binaryLinks, PeeringLendingService lendingService) {
        return new PeeringTypeLending(relationships, schemaService, outbox, content, register, objectMapper,
                new TransactionTemplate(transactions), binaries, binaryLinks, lendingService);
    }

    @Bean
    OutboundHandshake outboundHandshake(PeeringProperties properties, PeeringRelationshipService store, PeeringClient client,
                                                PeeringTypeLending lending, PeeringDispatcher dispatcher, ObjectMapper objectMapper,
                                                PlatformTransactionManager transactions, OutboundStateStore peers, PeeringLendingService lendingService) {
        return new OutboundHandshake(properties, store, client, lending, dispatcher, objectMapper, new TransactionTemplate(transactions), peers, lendingService);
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
    InboundHandshake inboundHandshake(PeeringProperties properties, PeeringRelationshipService store, ObjectMapper objectMapper, ObjectProvider<HeldCopies> copies,
                                      PlatformTransactionManager transactions) {
        return new InboundHandshake(properties, store, objectMapper, copies.getIfAvailable() != null,
                new TransactionTemplate(transactions));
    }

    @Bean
    PeeringCleanup peeringCleanup(PeeringRelationshipService store, PeerPrincipals peerPrincipals,
                                  InternalPrincipalResolver principals, PlatformTransactionManager transactions) {
        return new PeeringCleanup(store, peerPrincipals, principals, new TransactionTemplate(transactions));
    }

    @Bean
    PeerPrincipals peerPrincipals(UserStore userStore, UserService userService, InternalPrincipalResolver principals) {
        return new PeerPrincipals(userStore, userService, principals);
    }

    @Bean
    PeeringReceiverController peeringReceiverController(InboundHandshake relationships, InboundDeliveryService deliveries,
                                                        InboundContentService contents, PeeringLookups lookups,
                                                        ObjectMapper objectMapper, PeeringProperties properties) {
        return new PeeringReceiverController(relationships, deliveries, contents, lookups, objectMapper, properties.domain());
    }

    @Bean
    InboundMessageApplier inboundMessageApplier(PeeringRelationshipService relationships, ProxyReceiver receiver, PeeringOrigins origins,
                                                ObjectProvider<HeldCopies> copies, PeeringProperties properties,
                                                org.ntrloc.graph.inventory.item.WithheldItems withheld) {
        return new InboundMessageApplier(relationships, receiver, origins, copies.getIfAvailable(), properties.domain(), withheld);
    }

    @Bean
    InboundDeliveryService inboundDeliveryService(PeeringRelationshipService relationships, PeerPrincipals peerPrincipals,
                                                  PlatformTransactionManager transactions, InboundRefusalService refusals,
                                                  InboundStateStore states, InboundMessageApplier applier) {
        return new InboundDeliveryService(relationships, peerPrincipals, new TransactionTemplate(transactions), refusals, states, applier);
    }

    @Bean
    InboundContentService inboundContentService(ObjectProvider<HeldCopies> copies) {
        return new InboundContentService(copies.getIfAvailable());
    }

    @Bean
    InboundRefusalStore inboundRefusalStore(JdbcClient jdbc) {
        return new InboundRefusalStore(jdbc);
    }

    @Bean
    InboundRefusalService inboundRefusalService(InboundRefusalStore store, PeeringOrigins origins, SchemaService schemaService,
                                                ObjectProvider<ProblemsChanged> problemsChanged) {
        return new InboundRefusalService(store, origins, schemaService, problemsChanged);
    }

    @Bean
    PeeringLookups peeringLookups(PeeringRelationshipService store, PeeringTypeLending lending, RegisterStoreReader register, ItemProjectionEngine projections,
                                  SchemaService schemaService, ObjectMapper objectMapper, DisplayBinaries displayBinaries, PeeringLendingService lendingService) {
        return new PeeringLookups(store, lending, register, projections, schemaService, objectMapper, displayBinaries, lendingService);
    }

    /** The starter's projections look proxies up through this (§7, §11.9). */
    @Bean
    PeeringProxyResolver peeringProxyResolver(PeeringRelationshipService store, PeeringClient client, PeeringOrigins origins,
                                              SchemaService schemaService, ObjectMapper objectMapper) {
        return new PeeringProxyResolver(store, client, origins, schemaService, objectMapper);
    }

    @Bean
    PeeringBinaryController peeringBinaryController(PeeringRelationshipService store, PeeringClient client, ObjectMapper objectMapper,
                                                    ExternalPrincipalResolver principalResolver) {
        return new PeeringBinaryController(store, client, objectMapper, principalResolver);
    }

    @Bean
    PeeringAdminController peeringAdminController(PeeringProperties properties, OutboundHandshake outbound, InboundHandshake inbound,
                                                  ExternalPrincipalResolver principalResolver, OutboundStateStore peers,
                                                  PeeringMaintenanceStore maintenance, PeeringDispatcher dispatcher, PeeringAdminViews views, PeeringRelationshipService relationships, PeeringLendingService lendingService) {
        return new PeeringAdminController(properties, outbound, inbound, principalResolver, peers, maintenance, dispatcher, views, relationships, lendingService);
    }

    // Every answer to a peer is signed (PeeringResponseSigning); nothing else this domain serves is.
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<PeeringResponseSigning> peeringResponseSigning(PeeringRelationshipService store) {
        var registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(new PeeringResponseSigning(store));
        registration.addUrlPatterns("/peering/v1/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    PeeringMaintenanceStore peeringMaintenanceStore(JdbcClient jdbc) {
        return new PeeringMaintenanceStore(jdbc);
    }

    // Down for maintenance, every peer is answered so (PeeringMaintenanceFilter); after signing, so the answer is signed.
    @Bean
    org.springframework.boot.web.servlet.FilterRegistrationBean<PeeringMaintenanceFilter> peeringMaintenanceFilter(PeeringMaintenanceStore maintenance,
                                                                                                                     ObjectMapper objectMapper) {
        var registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(new PeeringMaintenanceFilter(maintenance, objectMapper));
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
