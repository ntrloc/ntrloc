/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.principal;

import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;

import java.util.Optional;

/**
 * Resolves the principal behind an incoming request: someone who has just proven who they are,
 * by password, personal access token, or an external identity provider. See
 * {@link InternalPrincipalResolver} for acting as a user the system has stored a reference to.
 */
public interface ExternalPrincipalResolver {

    /**
     * The user with this email (case-insensitive) -- the identity a local or IdP login proved.
     *
     * @param email the email
     * @return the user's principal, or empty if there's no such user
     */
    Optional<NtrlocPrincipal> byEmail(String email);

    /**
     * The owner of this raw personal access token, if the token is valid and hasn't expired.
     *
     * @param rawToken the token, as presented
     * @return the owner's principal, or empty
     */
    Optional<NtrlocPrincipal> byToken(String rawToken);

    /**
     * The principal an authenticated request carries; empty for an anonymous or unauthenticated
     * one. Never a lookup: every login resolves its principal once, when it happens.
     *
     * @param authentication the request's authentication
     * @return the principal, or empty
     */
    Optional<NtrlocPrincipal> fromAuthentication(Authentication authentication);

    /**
     * The principal of an authenticated request. SecurityConfig's filter chain requires
     * authentication for every non-open path, so this throws a 401 only as a safety net.
     *
     * @param authentication the request's authentication
     * @return the principal
     */
    NtrlocPrincipal resolve(Authentication authentication);

    /** The header naming the user (by id) an admin's request acts on behalf of. */
    String ON_BEHALF_OF_HEADER = "On-Behalf-Of";

    /**
     * The principal a request runs as: the authenticated user's, or -- when {@code onBehalfOf} (the
     * On-Behalf-Of header) names a user -- that user's, impersonated by the authenticated user. Only an admin may act on another's behalf: anyone else is refused (403) before the header is
     * even read. A malformed id is a 400, an unknown user a 404.
     *
     * <p>Only the endpoints that serve what a user sees and does -- the user schema, projections and
     * mutations -- call this; everything else (admin screens, tokens, the account) ignores the header.
     *
     * @param authentication the request's authentication
     * @param onBehalfOf the On-Behalf-Of header's user id, if any
     * @return the principal the request runs as
     */
    NtrlocPrincipal resolveOnBehalf(Authentication authentication, @Nullable String onBehalfOf);
}
