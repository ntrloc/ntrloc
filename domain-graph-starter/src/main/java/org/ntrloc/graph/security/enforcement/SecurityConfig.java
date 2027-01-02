/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.enforcement;

import org.ntrloc.graph.runtime.startup.SystemIdentity;
import org.ntrloc.graph.security.identity.IdentityProperties;
import org.ntrloc.graph.security.identity.signin.LdapConfigurationService;
import org.ntrloc.graph.security.identity.signin.NtrlocLdapAuthenticationProvider;
import org.ntrloc.graph.security.identity.signin.NtrlocOidcUserService;
import org.ntrloc.graph.security.identity.signin.NtrlocSamlResponseConverter;
import org.ntrloc.graph.security.identity.signin.OidcProviderService;
import org.ntrloc.graph.security.identity.signin.SamlProviderService;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.ntrloc.graph.security.identity.signin.ExternalUserProvisioner;
import org.ntrloc.graph.security.identity.signin.LocalAuthenticationProvider;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml5AuthenticationProvider;
import org.springframework.security.saml2.provider.service.authentication.Saml2AssertionAuthentication;
import org.springframework.security.saml2.provider.service.web.authentication.logout.OpenSaml5LogoutRequestResolver;
import org.springframework.security.saml2.provider.service.web.authentication.logout.Saml2RelyingPartyInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The HTTP security: how people sign in (local, LDAP, OIDC, SAML, personal access tokens), which paths are open, and
 * which are for admins only.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final Logger LOG = LoggerFactory.getLogger(SecurityConfig.class);

    private static final String LOGIN_PATH = "/login";

    private final IdentityProperties identityProperties;
    private final EnforcementProperties enforcementProperties;
    private final UserStore userStore;
    private final ExternalPrincipalResolver principals;
    private final ExternalUserProvisioner provisioner;
    private final LdapConfigurationService ldapConfiguration;
    private final OidcProviderService oidcProviders;
    private final SamlProviderService samlProviders;

    /**
     * Creates the configuration.
     *
     * @param identityProperties who may sign in, and how
     * @param enforcementProperties the open paths
     * @param userStore checks local credentials
     * @param principals resolves who signed in
     * @param provisioner makes accounts for people an identity provider signs in
     * @param ldapConfiguration the LDAP directory
     * @param oidcProviders the OIDC providers
     * @param samlProviders the SAML providers
     */
    public SecurityConfig(IdentityProperties identityProperties, EnforcementProperties enforcementProperties, UserStore userStore,
                           ExternalPrincipalResolver principals, ExternalUserProvisioner provisioner,
                           LdapConfigurationService ldapConfiguration, OidcProviderService oidcProviders,
                           SamlProviderService samlProviders) {
        this.identityProperties = identityProperties;
        this.enforcementProperties = enforcementProperties;
        this.userStore = userStore;
        this.principals = principals;
        this.provisioner = provisioner;
        this.ldapConfiguration = ldapConfiguration;
        this.oidcProviders = oidcProviders;
        this.samlProviders = samlProviders;
    }

    /**
     * LDAP, OIDC and SAML are configured in the admin UI, and a bad save there can leave no one able to sign in.
     * graph.security.identity.local.enabled is the way back: turn it on and restart.
     */
    @PostConstruct
    public void warnWithoutLocalLogin() {
        if (!identityProperties.getLocal().isEnabled()) {
            LOG.warn("Local login is off (graph.security.identity.local.enabled): if LDAP, OIDC and SAML sign-in stop working, "
                    + "turn it back on and restart to reach the admin UI");
        }
    }

    /**
     * The filter chain every request goes through.
     *
     * @param http the HTTP security to configure
     * @param entryPoint where an unauthenticated browser is sent
     * @param identity names the CSRF cookie
     * @return the filter chain
     * @throws Exception when the chain can't be built
     */
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthenticationEntryPoint entryPoint,
            SystemIdentity identity) throws Exception {
        // Username/password providers, tried in this order by the one AuthenticationManager that
        // HttpSecurity builds -- which also holds the OAuth2 login providers oauth2Login() registers
        // (so this must never be replaced by an explicit http.authenticationManager(...)). A
        // BadCredentialsException from one moves on to the next.
        http.authenticationProvider(new NtrlocLdapAuthenticationProvider(ldapConfiguration, principals, provisioner));
        if (identityProperties.getLocal().isEnabled()) {
            http.authenticationProvider(new LocalAuthenticationProvider(principals, userStore));
        }

        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokens(identity))
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .requireCsrfProtectionMatcher(SESSION_WRITES))
                .authorizeHttpRequests(auth -> auth
                        // The /error forward after a filter's error response is let through, so a rejected bearer token
                        // answers 401 rather than a redirect to /login.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(openPathPatterns()).permitAll()
                        // The admin UI and admin API, for admins only (security_user.is_admin, never granted
                        // authorities). Controllers check too; this keeps an endpoint that forgets from being left
                        // open.
                        .requestMatchers("/admin/**", "/api/admin/**").access((authentication, _) ->
                                new AuthorizationDecision(principals.fromAuthentication(authentication.get())
                                        .map(NtrlocPrincipal::isAdmin).orElse(false)))
                        .anyRequest().authenticated()
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(entryPoint)
                )
                .requestCache(cache -> cache.requestCache(pageRequestCache()))
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(logoutSuccessHandler())
                );

        // OpenID Connect only: a plain OAuth2 provider has no verified email to resolve a user by.
        // Unconditional, like formLogin below: providers come and go in the admin UI without a restart.
        http.oauth2Login(oauth -> oauth
                .loginPage(LOGIN_PATH)
                .clientRegistrationRepository(oidcProviders)
                // A disabled or deleted provider (an old bookmark, a stale login page) ends at the
                // login page's error, not a 500.
                .withObjectPostProcessor(new ObjectPostProcessor<OAuth2AuthorizationRequestRedirectFilter>() {
                    @Override
                    public <O extends OAuth2AuthorizationRequestRedirectFilter> O postProcess(O filter) {
                        filter.setAuthenticationFailureHandler(new SimpleUrlAuthenticationFailureHandler(LOGIN_PATH + "?error"));
                        return filter;
                    }
                })
                .userInfoEndpoint(userInfo -> userInfo
                        .oidcUserService(new NtrlocOidcUserService(principals, provisioner))
                        .userService(_ -> {
                            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_client"),
                                    "Only OpenID Connect providers are supported (request the openid scope)");
                        })));

        // SAML 2.0, unconditional for the same reason. Its own AuthenticationManager: the SAML provider
        // only ever handles an IdP's response, and NtrlocSamlResponseConverter turns that into the
        // ntrloc account. ntrloc's metadata for each IdP -- entity ID, ACS URL, signing certificate --
        // is served at SamlProviderService.METADATA_PATH. A failed sign-in ends at /login?error.
        OpenSaml5AuthenticationProvider samlAuthentication = new OpenSaml5AuthenticationProvider();
        samlAuthentication.setResponseAuthenticationConverter(
                new NtrlocSamlResponseConverter(samlProviders, principals, provisioner));
        http.saml2Login(saml -> saml
                .loginPage(LOGIN_PATH)
                .relyingPartyRegistrationRepository(samlProviders)
                .authenticationManager(new ProviderManager(samlAuthentication)));
        http.saml2Metadata(metadata -> metadata.metadataUrl(SamlProviderService.METADATA_PATH));
        // The IdP's side of SAML single logout, at SamlProviderService.SLO_PATH. Signing out starts at
        // logoutSuccessHandler(), so Spring's own trigger is moved off /logout.
        http.saml2Logout(logout -> logout
                .logoutUrl("/logout/saml2")
                .logoutRequest(request -> request.logoutUrl(SamlProviderService.SLO_PATH))
                .logoutResponse(response -> response.logoutUrl(SamlProviderService.SLO_PATH)));

        http.formLogin(form -> form.loginPage(LOGIN_PATH));

        http.httpBasic(Customizer.withDefaults());

        // Personal access tokens, checked on every request from the Authorization header, with no session; always on.
        http.addFilterAt(patFilter(), BasicAuthenticationFilter.class);
        http.addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class);

        return http.build();
    }

    /**
     * CSRF protection applies to writes by a browser signed in with a session cookie: the token is the XSRF-TOKEN
     * cookie, sent back as X-XSRF-TOKEN or a form's _csrf field. A request with its own Authorization header has no
     * session to forge, so it's exempt.
     */
    private static final RequestMatcher SESSION_WRITES = request ->
            CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request) && request.getHeader(HttpHeaders.AUTHORIZATION) == null;

    /**
     * Tokens are made lazily; reading it here makes sure the cookie is there for the UIs from the first page on,
     * including the one after sign-in, which replaces it.
     */
    private static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) token.getToken();
            chain.doFilter(request, response);
        }
    }

    private String[] openPathPatterns() {
        List<String> patterns = new ArrayList<>(List.of(LOGIN_PATH));
        if (enforcementProperties.getOpenPaths() != null) {
            patterns.addAll(enforcementProperties.getOpenPaths());
        }
        return patterns.toArray(new String[0]);
    }

    // Where signing in leads back to: the page asked for before it -- a GET asking for HTML, as a browser's
    // navigation does -- never an /api call. The admin UI keeps calling the API while its session lapses, and
    // remembering one of those calls would land the browser on its JSON after signing in, and leave it in the
    // history for Back to find.
    private static RequestCache pageRequestCache() {
        HttpSessionRequestCache cache = new HttpSessionRequestCache();
        cache.setRequestMatcher(request -> {
            String accept = request.getHeader(HttpHeaders.ACCEPT);
            return "GET".equals(request.getMethod())
                    && accept != null && accept.contains("text/html")
                    && !request.getRequestURI().startsWith(request.getContextPath() + "/api/");
        });
        return cache;
    }

    /**
     * Sends an unauthenticated browser to the login page.
     *
     * @return the entry point
     */
    @Bean
    public AuthenticationEntryPoint authenticationEntryPoint() {
        return new LoginUrlAuthenticationEntryPoint(LOGIN_PATH);
    }

    /**
     * Signs someone out of the external provider they signed in through too (OIDC by RP-initiated logout, SAML by
     * single logout), so its session can't sign them straight back in; everyone else goes to the login page.
     *
     * @return the handler
     */
    @Bean
    public LogoutSuccessHandler logoutSuccessHandler() {
        OidcClientInitiatedLogoutSuccessHandler oidc = new OidcClientInitiatedLogoutSuccessHandler(oidcProviders);
        oidc.setPostLogoutRedirectUri("{baseUrl}" + LOGIN_PATH);
        oidc.setDefaultTargetUrl(LOGIN_PATH);
        LogoutSuccessHandler saml = new Saml2RelyingPartyInitiatedLogoutSuccessHandler(
                new OpenSaml5LogoutRequestResolver(samlProviders));
        return (request, response, authentication) -> {
            if (authentication instanceof Saml2AssertionAuthentication signedIn
                    && samlProviders.supportsSingleLogout(signedIn.getRelyingPartyRegistrationId())) {
                saml.onLogoutSuccess(request, response, authentication);
            } else {
                oidc.onLogoutSuccess(request, response, authentication);
            }
        };
    }

    /**
     * The principal set here is the token owner's full NtrlocPrincipal, the same shape a local login's Authentication
     * carries. Requests without a Bearer header pass through untouched.
     */
    private final SecurityContextRepository patSecurityContextRepository = new RequestAttributeSecurityContextRepository();

    private OncePerRequestFilter patFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                String header = request.getHeader(HttpHeaders.AUTHORIZATION);
                if (header != null && header.startsWith("Bearer ")) {
                    String token = header.substring("Bearer ".length());
                    Optional<NtrlocPrincipal> principal = principals.byToken(token);
                    if (principal.isPresent()) {
                        Authentication auth = UsernamePasswordAuthenticationToken.authenticated(principal.get(), null, List.of());
                        SecurityContext context = SecurityContextHolder.createEmptyContext();
                        context.setAuthentication(auth);
                        SecurityContextHolder.setContext(context);
                        // Saved, not just set: an endpoint that completes asynchronously (a Mono
                        // or SseEmitter return) finishes on a second dispatch, which this
                        // OncePerRequestFilter skips -- the context has to be restorable there.
                        patSecurityContextRepository.saveContext(context, request, response);
                    } else {
                        request.setAttribute(org.ntrloc.graph.runtime.error.ErrorResponses.REASON, "Invalid or expired personal access token");
                        response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
                        return;
                    }
                }
                chain.doFilter(request, response);
            }
        };
    }

    /** The CSRF token in a cookie the UIs read, named for this system so another on the same host keeps its own. */
    private static CookieCsrfTokenRepository csrfTokens(SystemIdentity identity) {
        CookieCsrfTokenRepository tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookieName(identity.csrfCookieName());
        return tokens;
    }
}
