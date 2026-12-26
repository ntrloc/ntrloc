/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange;

/** Something about a peering operation an admin (or a peer) needs to hear about, with the HTTP status that says so. */
public class PeeringException extends RuntimeException {

    /** The HTTP status to answer with. */
    private final int status;

    /**
     * Creates the exception.
     *
     * @param status the HTTP status to answer with
     * @param message why, for the peer
     */
    public PeeringException(int status, String message) {
        super(message);
        this.status = status;
    }

    PeeringException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /**
     * The HTTP status to answer with.
     *
     * @return the status
     */
    public int status() {
        return status;
    }
}
