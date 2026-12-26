/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import java.security.SecureRandom;

/**
 * A short id for a new process or decision whose proposed key is taken. Prefixed, so it's always a valid XML name; not
 * a secret.
 */
public final class ShortIdGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String HEX = "0123456789abcdef";
    private static final int LENGTH = 7;

    private ShortIdGenerator() {
    }

    public static String generate(String prefix) {
        StringBuilder sb = new StringBuilder(prefix.length() + LENGTH);
        sb.append(prefix);
        for (int i = 0; i < LENGTH; i++) {
            sb.append(HEX.charAt(RANDOM.nextInt(HEX.length())));
        }
        return sb.toString();
    }
}
