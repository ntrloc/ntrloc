# org.ntrloc.graph.security.identity.principal (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## OnBehalfOfIntegrationTest

### `OnBehalfOfIntegrationTest`

An admin's request with an On-Behalf-Of header runs as the user it names: their schema, their
projections, their mutations -- each recorded as theirs (created_by), impersonated by the admin
(impersonated_by, set only then). Real users, real tokens, real roles. The fixture users come from
AuthorizationTestDataInitializer: alice sees AclTestPublicDoc, carol sees AclTestConfidentialDoc,
root is an admin.

## PrincipalFreshnessIntegrationTest

### `PrincipalFreshnessIntegrationTest`

References: docs/ntrloc-drafts-plan.md step 2.3
