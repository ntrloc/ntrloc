/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What FreshDatabaseExtension promises each test class: the shared database as it was when the context had just started
 * -- whatever an earlier class made is gone, from the database and from what the application keeps in memory -- while
 * the context's own starting data (the fixtures, the seeded users) is still there.
 */
class FreshDatabaseIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ApplicationContext application;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private InternalPrincipalResolver principals;

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void puttingBackTheStartingPoint_forgetsWhatWasMade_andKeepsWhatTheContextStartedWith() throws Exception {
        String typeName = "FreshDatabase-" + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(typeName, "d", List.of(), null, false, null)));
        var user = userStore.createUser("Made Earlier", "made-" + UUID.randomUUID() + "@example.com", false);
        assertThat(typeNames()).contains(typeName);
        assertThat(principals.byId(user.id())).isPresent(); // and now remembered in memory
        meAs("alice@example.com"); // a token, remembered for the run

        FreshDatabaseExtension.putBackStartingPoint(application);

        assertThat(typeNames()).doesNotContain(typeName);
        assertThat(userStore.findUserByEmail(user.email())).isEmpty();
        assertThat(principals.byId(user.id())).isEmpty();
        // What the context started with is still there, and signing in works afresh.
        assertThat(userStore.findUserByEmail("alice@example.com")).isPresent();
        meAs("alice@example.com");
    }

    private List<String> typeNames() {
        return schemaService.getAdminSchema().items().stream().map(AdminItemDefinitionView::name).toList();
    }

    private void meAs(String email) {
        webTestClient.get().uri("/api/account/me").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .exchange().expectStatus().isOk();
    }
}
