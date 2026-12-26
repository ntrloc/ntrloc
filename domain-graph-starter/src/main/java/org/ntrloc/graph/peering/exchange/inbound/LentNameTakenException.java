/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

/**
 * A type lent to this domain can't be made here: a type of its own already has that name. Nothing here is renamed to
 * make room; an admin here renames theirs, and the source sends it again.
 */
public class LentNameTakenException extends RuntimeException {

    /** The name taken. */
    private final String name;

    /**
     * Creates the exception.
     *
     * @param name the name taken
     */
    public LentNameTakenException(String name) {
        super("This domain already has its own type named " + name);
        this.name = name;
    }

    /**
     * The name taken.
     *
     * @return the name
     */
    public String name() {
        return name;
    }
}
