/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;

import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What an admin is told about a failure that's recorded rather than answered (e.g. an item background work couldn't
 * do): the app's own words for a refusal it threw, otherwise a generic reason and a reference that finds the logged
 * details, never the exception's text.
 */
public final class FailureReasons {

    private FailureReasons() {
    }

    /**
     * A reference for the logs: the current trace id, or a new random one where no trace is under way.
     *
     * @return the reference
     */
    public static String reference() {
        SpanContext span = Span.current().getSpanContext();
        return span.isValid() ? span.getTraceId() : HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextLong());
    }

    /**
     * The reason to record for {@code e}, logged under {@code reference}.
     *
     * @param e what was thrown
     * @param otherwise the reason when {@code e} isn't one of this app's refusals
     * @param reference where the cause is logged
     * @return the reason
     */
    public static String reason(RuntimeException e, String otherwise, String reference) {
        if (e instanceof IllegalArgumentException && ErrorResponses.thrownByThisApp(e) && e.getMessage() != null) return e.getMessage();
        return otherwise + " (reference " + reference + ")";
    }
}
