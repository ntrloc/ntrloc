# ntrloc-admin-ui/src/views/security

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## SignInProvidersCard.jsx

### `SignInProvidersCard.jsx#SignInProvidersCard`

One kind of sign-in provider (OIDC, SAML): a list, and a form for adding or editing one at a
time. vm is a useSignInProvidersViewModel. fields are the editable ones ({ key, name,
placeholder, hint, secret }); registered are the read-only values to register at the provider
({ name, valueOf(provider), hint }), which the server reports once the provider is saved.
sourceColumn is the list's column saying where the provider is ({ name, valueOf }). ExtraView, if
given, is a component rendering more of the form for a saved provider, given { provider, vm }.
