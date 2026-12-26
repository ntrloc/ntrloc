/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.user;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** The signed-in user's own personal access tokens. */
@RestController
@RequestMapping("/api/pat")
public class PersonalAccessTokenController {

    /**
     * A token to issue.
     *
     * @param name what the token is called
     * @param expiresInDays how long it lasts; null for no expiry
     */
    public record CreateTokenRequest(String name, Integer expiresInDays) {}

    /**
     * A token just issued: the only time its raw value is shown.
     *
     * @param id the token's id
     * @param name what it's called
     * @param token its raw value
     * @param expiresAt when it expires; null for never
     */
    public record CreatedTokenResponse(UUID id, String name, String token, OffsetDateTime expiresAt) {}

    /**
     * A token, without its value.
     *
     * @param id the token's id
     * @param name what it's called
     * @param createdAt when it was issued
     * @param expiresAt when it expires; null for never
     */
    public record TokenSummaryResponse(UUID id, String name, OffsetDateTime createdAt, OffsetDateTime expiresAt) {}

    private final PersonalAccessTokenService tokenService;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param tokenService issues and revokes tokens
     * @param principalResolver who is asking
     */
    public PersonalAccessTokenController(PersonalAccessTokenService tokenService, ExternalPrincipalResolver principalResolver) {
        this.tokenService = tokenService;
        this.principalResolver = principalResolver;
    }

    /**
     * Issues a token to the signed-in user.
     *
     * @param body the token's name and lifetime
     * @param authentication the request's authentication
     * @return the token, with its raw value
     */
    @PostMapping
    public ResponseEntity<CreatedTokenResponse> create(@RequestBody CreateTokenRequest body, Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        var issued = tokenService.issue(principal, body.name(), body.expiresInDays());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new CreatedTokenResponse(issued.id(), issued.name(), issued.rawToken(), issued.expiresAt()));
    }

    /**
     * The signed-in user's tokens.
     *
     * @param authentication the request's authentication
     * @return the tokens, without their values
     */
    @GetMapping
    public List<TokenSummaryResponse> list(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        return tokenService.list(principal).stream()
                .map(t -> new TokenSummaryResponse(t.id(), t.name(), t.createdAt(), t.expiresAt()))
                .toList();
    }

    /**
     * Revokes one of the signed-in user's tokens.
     *
     * @param tokenId the token
     * @param authentication the request's authentication
     * @return 204
     */
    @DeleteMapping("/{tokenId}")
    public ResponseEntity<Void> revoke(@PathVariable("tokenId") UUID tokenId, Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        tokenService.revoke(principal, tokenId);
        return ResponseEntity.noContent().build();
    }
}
