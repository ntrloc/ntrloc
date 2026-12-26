/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.signin.OidcProviderService.OidcProvider;
import org.ntrloc.graph.security.identity.signin.OidcProviderService.StoredOidcProvider;
import org.ntrloc.graph.security.identity.signin.OidcProviderService.TestResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Admin-only, for the same reason as LdapConfigurationController: a provider decides which email -- and so which ntrloc
 * account -- a sign-in resolves to. The client secret goes in but never comes back.
 */
@RestController
@RequestMapping("/api/admin/security/oidc")
public class OidcProviderController {

    /**
     * An OIDC provider, as an admin sees it.
     *
     * @param registrationId the provider's id in ntrloc
     * @param displayName what the login page calls it
     * @param issuerUri the provider's issuer
     * @param clientId ntrloc's client id at the provider
     * @param scopes the scopes asked for, space-separated
     * @param enabled whether it's offered at sign-in
     * @param redirectUri where the provider sends people back after signing in, to register at the provider
     * @param postLogoutRedirectUri where the provider sends people back after signing out, to register at the provider
     * @param updatedAt when it was last saved
     */
    public record OidcProviderView(String registrationId, String displayName, String issuerUri, String clientId,
                                   String scopes, boolean enabled, String redirectUri, String postLogoutRedirectUri,
                                   OffsetDateTime updatedAt) {}

    /**
     * An OIDC provider to create or update.
     *
     * @param registrationId the provider's id in ntrloc
     * @param displayName what the login page calls it
     * @param issuerUri the provider's issuer
     * @param clientId ntrloc's client id at the provider
     * @param clientSecret ntrloc's client secret: required on create; null or blank on update keeps the stored one
     * @param scopes the scopes asked for, space-separated
     * @param enabled whether it's offered at sign-in
     */
    public record OidcProviderRequest(String registrationId, String displayName, String issuerUri, String clientId,
                                      String clientSecret, String scopes, boolean enabled) {

        OidcProvider provider() {
            return new OidcProvider(registrationId, displayName, issuerUri, clientId, scopes, enabled);
        }
    }

    /**
     * An issuer to test.
     *
     * @param issuerUri the issuer
     */
    public record TestRequest(String issuerUri) {}

    private final OidcProviderService providers;
    private final ExternalPrincipalResolver principals;

    /**
     * Creates the controller.
     *
     * @param providers the OIDC providers
     * @param principals who is asking
     */
    public OidcProviderController(OidcProviderService providers, ExternalPrincipalResolver principals) {
        this.providers = providers;
        this.principals = principals;
    }

    @GetMapping
    List<OidcProviderView> list(Authentication authentication) {
        requireAdmin(authentication);
        return providers.list().stream().map(OidcProviderController::view).toList();
    }

    @PostMapping
    OidcProviderView create(@RequestBody OidcProviderRequest body, Authentication authentication) {
        NtrlocPrincipal admin = requireAdmin(authentication);
        return view(providers.create(body.provider(), body.clientSecret(), admin.id()));
    }

    @PutMapping("/{registrationId}")
    OidcProviderView update(@PathVariable("registrationId") String registrationId, @RequestBody OidcProviderRequest body,
                            Authentication authentication) {
        NtrlocPrincipal admin = requireAdmin(authentication);
        return view(providers.update(registrationId, body.provider(), body.clientSecret(), admin.id()));
    }

    @DeleteMapping("/{registrationId}")
    ResponseEntity<Void> delete(@PathVariable("registrationId") String registrationId, Authentication authentication) {
        NtrlocPrincipal admin = requireAdmin(authentication);
        providers.delete(registrationId, admin.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/test")
    TestResult test(@RequestBody TestRequest body, Authentication authentication) {
        requireAdmin(authentication);
        return providers.test(body.issuerUri());
    }

    private NtrlocPrincipal requireAdmin(Authentication authentication) {
        NtrlocPrincipal principal = principals.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can configure sign-in providers");
        }
        return principal;
    }

    private static OidcProviderView view(StoredOidcProvider stored) {
        OidcProvider p = stored.provider();
        String redirectUri = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/login/oauth2/code/{registrationId}").buildAndExpand(p.registrationId()).toUriString();
        String postLogoutRedirectUri = ServletUriComponentsBuilder.fromCurrentContextPath().path("/login").toUriString();
        return new OidcProviderView(p.registrationId(), p.displayName(), p.issuerUri(), p.clientId(), p.scopes(),
                p.enabled(), redirectUri, postLogoutRedirectUri, stored.updatedAt());
    }
}
