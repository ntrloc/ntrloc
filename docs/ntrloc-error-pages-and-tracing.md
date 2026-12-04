# Error pages and tracing

Raised by the user 2026-12-03 (during changesets Phase 5, deferred); built 2026-12-04.

## What the user asked for

- **A server error (5xx) never reveals internals:** no stack trace, exception class or message (SQL included).
- **Consistent error pages,** 4xx and 5xx alike (the user's mockup): a dark card, a big heading ("NOT FOUND",
  "SERVER ERROR"), the requested path, a friendly message, the status code, and "Span ID: …".
- **Every request is traced;** its trace and span ids are in the logs, so the id on a page finds its log lines.

## Principle (user, 2026-12-04)

- **No HTTP response reveals the system's internals:** no stack traces, table or SQL text, exception classes, framework
  or library messages. Revealing them shows an attacker how the system works and where to probe next (CWE-209). The
  details are logged, with the request's trace id.
- **5xx is only for the truly unexpected,** and says nothing of what went wrong.
- **4xx are client errors:** they may say why, in the app's own words or about the client's own input (a BPMN parse
  error describes the uploaded file).
- An action with expected failure modes may answer 200 with a result body of its own (`{ result: "error", reason }`),
  where that suits the API; not a blanket redesign of status codes (the user: don't go overboard).

## What was built

- **Tracing always on.** The OpenTelemetry SDK (opentelemetry-spring-boot-starter) used to be switched off whole while
  `graph.telemetry.enabled` was false, so there were no spans. Now it always runs, and that flag decides only whether
  anything is sent: off, every exporter (traces, metrics, logs) is `none`
  (`NtrlocTelemetryEnvironmentPostProcessor`). Cost: none measurable on the live projection benchmark (all scenarios
  within ±6% of the run before, both ways).
- **Ids in the logs.** OpenTelemetry's log4j context data puts `trace_id` and `span_id` on every event logged while a
  span is current; the log pattern (`log4j2-spring.xml`) prints them as `[trace=… span=…]` (nothing outside a request).
- **One renderer for every error** (`ErrorResponses`), whatever caused it. A browser (`Accept: text/html`) gets the page;
  anything else gets JSON: `status`, `error`, `message`, `path`, `traceId`, `spanId`, plus a list where the UI needs
  one (`errors` for a rejected mutation, `problems` for an invalid role). It's used by `/error` (`ErrorPageController`,
  replacing Spring Boot's: exceptions no handler took, and statuses sent with `sendError` by controllers, Spring or the
  security filters) and by the exception handlers (`ApiExceptionHandler`, `ChangesetExceptionHandler`,
  `SandboxExceptionHandler`; the changeset and sandbox ones stay in their packages, since live code mustn't depend on
  them). Controllers that built their own error bodies (not-found returns, the process, task and decision deploy errors,
  the mutation and invalid-role responses) now throw, so they reach it too.
  - **5xx:** the message is "Something went wrong on our side…" with the trace id; nothing of the exception. It's
    logged at ERROR with the method, path, status, trace and span ids, and the stack trace.
  - **4xx:** the reason the code gave (a `ResponseStatusException`'s, a handled exception's message, or
    `ErrorResponses.REASON` set before `sendError`, as for a rejected token); otherwise words for the status.
  - **Trace id, not span id, on the page** (user, 2026-12-04): the trace is the whole request, every span in it, so it
    finds all its log lines; the JSON has both.
  - The ids come from `RequestTraceFilter`, which keeps the request's ids on it: `/error` is a later dispatch, after
    the request's span has ended.
- `ErrorPagesIntegrationTest` (8), with `FailingController`, a test fixture that throws an exception carrying
  internals.

- **No foreign text in responses** (after the principle above, 2026-12-04). Wherever an exception the app didn't author
  could reach a response, the client now gets the app's words and the log gets the rest:
  - process, decision and task endpoints catch only the engine's refusals (`FlowableRefusals`): no such
    process/task → 404, already claimed → 409, otherwise a generic 400 ("…couldn't be deployed. Check that it's valid
    BPMN."); the engine's message is logged at WARN with the trace id. Anything else is a logged 500.
  - `IllegalArgumentException` is a 400 with its message only when the app threw it (`ErrorResponses.thrownByThisApp`);
    one from a library or the JDK is a logged 500.
  - a malformed pipeline body keeps the app's own validation message, otherwise "The pipeline in the request isn't
    valid." (Jackson's message names classes).
  - the MCP process tools tell their caller the app's words, with the trace id.
  - background work's recorded failures (Operations card) show the app's own words or a generic reason with a
    reference that finds the log line (`FailureReasons`), not the exception's text.
  - one internal-invariant check (`PredicateEvaluator`) is an `IllegalStateException`, so a 500, not a 400 showing it.
  - Our own messages were scanned for internals: none name tables, SQL or stack details. Pipeline validation messages
    use class names that match the pipeline JSON's own vocabulary (`ADD_CATEGORIES`, ...), so they were left.

## Not done

- The admin UI shows a 5xx's message, which ends with "(trace …)"; it doesn't show ids for other errors.
- The LDAP, OIDC and SAML "test connection" results show the directory's or provider's error text, and the LDAP
  configuration's refusal names the `graph.security.secret-key` setting. Kept (user, 2026-12-04): fine while they're
  admin-only, which they are (`/api/admin/**` in the security filter chain, and each method's own check), pinned by
  `AdminApiGuardIntegrationTest.aNonAdmin_isRefusedTheSignInProvidersConnectionTests`.
