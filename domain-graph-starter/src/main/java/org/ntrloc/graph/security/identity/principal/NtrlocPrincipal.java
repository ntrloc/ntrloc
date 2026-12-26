/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.principal;

import org.springframework.lang.Nullable;

import java.io.Serializable;
import java.security.Principal;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The authenticated user, as every authorization check sees them. Only PrincipalResolverImpl can make one (the
 * constructor is package-private), so holding one means it was resolved against security_user.
 */
public final class NtrlocPrincipal implements Principal, Serializable {

    private static final long serialVersionUID = 1L;

    private final UUID id;
    private final String displayName;
    private final String email;
    private final Set<UUID> groupIds;
    private final boolean isAdmin;
    @Nullable
    private final UUID impersonatedBy;

    NtrlocPrincipal(UUID id, String displayName, String email, Set<UUID> groupIds, boolean isAdmin) {
        this(id, displayName, email, groupIds, isAdmin, null);
    }

    private NtrlocPrincipal(UUID id, String displayName, String email, Set<UUID> groupIds, boolean isAdmin,
                            @Nullable UUID impersonatedBy) {
        this.id = id;
        this.displayName = displayName;
        this.email = email;
        this.groupIds = Set.copyOf(groupIds);
        this.isAdmin = isAdmin;
        this.impersonatedBy = impersonatedBy;
    }

    /**
     * This user, impersonated by the admin `admin` (an On-Behalf-Of request, see
     * ExternalPrincipalResolver.resolveOnBehalf). Everything still runs as this user.
     */
    NtrlocPrincipal impersonated(UUID admin) {
        return new NtrlocPrincipal(id, displayName, email, groupIds, isAdmin, admin);
    }

    public UUID id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String email() {
        return email;
    }

    public Set<UUID> groupIds() {
        return groupIds;
    }

    /**
     * The admin actually making this request on this user's behalf, or null when it's this user's own.
     * Recorded as a ledger entry's impersonated_by; created_by is always this user.
     */
    @Nullable
    public UUID impersonatedBy() {
        return impersonatedBy;
    }

    /** Admins bypass category authorization entirely -- not constrained by any policy. */
    public boolean isAdmin() {
        return isAdmin;
    }

    @Override
    public String getName() {
        return email;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof NtrlocPrincipal other
                && id.equals(other.id)
                && Objects.equals(displayName, other.displayName)
                && Objects.equals(email, other.email)
                && groupIds.equals(other.groupIds)
                && isAdmin == other.isAdmin
                && Objects.equals(impersonatedBy, other.impersonatedBy);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, displayName, email, groupIds, isAdmin, impersonatedBy);
    }

    @Override
    public String toString() {
        return "NtrlocPrincipal[id=" + id + ", email=" + email + ", isAdmin=" + isAdmin
                + (impersonatedBy != null ? ", impersonatedBy=" + impersonatedBy : "") + "]";
    }
}
