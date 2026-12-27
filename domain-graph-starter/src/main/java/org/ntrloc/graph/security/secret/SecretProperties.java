/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.secret;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** graph.security.secret: the key SecretCipher encrypts stored secrets with. */
@Component
@ConfigurationProperties(prefix = "graph.security.secret")
public class SecretProperties {

    /**
     * Base64 of a 32-byte AES key (e.g. {@code openssl rand -base64 32}), kept outside the database. Without one, nothing
     * that needs a secret can be saved.
     */
    private String key;

    /** Creates the properties. */
    public SecretProperties() {
        // Constructor required by doclint for Javadoc purposes.
    }

    /**
     * The encryption key.
     *
     * @return the key, or null if none is set
     */
    public String getKey() {
        return key;
    }

    /**
     * Sets the encryption key.
     *
     * @param key the key
     */
    public void setKey(String key) {
        this.key = key;
    }
}
