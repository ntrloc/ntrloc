/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security;

import java.util.Objects;

import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;

/**
 * What a browser holds once signed in to ntrloc, for WebTestClient tests: its session, and the CSRF token ntrloc set in
 * the XSRF-TOKEN cookie, which its pages send back as the X-XSRF-TOKEN header with every write (SecurityConfig).
 */
public record BrowserSession(String session, String csrf) {

    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    /** The browser signed in with this session, after loading a page, which hands it the token. */
    public static BrowserSession of(WebTestClient client, String session) {
        var result = client.get().uri("/api/account/me").cookie("SESSION", session).exchange()
                .expectStatus().isOk().expectBody().returnResult();
        return new BrowserSession(session, Objects.requireNonNull(result.getResponseCookies().getFirst(CSRF_COOKIE),
                "ntrloc set no " + CSRF_COOKIE + " cookie").getValue());
    }

    public static BrowserSession of(WebTestClient client, ResponseCookie session) {
        return of(client, session.getValue());
    }

    /**
     * Submits the real sign-in form as its page does: opened first, with whatever cookies the browser has, and posted
     * with the token it carries. Not followed: the redirect's target tells success from failure.
     */
    public static EntityExchangeResult<Void> submitSignIn(WebTestClient client, MultiValueMap<String, String> cookies,
                                                          String username, String password) {
        var page = client.get().uri("/login").cookies(c -> c.addAll(cookies)).exchange()
                .expectStatus().isOk().expectBody().returnResult();
        ResponseCookie issued = page.getResponseCookies().getFirst(CSRF_COOKIE);
        String token = issued != null ? issued.getValue() : cookies.getFirst(CSRF_COOKIE);
        MultiValueMap<String, String> sent = new LinkedMultiValueMap<>(cookies);
        sent.set(CSRF_COOKIE, token);
        return client.post().uri("/login").cookies(c -> c.addAll(sent))
                .body(BodyInserters.fromFormData("username", username).with("password", password).with("_csrf", token))
                .exchange()
                .expectStatus().is3xxRedirection()
                .expectBody(Void.class)
                .returnResult();
    }

    public static EntityExchangeResult<Void> submitSignIn(WebTestClient client, String username, String password) {
        return submitSignIn(client, new LinkedMultiValueMap<>(), username, password);
    }

    /** A request from this browser: its session, and the token as cookie and header. */
    public WebTestClient.RequestBodySpec on(WebTestClient.RequestBodySpec request) {
        return request.cookie("SESSION", session).cookie(CSRF_COOKIE, csrf).header(CSRF_HEADER, csrf);
    }

    public WebTestClient.RequestHeadersSpec<?> on(WebTestClient.RequestHeadersSpec<?> request) {
        return request.cookie("SESSION", session).cookie(CSRF_COOKIE, csrf).header(CSRF_HEADER, csrf);
    }

    /** Signs out, as the UIs' Logout does: a form posted with the token. */
    public WebTestClient.ResponseSpec signOut(WebTestClient client) {
        return client.post().uri("/logout").cookie("SESSION", session).cookie(CSRF_COOKIE, csrf)
                .body(BodyInserters.fromFormData("_csrf", csrf))
                .exchange();
    }
}
