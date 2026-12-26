# org.ntrloc.graph.security.identity.signin

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## ExternalUserProvisioner

### `ExternalUserProvisioner`

Creates the ntrloc account for someone an external identity provider has authenticated but who
has never logged in before, if graph.security.identity.auto-provision.enabled is on. The account has no
local credentials (the person can only log in through that provider until an admin gives it
some), joins the default user group, and is never an admin -- admin is only ever granted from
within ntrloc, by another admin. Its profile is set once, here; later logins don't re-sync it.

## LocalAuthenticationProvider

### `LocalAuthenticationProvider`

Local (email + password) login. Authenticates with the user's NtrlocPrincipal itself as the
Authentication's principal, like a PAT does. Every failure -- unknown email, no local
credentials, inactive account, wrong password -- is the same BadCredentialsException, and an
unknown email still pays for one hash comparison, so neither the message nor the timing reveals
which emails have accounts.

Deliberately not a Spring bean: Spring Security would put a lone AuthenticationProvider bean into
its global fallback AuthenticationManager, where it would accept local logins even with
graph.security.identity.local.enabled off. SecurityConfig constructs it only when local login is enabled.

## NtrlocLdapAuthenticationProvider

### `NtrlocLdapAuthenticationProvider`

LDAP login: the directory checks the password (search for the user, then bind as them), and the
entry's email attribute decides which ntrloc account this is. An email with no ntrloc account is
provisioned or rejected, per graph.security.identity.auto-provision.enabled. Nothing else from the
directory -- groups in particular -- affects what the user can do in ntrloc.

Always registered; the directory itself comes from LdapConfigurationService on each login, so an
admin's change applies to the next one. With LDAP disabled this abstains, and when the directory
can't be reached it fails with an exception the AuthenticationManager moves past -- either way,
local login still gets its turn, so a bad LDAP configuration can't lock admins out.

## NtrlocOidcUserService

### `NtrlocOidcUserService`

OIDC login: Spring's own OidcUserService validates the ID token and loads the claims; the
provider's *verified* email then decides which ntrloc account this is. An unverified email is
never trusted -- otherwise anyone at a provider that lets users set their own email could sign
in as an existing ntrloc user. An email with no ntrloc account is provisioned or rejected, per
graph.security.identity.auto-provision.enabled. Nothing else from the provider affects what the user can
do in ntrloc.

## NtrlocSamlResponseConverter

### `NtrlocSamlResponseConverter`

SAML login: Spring's OpenSaml5AuthenticationProvider has already verified the IdP's signed
response; the email it asserts -- the provider's email attribute, or the NameID -- then decides
which ntrloc account this is. SAML has no equivalent of OIDC's email_verified, so the IdP is
trusted as an admin configured it, like an LDAP directory. An email with no ntrloc account is
provisioned or rejected, per graph.security.identity.auto-provision.enabled. Nothing else from the IdP
affects what the user can do in ntrloc.

## OidcProviderService

### `OidcProviderService`

The OpenID Connect providers people can sign in with, stored in the database and edited by admins
(OidcProviderController), so a change applies without a restart. Also the ClientRegistrationRepository
Spring's OAuth login asks for a provider's endpoints, built from the issuer's discovery document.
Confidential clients only: the client secret is required, kept as a secret (SecretStore), and
never returned.

## SamlProviderService

### `SamlProviderService`

The SAML identity providers people can sign in with, stored in the database and edited by admins
(SamlProviderController), so a change applies without a restart. Also the
RelyingPartyRegistrationRepository Spring's SAML login asks for a provider's settings, built from
the IdP's metadata. Each provider gets its own key pair when it's created (SamlCertificates),
for signing and decryption: the private key kept as a secret (SecretStore) and never returned, the
certificate published in ntrloc's metadata.
