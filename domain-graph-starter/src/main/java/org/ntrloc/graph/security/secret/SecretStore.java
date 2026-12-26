/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.secret;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Every secret ntrloc keeps in its own database (table secret), encrypted with graph.security.secret.key, which lives
 * outside it. It's the only way to keep one: SecretCipher is package-private behind it, so none ends up in plain text.
 * Each secret has exactly one owner, which holds its id, and keeps and removes it in the same transaction as itself.
 */
@Component
public class SecretStore {

    private static final String ID = "id";

    private final JdbcClient jdbc;
    private final SecretCipher cipher;

    SecretStore(JdbcClient jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    /**
     * Whether a secret can be kept: false without graph.security.secret.key.
     *
     * @return whether it can
     */
    public boolean canKeep() {
        return cipher.isConfigured();
    }

    /**
     * Keeps a secret, for its owner to hold the id of.
     *
     * @param plaintext the secret
     * @return its id
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID keep(String plaintext) {
        return jdbc.sql("INSERT INTO secret (value_encrypted) VALUES (:value) RETURNING id")
                .param("value", cipher.encrypt(plaintext)).query(UUID.class).single();
    }

    /**
     * The secret, decrypted.
     *
     * @param id the secret's id
     * @return the secret
     */
    public String read(UUID id) {
        String stored = jdbc.sql("SELECT value_encrypted FROM secret WHERE id = :id").param(ID, id).query(String.class)
                .optional().orElseThrow(() -> new IllegalStateException("No secret " + id));
        return cipher.decrypt(stored);
    }

    /**
     * Removes a secret its owner no longer holds.
     *
     * @param id the secret's id
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void remove(UUID id) {
        jdbc.sql("DELETE FROM secret WHERE id = :id").param(ID, id).update();
    }
}
