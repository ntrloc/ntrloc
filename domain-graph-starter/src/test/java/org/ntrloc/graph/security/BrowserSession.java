/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security;

import org.ntrloc.graph.runtime.startup.SystemIdentity;
import java.util.Objects;

import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;

/**
 * What a browser holds once signed in to ntrloc, for WebTestClient tests: its session, and the CSRF token ntrloc set in
 * its CSRF cookie, which its pages send back as the X-XSRF-TOKEN header with every write (SecurityConfig).
 */
public record BrowserSession(SystemIdentity system, String session, String csrf) {

    /** The system the test configuration runs (application.yml), which names the cookies. */
    public static final SystemIdentity TEST_SYSTEM = new SystemIdentity("domain-graph", "test");
    public static final String SESSION_COOKIE = TEST_SYSTEM.sessionCookieName();
    public static final String CSRF_COOKIE = TEST_SYSTEM.csrfCookieName();
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    /** The browser signed in with this session, after loading a page, which hands it the token. */
    public static BrowserSession of(WebTestClient client, String session) {
        return of(client, TEST_SYSTEM, session);
    }

    public static BrowserSession of(WebTestClient client, ResponseCookie session) {
        return of(client, session.getValue());
    }

    /** The browser signed in to this system (which names its cookies) with this session. */
    public static BrowserSession of(WebTestClient client, SystemIdentity system, String session) {
        var result = client.get().uri("/api/account/me").cookie(system.sessionCookieName(), session).exchange()
                .expectStatus().isOk().expectBody().returnResult();
        return new BrowserSession(system, session, Objects.requireNonNull(result.getResponseCookies().getFirst(system.csrfCookieName()),
                "ntrloc set no " + system.csrfCookieName() + " cookie").getValue());
    }

    /**
     * Submits the real sign-in form as its page does: opened first, with whatever cookies the browser has, and posted
     * with the token it carries. Not followed: the redirect's target tells success from failure.
     */
    public static EntityExchangeResult<Void> submitSignIn(WebTestClient client, SystemIdentity system, MultiValueMap<String, String> cookies,
                                                          String username, String password) {
        String csrfCookie = system.csrfCookieName();
        var page = client.get().uri("/login").cookies(c -> c.addAll(cookies)).exchange()
                .expectStatus().isOk().expectBody().returnResult();
        ResponseCookie issued = page.getResponseCookies().getFirst(csrfCookie);
        String token = issued != null ? issued.getValue() : cookies.getFirst(csrfCookie);
        MultiValueMap<String, String> sent = new LinkedMultiValueMap<>(cookies);
        sent.set(csrfCookie, token);
        return client.post().uri("/login").cookies(c -> c.addAll(sent))
                .body(BodyInserters.fromFormData("username", username).with("password", password).with("_csrf", token))
                .exchange()
                .expectStatus().is3xxRedirection()
                .expectBody(Void.class)
                .returnResult();
    }

    public static EntityExchangeResult<Void> submitSignIn(WebTestClient client, MultiValueMap<String, String> cookies,
                                                          String username, String password) {
        return submitSignIn(client, TEST_SYSTEM, cookies, username, password);
    }

    public static EntityExchangeResult<Void> submitSignIn(WebTestClient client, SystemIdentity system, String username, String password) {
        return submitSignIn(client, system, new LinkedMultiValueMap<>(), username, password);
    }

    public static EntityExchangeResult<Void> submitSignIn(WebTestClient client, String username, String password) {
        return submitSignIn(client, TEST_SYSTEM, username, password);
    }

    /** A request from this browser: its session, and the token as cookie and header. */
    public WebTestClient.RequestBodySpec on(WebTestClient.RequestBodySpec request) {
        return request.cookie(system.sessionCookieName(), session).cookie(system.csrfCookieName(), csrf).header(CSRF_HEADER, csrf);
    }

    public WebTestClient.RequestHeadersSpec<?> on(WebTestClient.RequestHeadersSpec<?> request) {
        return request.cookie(system.sessionCookieName(), session).cookie(system.csrfCookieName(), csrf).header(CSRF_HEADER, csrf);
    }

    /** Signs out, as the UIs' Logout does: a form posted with the token. */
    public WebTestClient.ResponseSpec signOut(WebTestClient client) {
        return client.post().uri("/logout").cookie(system.sessionCookieName(), session).cookie(system.csrfCookieName(), csrf)
                .body(BodyInserters.fromFormData("_csrf", csrf))
                .exchange();
    }
}

