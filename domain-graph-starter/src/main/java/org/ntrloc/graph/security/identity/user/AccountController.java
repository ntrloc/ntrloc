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

/** The signed-in user's own account: who they are, and their password. */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    /**
     * Who the signed-in user is.
     *
     * @param displayName their display name
     * @param email their email
     * @param isAdmin whether they're an admin
     */
    public record MeResponse(String displayName, String email, boolean isAdmin) {}

    /**
     * A password change.
     *
     * @param currentPassword the password now
     * @param newPassword the new one
     */
    public record ChangePasswordRequest(String currentPassword, String newPassword) {}

    private final UserStore store;
    private final ExternalPrincipalResolver principalResolver;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    /**
     * Creates the controller.
     *
     * @param store holds the local credentials
     * @param principalResolver who is asking
     */
    public AccountController(UserStore store, ExternalPrincipalResolver principalResolver) {
        this.store = store;
        this.principalResolver = principalResolver;
    }

    /**
     * Who the signed-in user is.
     *
     * @param authentication the request's authentication
     * @return the user
     */
    @GetMapping("/me")
    public MeResponse me(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        return new MeResponse(principal.displayName(), principal.email(), principal.isAdmin());
    }

    /**
     * Changes the signed-in user's local password.
     *
     * @param body the current and new passwords
     * @param authentication the request's authentication
     * @return 204; 401 when the current password is wrong, 400 when there is no local password
     */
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
