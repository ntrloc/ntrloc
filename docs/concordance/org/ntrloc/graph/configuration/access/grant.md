# org.ntrloc.graph.configuration.access.grant

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## ChangesetGrantsAdminController

### `ChangesetGrantsAdminController`

References: docs/ntrloc-roles-plan.md A.4

## CompiledGrant

### `CompiledGrant`

References: docs/ntrloc-roles-plan.md A.3

## GrantStore

### `GrantStore`

References: docs/ntrloc-roles-plan.md A.3

### `GrantStore#replaceRoleGrants(UUID, List)`

References: docs/ntrloc-roles-plan.md A.3

## GrantStoreWriter

### `GrantStoreWriter`

References: docs/ntrloc-roles-plan.md A.3

## GrantsAdminController

### `GrantsAdminController`

References: docs/ntrloc-roles-plan.md A.4

## GrantsApi

### `GrantsApi`

References: docs/ntrloc-roles-plan.md A.4

## GrantsView

### `GrantsView`

An in-memory view of every grant definition -- schema-sized, admin-curated, rarely changing -- never
item categories (data-sized; those stay a real query). Immutable: one for live (GrantStore) and one per
draft (DraftGrantStore, from live's rows with the draft's overrides), each replaced whole on change. See docs/ntrloc-acl-design-notes.md "Caching grant definitions, not
item-category assignments".

Indexed by grantee (user or group), never by resolved principal: a principal's effective set is a
lookup-time union over their own key and each of their groups' keys -- a few hashmap lookups, no I/O.
So group-membership changes need no rebuild, and a grant change on one group never touches its members.

## Permission

### `Permission`

References: docs/ntrloc-system-model-notes.md §7.2.1

## UserGrantsView

### `UserGrantsView`

One user's effective grants -- their own and their groups' -- taken from a GrantsView (live's, or a
draft's) once per request and asked every permission question that request has. The may* methods
are the rules; the sets and maps are there too because projections push some of them into SQL (the
item:read semi-join) or apply them in bulk to a page of items. See docs/ntrloc-acl-design-notes.md
"Request-scoped permission context".

Categories apply to items only, so each category-scoped question takes the categories on the item concerned
(for a link, its source item) as a lookup, made only when the answer depends on them: never for an
admin. An admin's view allows everything and its sets are empty: check isAdmin() before reading them.
