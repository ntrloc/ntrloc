/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.error;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.ntrloc.graph.runtime.startup.SystemIdentity;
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

    private final SystemIdentity identity;

    /**
     * Creates the renderer.
     *
     * @param identity the system's name, for error pages
     */
    public ErrorResponses(SystemIdentity identity) {
        this.identity = identity;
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
                  <script>
                    (function () {
                      var stored = localStorage.getItem('theme');
                      if (stored === 'light' || stored === 'dark') document.documentElement.dataset.theme = stored;
                    })();
                  </script>
                  <style>
                    :root { color-scheme: dark; --bg: #141414; --card: #1e1e1e; --card-border: #2e2e2e; --text: #d6d6d6;
                            --text-h: #f2f2f2; --muted: #8a8a8a; --path: #b8b8b8; --link: #6aa9ff;
                            --shadow: 0 12px 32px rgba(0, 0, 0, 0.4); }
                    @media (prefers-color-scheme: light) {
                      :root:not([data-theme='dark']) { color-scheme: light; --bg: #f5f5f5; --card: #fff; --card-border: #e5e4e7;
                            --text: #333; --text-h: #08060d; --muted: #666; --path: #555; --link: #1a6fd6;
                            --shadow: 0 2px 8px rgba(0, 0, 0, 0.1); }
                    }
                    :root[data-theme='light'] { color-scheme: light; --bg: #f5f5f5; --card: #fff; --card-border: #e5e4e7;
                            --text: #333; --text-h: #08060d; --muted: #666; --path: #555; --link: #1a6fd6;
                            --shadow: 0 2px 8px rgba(0, 0, 0, 0.1); }
                    body { margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
                           background: var(--bg); color: var(--text); font-family: system-ui, sans-serif; }
                    main { width: min(560px, calc(100vw - 32px)); box-sizing: border-box; padding: 40px; border-radius: 12px;
                           background: var(--card); border: 1px solid var(--card-border); box-shadow: var(--shadow); }
                    .status { margin: 0; color: var(--muted); font-size: 14px; letter-spacing: 0.08em; }
                    h1 { margin: 4px 0 16px; color: var(--text-h); font-size: 40px; letter-spacing: 0.04em; }
                    .path { margin: 0 0 16px; font-family: ui-monospace, monospace; font-size: 14px; color: var(--path); overflow-wrap: anywhere; }
                    .message { margin: 0 0 24px; font-size: 16px; line-height: 1.5; }
                    .trace { margin: 0 0 24px; font-family: ui-monospace, monospace; font-size: 13px; color: var(--muted); overflow-wrap: anywhere; }
                    a { color: var(--link); }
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
                """.formatted(HtmlUtils.htmlEscape(heading(status)), HtmlUtils.htmlEscape(identity.name()), status.value(),
                HtmlUtils.htmlEscape(path), HtmlUtils.htmlEscape(message),
                traceId == null ? "" : "<p class=\"trace\">Trace ID: " + HtmlUtils.htmlEscape(traceId) + "</p>");
    }
}
