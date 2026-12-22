package org.ntrloc.graph.peering;

/** Something about a peering operation an admin (or a peer) needs to hear about, with the HTTP status that says so. */
class PeeringException extends RuntimeException {

    private final int status;

    PeeringException(int status, String message) {
        super(message);
        this.status = status;
    }

    PeeringException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    int status() {
        return status;
    }
}
