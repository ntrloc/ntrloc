/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.principal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// An admin's request with an On-Behalf-Of header runs as the user it names: their schema, their
// projections, their mutations -- each recorded as theirs (created_by), impersonated by the admin
// (impersonated_by, set only then). Real users, real tokens, real roles. The fixture users come from
// AuthorizationTestDataInitializer: alice sees AclTestPublicDoc, carol sees AclTestConfidentialDoc,
// root is an admin.
class OnBehalfOfIntegrationTest extends AbstractIntegrationTest {

    private static final String ON_BEHALF_OF = ExternalPrincipalResolver.ON_BEHALF_OF_HEADER;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private TestRoles roles;

    @Autowired
    private JdbcClient jdbc;

    // The schema holds every fixture of the shared test run, which can outgrow the client's default
    // 256KB response buffer.
    @BeforeEach
    void allowLargeResponses() {
        webTestClient = webTestClient.mutate()
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(4 * 1024 * 1024))
                .build();
    }

    private UUID idOf(String email) {
        return userStore.findUserByEmail(email).orElseThrow().id();
    }

    private WebTestClient.RequestHeadersSpec<?> schemaAs(String email, Object onBehalfOf) {
        var request = webTestClient.get().uri("/api/schema/projection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email));
        return onBehalfOf == null ? request : request.header(ON_BEHALF_OF, onBehalfOf.toString());
    }

    @SuppressWarnings("unchecked")
    private List<String> typeNamesInSchemaOf(String email, UUID onBehalfOf) {
        List<String>[] names = new List[1];
        schemaAs(email, onBehalfOf).exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.items[*].name").value(value -> names[0] = (List<String>) value);
        return names[0];
    }

    private WebTestClient.ResponseSpec collectionAs(String email, UUID onBehalfOf, String itemTypeName) {
        return webTestClient.post().uri("/api/projection/collection")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .header(ON_BEHALF_OF, onBehalfOf.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeName", itemTypeName))
                .exchange();
    }

    @Test
    void theSchema_onBehalfOfAUser_isTheOneTheyWouldSee() {
        assertThat(typeNamesInSchemaOf("root@example.com", null)).contains("AclTestPublicDoc", "AclTestConfidentialDoc");

        assertThat(typeNamesInSchemaOf("root@example.com", idOf("alice@example.com")))
                .contains("AclTestPublicDoc")
                .doesNotContain("AclTestConfidentialDoc");
    }

    @Test
    void aProjection_onBehalfOfAUser_seesOnlyWhatTheyCanSee() {
        UUID carol = idOf("carol@example.com");

        collectionAs("root@example.com", carol, "AclTestConfidentialDoc").expectStatus().isOk();
        collectionAs("root@example.com", carol, "AclTestPublicDoc").expectStatus().isNotFound();
    }

    // A type of note with one optional property, and a user who may create notes, or not.
    private String noteType() {
        String name = "OboNote" + UUID.randomUUID().toString().replace("-", "");
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(name, "d",
                List.of(new CreatePropertyDefinitionMutation("text", "d", PropertyType.STRING, PropertyCardinality.SINGLE,
                        PropertyUsage.OPTIONAL, false)), null, false, null)));
        return name;
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }

    private UUID textOf(String typeName) {
        return schemaService.getAdminSchema().items().stream().filter(i -> i.name().equals(typeName)).findFirst().orElseThrow()
                .properties().getFirst().id();
    }

    private UUID newUser(String name) {
        return userStore.createUser(name, "obo-" + UUID.randomUUID() + "@example.com", false).id();
    }

    private WebTestClient.ResponseSpec createNote(String email, UUID onBehalfOf, String typeName) {
        var request = webTestClient.post().uri("/api/mutation")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, Map.of("text", "hello"))), List.of()));
        return onBehalfOf == null ? request.exchange() : request.header(ON_BEHALF_OF, onBehalfOf.toString()).exchange();
    }

    private record Attribution(UUID createdBy, UUID impersonatedBy) {}

    private Attribution attributionOf(UUID itemId) {
        return jdbc.sql("SELECT created_by, impersonated_by FROM ledger_entry WHERE target_id = :id")
                .param("id", itemId)
                .query((rs, n) -> new Attribution(rs.getObject("created_by", UUID.class), rs.getObject("impersonated_by", UUID.class)))
                .single();
    }

    @Test
    void aMutation_onBehalfOfAUser_isTheirs_impersonatedByTheAdmin() {
        String note = noteType();
        UUID writer = newUser("Note writer");
        roles.creator(typeId(note)).properties(textOf(note)).grantToUser(writer);

        MutationResponse response = createNote("root@example.com", writer, note)
                .expectStatus().isOk()
                .expectBody(MutationResponse.class).returnResult().getResponseBody();

        assertThat(attributionOf(response.items().getFirst().itemId()))
                .isEqualTo(new Attribution(writer, idOf("root@example.com")));
    }

    @Test
    void aMutation_onBehalfOfAUser_isRefusedWhatTheyCantDo() {
        String note = noteType();
        UUID reader = newUser("Not a note writer");

        createNote("root@example.com", reader, note)
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.errors[0].message").value(message ->
                        assertThat((String) message).contains("Not permitted to create items of type: " + note));
    }

    @Test
    void aUsersOwnMutation_isntImpersonated() {
        String note = noteType();
        UUID root = idOf("root@example.com");

        MutationResponse response = createNote("root@example.com", null, note)
                .expectStatus().isOk()
                .expectBody(MutationResponse.class).returnResult().getResponseBody();

        assertThat(attributionOf(response.items().getFirst().itemId())).isEqualTo(new Attribution(root, null));
    }

    @Test
    void onlyAnAdmin_canActOnSomeoneElsesBehalf() {
        schemaAs("alice@example.com", idOf("carol@example.com")).exchange().expectStatus().isForbidden();
    }

    @Test
    void onBehalfOf_mustNameAUserThatExists() {
        schemaAs("root@example.com", UUID.randomUUID()).exchange().expectStatus().isNotFound();
        schemaAs("root@example.com", "alice").exchange().expectStatus().isEqualTo(HttpStatus.BAD_REQUEST);
    }

    // Only what a user sees and does acts on their behalf: an admin's own screens, tokens and account
    // stay the admin's.
    @Test
    void otherEndpoints_ignoreTheHeader() {
        webTestClient.get().uri("/api/account/me")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .header(ON_BEHALF_OF, idOf("alice@example.com").toString())
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.email").isEqualTo("root@example.com");
    }
}
