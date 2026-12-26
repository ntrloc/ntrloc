/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;

import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;

import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

/**
 * Email and password sign-in. Every failure is the same BadCredentialsException, and an unknown email still costs a
 * hash comparison, so neither says which emails have accounts. Not a bean: SecurityConfig makes it only when local
 * sign-in is on, so Spring can't fall back to it otherwise.
 */
public class LocalAuthenticationProvider implements AuthenticationProvider {

    private final ExternalPrincipalResolver principals;
    private final UserStore store;
    private final PasswordEncoder passwordEncoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private final String unknownUserHash = passwordEncoder.encode("unknown-user");

    /**
     * Creates the provider.
     *
     * @param principals resolves who signed in
     * @param store holds the local credentials
     */
    public LocalAuthenticationProvider(ExternalPrincipalResolver principals, UserStore store) {
        this.principals = principals;
        this.store = store;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        String email = authentication.getName();
        String password = String.valueOf(authentication.getCredentials());

        Optional<NtrlocPrincipal> principal = principals.byEmail(email);
        Optional<UserStore.LocalCredentialsRecord> credentials =
                principal.flatMap(p -> store.findCredentialsByUserId(p.id()));
        boolean passwordMatches = passwordEncoder.matches(password,
                credentials.map(UserStore.LocalCredentialsRecord::passwordHash).orElse(unknownUserHash));

        if (credentials.isEmpty() || !credentials.get().active() || !passwordMatches) {
            throw new BadCredentialsException("Bad credentials");
        }
        return UsernamePasswordAuthenticationToken.authenticated(principal.get(), null, List.of());
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
