# org.ntrloc.graph.security.enforcement

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## MethodSecurityConfig

### `MethodSecurityConfig`

Method-level principal enforcement is an invariant of each service, independent of the web
filter chain -- it also guards calls that never pass through an HTTP request (process scripts,
MCP tools), so it lives here rather than on SecurityConfig.

The servlet variant, not the reactive one: confirmed empirically (see
docs/ntrloc-principal-enforcement-plan.md, Part C) that @EnableReactiveMethodSecurity hard-fails
on any method that doesn't return a Publisher, which every method in scope here does not. This
app is also now fully on Spring MVC (see docs/webflux-to-mvc-migration-plan.md), so there is no
longer any tension between "which annotation matches the web stack" and "which annotation
actually works" the way there briefly was mid-migration.

## SecurityConfig

### `SecurityConfig#securityFilterChain(HttpSecurity, AuthenticationEntryPoint, SystemIdentity)`
At `.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()`

An error response from any filter below (e.g. patFilter()'s
sendError(401) on an invalid bearer token) triggers the /error
forward, which is a second, internal dispatch back through this same
chain -- without this, that forward has no Authentication either, gets
denied too, and the AuthenticationEntryPoint below (a redirect to
/login) fires on it, turning the client's real response into a 302
instead of the original 401. Found empirically: three PAT rejection
tests returned 302 instead of the expected 4xx until this was added.

### `SecurityConfig#securityFilterChain(HttpSecurity, AuthenticationEntryPoint, SystemIdentity)`
At `.requestMatchers("/admin/**", "/api/admin/**").access((authentication, _) ->`

The admin UI, and the admin API behind it: schema changes, processes,
decisions, access, security settings. Admin comes only from
security_user.is_admin, read off the principal like every controller's own
admin check -- never from granted authorities. Those checks stay, as a second
line; this one means an admin endpoint that forgets its own isn't left open.

### `SecurityConfig#securityFilterChain(HttpSecurity, AuthenticationEntryPoint, SystemIdentity)`
At `http.saml2Logout(logout -> logout`

The IdP's side of single logout, at SamlProviderService.SLO_PATH: its response to ntrloc's
LogoutRequest, and its own LogoutRequests when someone signs out elsewhere. Starting a
logout is logoutSuccessHandler()'s job, on POST /logout, so Spring's own
POST-only trigger is moved off /logout, where it would answer an IdP without single
logout with a bare 401.

### `SecurityConfig#securityFilterChain(HttpSecurity, AuthenticationEntryPoint, SystemIdentity)`
At `http.addFilterAt(patFilter(), BasicAuthenticationFilter.class);`

Bearer-token (PAT) auth is checked fresh on every request via the Authorization header,
no session involved — a different shape than form login, so it gets its own filter
rather than folding into compositeAuthenticationManager() (which is specifically for
the POST /login form submission). Unconditional, same as httpBasic() above: PATs are
always available once security is enabled, no setting to turn it off.

### `SecurityConfig#SESSION_WRITES`

"/login" is always open; an application's openPaths only add to it.
CSRF protection (2026-12-23): the browser UIs sign in with a session cookie, which any site can make
the browser send. The token is the XSRF-TOKEN cookie, readable by the UIs' own scripts, which send it back as the
X-XSRF-TOKEN header (or the _csrf field of a form, such as sign-in and sign-out). Unmasked, so the same value
serves both. A request carrying its own credentials in the Authorization header (a personal access token, basic
auth) has no ambient session to forge, and another site can't add that header, so it's not asked for one.

### `SecurityConfig#logoutSuccessHandler()`

Someone who signed in through an external provider is signed out of it too, so its session
can't sign them straight back in on their next "Sign In with ...": an OIDC provider through
RP-initiated logout, a SAML IdP through a signed LogoutRequest (single logout), each returning
the browser to the login page. Everyone else -- and a provider with no logout endpoint -- goes
straight to the login page. Handles GET and POST /logout alike.
