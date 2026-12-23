/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.user;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/account")
public class AccountController {

    public record MeResponse(String displayName, String email, boolean isAdmin) {}

    public record ChangePasswordRequest(String currentPassword, String newPassword) {}

    private final UserStore store;
    private final ExternalPrincipalResolver principalResolver;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AccountController(UserStore store, ExternalPrincipalResolver principalResolver) {
        this.store = store;
        this.principalResolver = principalResolver;
    }

    @GetMapping("/me")
    public MeResponse me(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        return new MeResponse(principal.displayName(), principal.email(), principal.isAdmin());
    }

    @PutMapping("/password")
    public ResponseEntity<Void> changePassword(@RequestBody ChangePasswordRequest body,
                                                Authentication authentication) {
        var principal = principalResolver.resolve(authentication);

        var credentials = store.findCredentialsByUserId(principal.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No local credentials for this account"));

        if (!encoder.matches(body.currentPassword(), credentials.passwordHash().replace("{bcrypt}", ""))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Current password is incorrect");
        }

        String newHash = "{bcrypt}" + encoder.encode(body.newPassword());
        store.updatePasswordHash(principal.id(), newHash);
        return ResponseEntity.noContent().build();
    }
}
