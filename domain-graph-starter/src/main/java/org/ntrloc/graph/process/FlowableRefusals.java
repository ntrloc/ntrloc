/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.flowable.common.engine.api.FlowableObjectNotFoundException;
import org.flowable.common.engine.api.FlowableTaskAlreadyClaimedException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * The engine's refusals (its FlowableExceptions, and its XML parsers' exceptions, which aren't), in the app's own
 * words: its messages name its internals, so the client gets a generic reason and the engine's message is logged with
 * the request's trace id (ErrorResponses logs a refusal's cause). Anything that isn't the engine's refusal is left to
 * become a 500.
 */
public final class FlowableRefusals {

    private FlowableRefusals() {
    }

    /**
     * The response for an exception thrown by the engine.
     *
     * @param e what the engine threw
     * @param notFound the reason given when what was asked for doesn't exist
     * @param otherwise the reason given for any other refusal
     * @return a 404, a 409 for a task already claimed, or a 400
     */
    public static ResponseStatusException refusal(RuntimeException e, String notFound, String otherwise) {
        return switch (e) {
            case FlowableObjectNotFoundException _ -> new ResponseStatusException(HttpStatus.NOT_FOUND, notFound, e);
            case FlowableTaskAlreadyClaimedException _ -> new ResponseStatusException(HttpStatus.CONFLICT, "Someone else has already claimed this task.", e);
            default -> new ResponseStatusException(HttpStatus.BAD_REQUEST, otherwise, e);
        };
    }
}
