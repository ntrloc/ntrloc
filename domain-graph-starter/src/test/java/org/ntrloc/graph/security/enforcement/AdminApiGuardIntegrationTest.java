/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.enforcement;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Everything under /api/admin is for admins, decided once in SecurityConfig, not left to each controller
// to remember: these endpoints had no check of their own, so any signed-in user could change the schema,
// deploy processes and decisions, or read an item's property history. Real users, real tokens: alice is
// not an admin, root is (AuthorizationTestDataInitializer).
class AdminApiGuardIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    private static final UUID ANY_ID = UUID.randomUUID();

    private int status(String email, HttpMethod method, String uri) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(email));
        if (method == HttpMethod.POST) {
            request.contentType(MediaType.APPLICATION_JSON).bodyValue("[]");
        }
        return request.exchange().returnResult(Void.class).getStatus().value();
    }

    @Test
    void aNonAdmin_isRefusedEveryAdminEndpoint_includingThoseWithNoCheckOfTheirOwn() {
        assertThat(status("alice@example.com", HttpMethod.GET, "/api/admin/schema")).isEqualTo(403);
        assertThat(status("alice@example.com", HttpMethod.POST, "/api/admin/schema/mutations")).isEqualTo(403);
        assertThat(status("alice@example.com", HttpMethod.GET, "/api/admin/process/definitions")).isEqualTo(403);
        assertThat(status("alice@example.com", HttpMethod.GET, "/api/admin/dmn/decisions")).isEqualTo(403);
        assertThat(status("alice@example.com", HttpMethod.GET, "/api/admin/ui-extensions")).isEqualTo(403);
        assertThat(status("alice@example.com", HttpMethod.GET,
                "/api/admin/items/" + ANY_ID + "/properties/" + ANY_ID + "/history")).isEqualTo(403);
    }

    // Their results carry the directory's or identity provider's own error text, which only admins may see
    // (docs/ntrloc-error-pages-and-tracing.md).
    @Test
    void aNonAdmin_isRefusedTheSignInProvidersConnectionTests() {
        assertThat(status("alice@example.com", HttpMethod.POST, "/api/admin/security/ldap/test")).isEqualTo(403);
        assertThat(status("alice@example.com", HttpMethod.POST, "/api/admin/security/oidc/test")).isEqualTo(403);
        assertThat(status("alice@example.com", HttpMethod.POST, "/api/admin/security/saml/test")).isEqualTo(403);
    }

    @Test
    void anAdmin_isLetThrough() {
        assertThat(status("root@example.com", HttpMethod.GET, "/api/admin/schema")).isEqualTo(200);
        assertThat(status("root@example.com", HttpMethod.GET, "/api/admin/ui-extensions")).isEqualTo(200);
        assertThat(status("root@example.com", HttpMethod.GET,
                "/api/admin/items/" + ANY_ID + "/properties/" + ANY_ID + "/history")).isEqualTo(200);
    }

    @Test
    void someoneNotSignedIn_isNotLetThrough() {
        int status = webTestClient.get().uri("/api/admin/schema").exchange().returnResult(Void.class).getStatus().value();
        assertThat(status).isIn(302, 401);
    }
}
