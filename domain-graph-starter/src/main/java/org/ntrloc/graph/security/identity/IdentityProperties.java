/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * graph.security.identity: who may sign in, and how. graph.security.identity.seed-local-accounts (LocalAccountSeeder)
 * is read by its condition alone.
 */
@Component
@ConfigurationProperties(prefix = "graph.security.identity")
public class IdentityProperties {

    private Local local = new Local();
    private AutoProvision autoProvision = new AutoProvision();

    /** Creates the properties, with their defaults. */
    public IdentityProperties() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * Local sign-in's settings.
     *
     * @return the settings
     */
    public Local getLocal() {
        return local;
    }

    /**
     * Sets local sign-in's settings.
     *
     * @param local the settings
     */
    public void setLocal(Local local) {
        this.local = local;
    }

    /**
     * Auto-provisioning's settings.
     *
     * @return the settings
     */
    public AutoProvision getAutoProvision() {
        return autoProvision;
    }

    /**
     * Sets auto-provisioning's settings.
     *
     * @param autoProvision the settings
     */
    public void setAutoProvision(AutoProvision autoProvision) {
        this.autoProvision = autoProvision;
    }

    /** Whether local username/password sign-in is offered: the way back in if LDAP, OIDC and SAML stop working. */
    public static class Local {
        private boolean enabled = true;

        /** Creates the settings, with local sign-in on. */
        public Local() {
            // Constructor required by doclint for Javadoc purposes.
        }

        /**
         * Whether local sign-in is offered.
         *
         * @return whether it is
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether local sign-in is offered.
         *
         * @param enabled whether it is
         */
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

        /** Creates the settings, with auto-provisioning off. */
        public AutoProvision() {
            // Constructor required by doclint for Javadoc purposes.
        }

        /**
         * Whether accounts are made at sign-in.
         *
         * @return whether they are
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * Sets whether accounts are made at sign-in.
         *
         * @param enabled whether they are
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
