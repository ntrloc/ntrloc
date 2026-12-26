/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.principal;

/**
 * Implemented by an Authentication's principal object when Spring Security dictates its type
 * (an OIDC login's principal must be an OidcUser), so it carries the user's resolved
 * NtrlocPrincipal alongside instead of being one.
 */
public interface NtrlocPrincipalHolder {

    /**
     * The principal held.
     *
     * @return the principal
     */
    NtrlocPrincipal ntrlocPrincipal();
}
