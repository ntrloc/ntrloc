/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.signin;

import org.ntrloc.graph.security.identity.IdentityProperties;

import org.ntrloc.graph.runtime.startup.SystemIdentity;
import org.springframework.http.MediaType;
import org.ntrloc.graph.security.identity.signin.OidcProviderService.OidcProvider;
import org.ntrloc.graph.security.identity.signin.SamlProviderService.SamlProvider;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The login page, offering local sign-in and each enabled provider. */
@RestController
public class LoginController {

    private record SignInButton(String pathPrefix, String registrationId, String label) {}

    private final IdentityProperties identityProperties;
    private final SystemIdentity identity;
    private final OidcProviderService oidcProviders;
    private final SamlProviderService samlProviders;
    private final LdapConfigurationService ldapConfiguration;

    /**
     * Creates the controller.
     *
     * @param identityProperties whether local sign-in is offered
     * @param identity the system's name, for the page
     * @param oidcProviders the OIDC providers to offer
     * @param samlProviders the SAML providers to offer
     * @param ldapConfiguration whether LDAP sign-in is on
     */
    public LoginController(IdentityProperties identityProperties, SystemIdentity identity,
                           OidcProviderService oidcProviders, SamlProviderService samlProviders,
                           LdapConfigurationService ldapConfiguration) {
        this.identityProperties = identityProperties;
        this.identity = identity;
        this.oidcProviders = oidcProviders;
        this.samlProviders = samlProviders;
        this.ldapConfiguration = ldapConfiguration;
    }

    /**
     * The login page.
     *
     * @param error present after a failed sign-in
     * @param csrf the request's CSRF token, for the form
     * @return the page's HTML
     */
    @GetMapping(value = "/login", produces = MediaType.TEXT_HTML_VALUE)
    public String loginPage(
            @RequestParam(required = false) String error, CsrfToken csrf) {
        String csrfField = "<input type=\"hidden\" name=\"%s\" value=\"%s\" />"
                .formatted(HtmlUtils.htmlEscape(csrf.getParameterName()), HtmlUtils.htmlEscape(csrf.getToken()));

        String displayName = HtmlUtils.htmlEscape(identity.name());
        StringBuilder html = new StringBuilder();
        html.append("""
            <!DOCTYPE html>
            <html>
            <head>
                <title>%s Login</title>""".formatted(displayName));
        html.append("""
                <script>
                    (function () {
                        var stored = localStorage.getItem('theme');
                        if (stored === 'light' || stored === 'dark') document.documentElement.dataset.theme = stored;
                    })();
                </script>
                <style>
                    :root { color-scheme: dark; --bg: #161616; --card: #1e1e1e; --card-border: #2e2e2e;
                            --text: #d6d6d6; --text-h: #f3f4f6; --muted: #8a8a8a; --input-bg: #121212;
                            --input-border: #3a3a3a; --rule: #2e2e2e; --error: #f0a0a0;
                            --shadow: 0 12px 32px rgba(0,0,0,0.4); }
                    @media (prefers-color-scheme: light) {
                        :root:not([data-theme='dark']) { color-scheme: light; --bg: #f5f5f5; --card: #fff;
                            --card-border: #e5e4e7; --text: #333; --text-h: #08060d; --muted: #666; --input-bg: #fff;
                            --input-border: #ccc; --rule: #eee; --error: #c0392b; --shadow: 0 2px 8px rgba(0,0,0,0.1); }
                    }
                    :root[data-theme='light'] { color-scheme: light; --bg: #f5f5f5; --card: #fff;
                        --card-border: #e5e4e7; --text: #333; --text-h: #08060d; --muted: #666; --input-bg: #fff;
                        --input-border: #ccc; --rule: #eee; --error: #c0392b; --shadow: 0 2px 8px rgba(0,0,0,0.1); }
                    body { font-family: system-ui, sans-serif; display: flex; justify-content: center;
                           align-items: center; height: 100vh; margin: 0; background: var(--bg); color: var(--text); }
                    .login-container { background: var(--card); border: 1px solid var(--card-border); padding: 2rem;
                                       border-radius: 8px; box-shadow: var(--shadow); width: 360px; }
                    h2 { text-align: center; margin-bottom: 1.5rem; color: var(--text-h); }
                    .btn { width: 100%; padding: 0.6rem; border: none; border-radius: 4px;
                           cursor: pointer; font-size: 1rem; margin-bottom: 0.5rem; }
                    .btn-oauth { background: #e24a4a; color: white; }
                    .btn-primary { background: #4a90e2; color: white; }
                    .form-group { margin-bottom: 0.75rem; }
                    label { display: block; margin-bottom: 0.25rem; font-size: 0.85rem; }
                    input { width: 100%; padding: 0.5rem; border: 1px solid var(--input-border); border-radius: 4px;
                            box-sizing: border-box; background: var(--input-bg); color: var(--text-h); }
                    .divider { text-align: center; margin: 1rem 0;
                               border-top: 1px solid var(--rule); line-height: 0; }
                    .divider span { background: var(--card); padding: 0 0.5rem;
                                    color: var(--muted); font-size: 0.85rem; }
                    .section-label { font-size: 0.8rem; color: var(--muted);
                                     margin-bottom: 0.5rem; font-weight: bold; }
                    .error { color: var(--error); font-size: 0.85rem;
                             margin-bottom: 1rem; text-align: center; }
                </style>
            </head>
            <body>
            <div class="login-container">
            """);
        html.append("<h2>%s</h2>".formatted(displayName));

        if (error != null) {
            html.append("""
                <div class="error">Invalid credentials. Please try again.</div>
                """);
        }

        boolean first = true;

        // Single sign-on first: one button per enabled OpenID Connect and SAML provider.
        List<SignInButton> buttons = new ArrayList<>();
        for (OidcProvider provider : oidcProviders.enabledProviders()) {
            buttons.add(new SignInButton("/oauth2/authorization/", provider.registrationId(), provider.displayName()));
        }
        for (SamlProvider provider : samlProviders.enabledProviders()) {
            buttons.add(new SignInButton("/saml2/authenticate/", provider.registrationId(), provider.displayName()));
        }
        if (!buttons.isEmpty()) {
            html.append("""
                <div class="section-label">Single Sign-On</div>
                """);
            for (SignInButton button : buttons) {
                html.append("""
                    <a href="%s%s" style="text-decoration:none">
                        <button class="btn btn-oauth">Sign In with %s</button>
                    </a>
                    """.formatted(button.pathPrefix(), UriUtils.encodePathSegment(button.registrationId(), StandardCharsets.UTF_8),
                        HtmlUtils.htmlEscape(button.label())));
            }
            first = false;
        }

        // LDAP second
        if (ldapConfiguration.isEnabled()) {
            if (!first) {
                html.append("""
                    <div class="divider"><span>or</span></div>
                    """);
            }
            html.append("""
                <div class="section-label">Directory Login</div>
                <form action="/login" method="post">
                    %CSRF%
                    <div class="form-group">
                        <label>Username</label>
                        <input type="text" name="username" required />
                    </div>
                    <div class="form-group">
                        <label>Password</label>
                        <input type="password" name="password" required />
                    </div>
                    <button type="submit" class="btn btn-primary">
                        Sign In with Directory
                    </button>
                </form>
                """.replace("%CSRF%", csrfField));
            first = false;
        }

        // Local last
        if (identityProperties.getLocal().isEnabled()) {
            if (!first) {
                html.append("""
                    <div class="divider"><span>or</span></div>
                    """);
            }
            html.append("""
                <div class="section-label">Local Account</div>
                <form action="/login" method="post">
                    %CSRF%
                    <div class="form-group">
                        <label>Email</label>
                        <input type="text" name="username" autocomplete="username" required />
                    </div>
                    <div class="form-group">
                        <label>Password</label>
                        <input type="password" name="password" required />
                    </div>
                    <button type="submit" class="btn btn-primary">Sign In</button>
                </form>
                """.replace("%CSRF%", csrfField));
        }

        html.append("</div></body></html>");
        return html.toString();
    }
}
