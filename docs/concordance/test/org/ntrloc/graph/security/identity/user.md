# org.ntrloc.graph.security.identity.user (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## UserAdminControllerIntegrationTest

### `UserAdminControllerIntegrationTest`

Covers UserAdminController's user CRUD and personal-access-token endpoints. Reuses
AuthorizationTestDataInitializer's standing fixture (root=admin, alice=non-admin) for
admin-check tests -- see AccessAdminControllerIntegrationTest's own comment on why that's safe
to read without risking cross-test contamination. Every created user/token below gets a
UUID-suffixed email, so nothing here collides with that fixture or with other test methods
sharing the same singleton Postgres container (see AbstractIntegrationTest's own comment).

## UserStoreIntegrationTest

### `UserStoreIntegrationTest`

Covers UserStore's admin-facing listing/update/delete methods -- the ones
AuthorizationTestDataInitializer/AccessAdminControllerIntegrationTest's fixture setup never
exercises, since that only ever creates users/groups and reads them back, never lists, updates,
or deletes. security_user/security_user_group are shared tables, so every test here gives its own
rows a UUID-suffixed name/email and filters on that, never a shared literal.
