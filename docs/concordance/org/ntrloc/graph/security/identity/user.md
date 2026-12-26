# org.ntrloc.graph.security.identity.user

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## UserAccessCache

### `UserAccessCache`

Who each user is now, for every request (docs/ntrloc-drafts-plan.md step 2.3): name, email, effective
groups and admin flag, or that they no longer exist. The principal resolver refreshes a signed-in
principal from here, so a change to someone's groups, admin flag or existence applies on their next
request rather than at their next sign-in -- at the cost of a map lookup, never a query per request.

Filled per user as they're asked for. Any committed change to users, groups or memberships clears it on
this node and, through a cluster topic, on the others (UserStore and UserGroupStore call changed()).

### `UserAccessCache#generation()`

References: docs/ntrloc-drafts-plan.md step 2.4

## UserService

### `UserService`

References: docs/ntrloc-system-model-notes.md §13.6, §13.2, docs/ntrloc-drafts-plan.md

## UserStore

### `UserStore#createUser(String, String, boolean)`

References: docs/ntrloc-system-model-notes.md §13.6
