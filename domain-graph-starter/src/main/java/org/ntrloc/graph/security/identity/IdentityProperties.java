/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

// graph.security.identity: who may sign in, and how. graph.security.identity.seed-local-accounts (LocalAccountSeeder)
// is read by its condition alone.
@Component
@ConfigurationProperties(prefix = "graph.security.identity")
public class IdentityProperties {

    private Local local = new Local();
    private AutoProvision autoProvision = new AutoProvision();

    public Local getLocal() {
        return local;
    }

    public void setLocal(Local local) {
        this.local = local;
    }

    public AutoProvision getAutoProvision() {
        return autoProvision;
    }

    public void setAutoProvision(AutoProvision autoProvision) {
        this.autoProvision = autoProvision;
    }

    /** Whether local username/password sign-in is offered: the way back in if LDAP, OIDC and SAML stop working. */
    public static class Local {
        private boolean enabled = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }

    /**
     * Whether someone an external identity provider (LDAP, OIDC, SAML) signs in, with no ntrloc account yet, gets one
     * made at sign-in, or is turned away.
     */
    public static class AutoProvision {
        private boolean enabled = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
