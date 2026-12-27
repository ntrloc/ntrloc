/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Keeps the request's trace and span ids (its OpenTelemetry server span, started by the filter before this one) on the
 * request: an error is rendered in a later dispatch, after that span has ended, and its page and log line give these
 * ids.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestTraceFilter extends OncePerRequestFilter {

    static final String TRACE_ID = RequestTraceFilter.class.getName() + ".traceId";
    static final String SPAN_ID = RequestTraceFilter.class.getName() + ".spanId";
    /** The error dispatch reports its own method, not the request's. */
    static final String METHOD = RequestTraceFilter.class.getName() + ".method";

    /** Creates the filter. */
    public RequestTraceFilter() {
        // Constructor required by doclint for Javadoc purposes.
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        SpanContext span = Span.current().getSpanContext();
        if (span.isValid()) {
            request.setAttribute(TRACE_ID, span.getTraceId());
            request.setAttribute(SPAN_ID, span.getSpanId());
        }
        request.setAttribute(METHOD, request.getMethod());
        chain.doFilter(request, response);
    }
}
