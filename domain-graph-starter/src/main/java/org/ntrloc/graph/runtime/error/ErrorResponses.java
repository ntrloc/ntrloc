/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.ui.BrandingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every error response the server sends, whatever caused it: a page for a browser, JSON for everything else, each with
 * the request's trace and span ids. A server error (5xx) never shows what went wrong; it's logged here with those ids,
 * so the trace id someone quotes finds its log lines. A refusal (4xx) shows the reason the code gave it, if any, or
 * words for its status.
 */
@Component
public class ErrorResponses {

    /** A request attribute: the reason for a refusal sent with sendError, where no exception carries one. */
    public static final String REASON = ErrorResponses.class.getName() + ".reason";

    private static final Logger LOG = LoggerFactory.getLogger(ErrorResponses.class);

    private final BrandingProperties branding;

    /**
     * Creates the renderer.
     *
     * @param branding the domain's name, for error pages
     */
    public ErrorResponses(BrandingProperties branding) {
        this.branding = branding;
    }

    /**
     * The response for this error. {@code extra}: more JSON fields (e.g. a validation's errors). {@code cause}: logged for a 5xx.
     *
     * @param request the request that failed
     * @param status the response's status
     * @param reason why, in the app's words; null for the status's own
     * @param extra more JSON fields
     * @param cause what was thrown, if anything
     * @return an error page for a browser, JSON otherwise
     */
    public ResponseEntity<Object> render(HttpServletRequest request, HttpStatus status, @Nullable String reason, Map<String, Object> extra,
                                         @Nullable Throwable cause) {
        String path = (String) request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        if (path == null) path = request.getRequestURI();
        Ids ids = ids(request);
        Object method = request.getAttribute(RequestTraceFilter.METHOD) != null ? request.getAttribute(RequestTraceFilter.METHOD) : request.getMethod();
        if (status.is5xxServerError()) {
            LOG.error("{} {} failed with {} (trace={} span={})", method, path, status.value(), ids.traceId(), ids.spanId(), cause);
        } else if (cause instanceof org.springframework.web.server.ResponseStatusException e && e.getCause() != null) {
            // A refusal put in the app's own words: what it stands for is logged, not shown.
            LOG.warn("{} {} refused with {}: {} (trace={} span={})", method, path, status.value(), e.getReason(), ids.traceId(),
                    ids.spanId(), e.getCause());
        }
        String message = message(status, reason);
        if (wantsPage(request)) {
            return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML).body(page(status, path, message, ids.traceId()));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", status.is5xxServerError() && ids.traceId() != null ? message + " (trace " + ids.traceId() + ")" : message);
        body.put("path", path);
        body.put("traceId", ids.traceId());
        body.put("spanId", ids.spanId());
        body.putAll(extra);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    /**
     * Whether this app's own code threw it: then its message is in the app's words, not a library's.
     *
     * @param e what was thrown
     * @return whether this app threw it
     */
    public static boolean thrownByThisApp(Throwable e) {
        StackTraceElement[] frames = e.getStackTrace();
        return frames.length > 0 && frames[0].getClassName().startsWith("org.ntrloc.");
    }

    private record Ids(@Nullable String traceId, @Nullable String spanId) {}

    /** The request's own (RequestTraceFilter), which outlive its span; else whatever span is current. */
    private static Ids ids(HttpServletRequest request) {
        String traceId = (String) request.getAttribute(RequestTraceFilter.TRACE_ID);
        if (traceId != null) return new Ids(traceId, (String) request.getAttribute(RequestTraceFilter.SPAN_ID));
        SpanContext span = Span.current().getSpanContext();
        return span.isValid() ? new Ids(span.getTraceId(), span.getSpanId()) : new Ids(null, null);
    }

    private static String message(HttpStatus status, @Nullable String reason) {
        if (status.is4xxClientError() && reason != null && !reason.isBlank()) return reason;
        return switch (status) {
            case BAD_REQUEST -> "The request couldn't be understood.";
            case UNAUTHORIZED -> "Sign in to see this.";
            case FORBIDDEN -> "You don't have access to this.";
            case NOT_FOUND -> "There's nothing here.";
            case METHOD_NOT_ALLOWED -> "This can't be done here.";
            case CONFLICT -> "This clashes with something that changed meanwhile.";
            default -> status.is5xxServerError()
                    ? "Something went wrong on our side. If it keeps happening, give your administrator the trace ID."
                    : status.getReasonPhrase() + ".";
        };
    }

    private static boolean wantsPage(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.contains(MediaType.TEXT_HTML_VALUE);
    }

    private static String heading(HttpStatus status) {
        return status.is5xxServerError() ? "SERVER ERROR" : status.getReasonPhrase().toUpperCase();
    }

    private String page(HttpStatus status, String path, String message, @Nullable String traceId) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>%1$s – %2$s</title>
                  <style>
                    body { margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
                           background: #141414; color: #d6d6d6; font-family: system-ui, sans-serif; }
                    main { width: min(560px, calc(100vw - 32px)); box-sizing: border-box; padding: 40px; border-radius: 12px;
                           background: #1e1e1e; border: 1px solid #2e2e2e; box-shadow: 0 12px 32px rgba(0, 0, 0, 0.4); }
                    .status { margin: 0; color: #8a8a8a; font-size: 14px; letter-spacing: 0.08em; }
                    h1 { margin: 4px 0 16px; color: #f2f2f2; font-size: 40px; letter-spacing: 0.04em; }
                    .path { margin: 0 0 16px; font-family: ui-monospace, monospace; font-size: 14px; color: #b8b8b8; overflow-wrap: anywhere; }
                    .message { margin: 0 0 24px; font-size: 16px; line-height: 1.5; }
                    .trace { margin: 0 0 24px; font-family: ui-monospace, monospace; font-size: 13px; color: #8a8a8a; overflow-wrap: anywhere; }
                    a { color: #6aa9ff; }
                  </style>
                </head>
                <body>
                  <main>
                    <p class="status">%3$d</p>
                    <h1>%1$s</h1>
                    <p class="path">%4$s</p>
                    <p class="message">%5$s</p>
                    %6$s
                    <a href="/">Back to %2$s</a>
                  </main>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(heading(status)), HtmlUtils.htmlEscape(branding.displayName()), status.value(),
                HtmlUtils.htmlEscape(path), HtmlUtils.htmlEscape(message),
                traceId == null ? "" : "<p class=\"trace\">Trace ID: " + HtmlUtils.htmlEscape(traceId) + "</p>");
    }
}
