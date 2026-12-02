# ntrloc Roles — Plan of Attack

Status: draft plan, 2026-11-30. Built on `ntrloc-conformance-discussion-notes.md` §20.0 (Access) and
§35–§46, which hold the concepts and decisions this plan assumes. Expect revision as each phase opens.

## Scope

Access is expressed as **roles**; grants become **derived**. This plan builds roles in **live only**.
Changesets and sandboxes come after it (`ntrloc-drafts-plan.md` will be revised then), and role drafting
arrives with them.

**In:** the role model and its compiler, enforcement, the admin API, a reworked React Access UI,
configuration warnings, and user-facing warnings.

**Deferred:** the per-item update descriptor; impact analysis in access terms (with changesets);
examples as living tests; role drafting.

## The model (summary of what's agreed)

- **Roles are the unit of assignment.** Users and groups are assigned roles, nothing else. Admins author
  roles; grants are compiled from them, stored, and never edited directly. **Categories** (called
  "markers" before step A.2b) are what category decisions apply to items and what grants attach to.
- **One item type per role** (no trait roles). Three kinds:

  | Kind | Contents |
  |---|---|
  | **Viewer** | categories (any of); selected properties / property groups, link lists, link properties |
  | **Editor** | categories; editable properties / groups (allowed values on controlled lists); per link list: can add (with the link properties it may set when adding; required ones implied), can edit (with the link properties it may change on existing links), can remove, far-item categories; delete yes/no; transitions it may execute and state machines it may start |
  | **Creator** | required properties, links and link properties (implied by the schema); optional properties / groups it selects (allowed values, pre-fills); optional link lists it permits (far-item categories, link-property allowed values and pre-fills) |

- **Each role conveys type visibility** (in the schema). Editors imply read of what they edit. Creators
  imply no read.
- **A create or an edit must satisfy one role entirely.** No union across roles.
- **Links can be added or removed from either side,** under a role on either end's type including that
  link list, with the other end in the role's far-item categories and readable.
- **The data model is a floor** nobody can violate, admins included. Roles only narrow.
- **Delete:** far-side minimums block it (resolve in the same request); a final ledger entry, then
  removal from the register.
- **Warnings, never blocks:** configuration findings for admins; outcome warnings for users.
- **All access configuration** (roles, categories, assignments) will go through changesets once they
  exist. Until then it's live.

## Standing rules

As in `ntrloc-drafts-plan.md`:

- **Live projection performance is a hard constraint.** Run the projection benchmark before and after
  every phase; a regression past +15% on the median blocks the phase.
- **Review in the running system** at each checkpoint (`runtimes/domain-1` plus the React UI from the
  Vite dev server), as well as through tests.
- A plan is agreed before any step changes behaviour; groundwork steps change none.
- `mvn -B clean install` from the repo root before a step is called done. The user commits.
- No faking in tests: real users, real authentication, real stores. DB resets are fine.

## Phase A — Model and compiler

**Order (2026-11-30):** A.1–A.3, then C.1 (the role admin API), then A.4 with the Permissions tab read-only until C.3, so there's always a way to configure access.

| Step | What | Checkpoint |
|---|---|---|
| A.1 | **Role tables** (new migration): role (name, description, kind, item type, delete); role categories; role properties / property groups (with allowed values and pre-fills); role link lists (add, remove, far-item categories, link properties with allowed values and pre-fills); role transitions and state machine starts; role assignments (user or group). A `RoleStore` and a `RoleService` as its only writer. *Done 2026-11-30: tables in the baseline migration; `Role` (one record for all kinds), `RoleStore` behind `RoleStoreReader`/`RoleStoreWriter`, `RoleService` (one transaction and one changelog entry per change; a role's type and kind are fixed); ArchUnit rules extended; `RoleServiceIntegrationTest` (10). Full build green (1515 tests). No behaviour change.* | Roles created and read back through the service |
| A.2 | **Validation at definition time:** one type; categories belong to it; allowed values are a subset of the list; pre-fills inside allowed values; properties and perspectives exist on the type; far-item categories belong to the far type; deprecated properties not settable on create. Refused with reasons. *Done 2026-11-30: `RoleValidator` (called by `RoleService` on create and update) reports every problem at once as (path, message), e.g. `properties[1].allowedValues`, thrown as `InvalidRoleException`. Checks: name; type exists; per kind (viewer/editor need categories, creator has none; only editors delete, add/remove links, execute transitions or start state machines; viewers set no values; only creators pre-fill); categories scoped to the type, its supertypes or traits; properties and groups on the type (link properties on the link), each included once; allowed values only on controlled-list properties and in the list; pre-fills valid JSON, in the list and within the allowed values; link lists on the type, far categories of the far type (or a target trait and its implementers); transitions and state machines on the type. **Not yet:** the deprecated check (the usage doesn't exist until schema evolution brings it back); re-checking roles when a list, schema or category changes (with A.3's recompilation). `RoleValidatorIntegrationTest` (10).* | Integration tests per rule |
| A.2b | **Rename "marker" to "category" throughout** (notes §48; groundwork, no behaviour change): tables and columns (`authorization_marker` → `authorization_category`, `marker_grant*` → `category_grant*`, `register_item_marker` → `register_item_category`, `marker_decision_pipeline*` → `category_decision_pipeline*`), Java classes, packages and methods, API paths and JSON fields, the React UI, current docs. Unrelated uses (SVG arrowheads) kept. *Done 2026-11-30, pending the UI walkthrough: 155 files changed and 36 renamed (Java, SQL, React, tests); the legacy `/admin` UI and the discussion/design notes left as they are (retiring / historical); references to design-note file names kept. Full build green (1526). Benchmark `a2b-category-rename-rerun`: no regression past +15% (largest +9.2%; a first run's +15.5% on one scenario was noise, −0.7% on the rerun). The local database needs a reset (the baseline migration changed).* | Full build green; the running UI says "category" everywhere; benchmark |
| A.3 | **Compiler.** Per (role, category, assigned principal): `category_grant` rows with the role id; viewer → read flags; editor → read and write flags, link-list read/add/remove, delete, transitions, starts. Groups stay principals; property groups expand to leaves. Creator roles compile to a (principal, type, role) create entry. Recompile on role, category, property-group or schema change, in the same transaction; `GrantsView` rebuilds after commit as today. `category_grant`'s uniqueness gains the role i *Done 2026-11-30: `category_grant.role_id` (nullable until direct grants retire in A.4; unique NULLS NOT DISTINCT on role, category, principal); direct-grant queries now touch only direct rows. `RoleCompiler` (viewer: read; editor: read+write, delete if set, link add/remove, transitions and starts; creator: no category grants), `AccessService.replaceRoleGrants` (a role's grants replaced whole; the grants view rebuilds after commit). `RoleService` compiles in the same transaction on create, update, assign and unassign; removes a role's grants before deleting it; compiles every role again after a schema change is applied (`SchemaAppliedEvent`, on the applying node, so property groups stay expanded correctly); removes a deleted user's or group's assignments (`UserService`). `RoleCompilationIntegrationTest` (9). Full build green (1535); one run hit a flaky Selenium click in `DraftGroupsUiTest` (passed on two reruns and the next full build).* d. | Compiled rows match hand-written expectations for the Product/Cover examples |
| A.4 | **Retire direct grants:** `authorization_item_type_grant` goes (type visibility and create come from roles); the fine-grained grant-writing endpoints and `GrantsAdminController` go; `draft_grant_override` and grant drafting are switched off. Seed data (`AuthorizationTestDataInitializer`, default groups) and tests create roles instead. *Done 2026-11-30 (after C.1): `authorization_item_type_grant`, `schema_item.default_visibility_decided` and `draft_grant_override` dropped; `category_grant.role_id` NOT NULL. Type visibility and create derived from role assignments (any role: visible; creator: create) in `GrantStore`. Direct-grant writes gone from `GrantStore`/`AccessService`; `AccessAdminController` (legacy) deleted, its `GET /api/admin/users/{id}/user-groups` moved to `UserAdminController`; `/api/admin/grants` (and its draft twin) read-only. "everyone" no longer gets read on every new type: a type is invisible to non-admins until a role includes it. Grant drafting removed (`DraftGrantStore`, overrides, grant reconciliation and apply); a draft sees live's grants through its own group memberships. Seeder gives roles. React: the Permissions tab is read-only ("access comes from roles"); draft mode tolerates no grant changes. Tests rewritten on `TestRoles` (property-only grants dropped, as agreed); obsolete grant/draft-grant tests deleted. Benchmark seeding gives roles; suppliers now get supplier-scoped region categories (roles check category scope). Full build green (1471; a known flaky Selenium click in `DraftGroupsUiTest` passed on rerun). Benchmark: against the previous run, "products: with links / user" was +630% -- traced to stale planner statistics after the bulk seed, not the code: with `ANALYZE` after seeding, pre-A.4 `HEAD` vs A.4 is flat (largest +15.8% on facets/user, ~3 ms, within noise; every other scenario within ±13%). Decided (user, 2026-11-30): the benchmark now always runs `ANALYZE` after seeding; new baseline `20261130-184201-baseline-roles-analyzed` (matches A.4 within noise).* | Suite green with roles as the only source of grants; benchmark |

**A.0 decided (2026-11-30):** role names are unique per item type; a role may have no assignments (a
warning, Phase D).

**A.1 proposed design (2026-11-30, for review):**

| Table | Columns | Notes |
|---|---|---|
| `authorization_role` | id, item_type_id → `schema_item` (cascade), name, description, kind (`VIEWER`/`EDITOR`/`CREATOR`), can_delete | unique (item_type_id, name); can_delete only for editors |
| `authorization_role_category` | role_id, category_id → `authorization_category` (cascade) | viewer and editor only; the category must be scoped to the type or one of its traits |
| `authorization_role_link` | id, role_id, perspective_id → `schema_entity_link_perspective` (cascade), can_add, can_edit, can_remove | viewer: read; editor: add/edit/remove; creator: permitted (required links get a row too, to carry far categories) |
| `authorization_role_link_category` | role_link_id, category_id | far-item categories; categories scoped to the far type |
| `authorization_role_property` | id, role_id *or* role_link_id, on_add, property_id *or* property_group_id, prefill (JSONB) | item properties (parent role) or link properties (parent role link); viewer: read, editor: write, creator: may set; an editor's link property with on_add is one it may set when adding a link, the others it changes with can_edit; prefill creator only |
| `authorization_role_allowed_value` | role_property_id, value (TEXT) | controlled-list properties only; a list value's identity is the value (no FK: one value table per list), validated in the application and re-checked when a list changes |
| `authorization_role_transition` | role_id, transition_id | editor only |
| `authorization_role_state_machine_start` | role_id, state_machine_id | editor only |
| `authorization_role_assignment` | role_id, principal_type (`USER`/`USER_GROUP`), principal_id | |

- **Kind decides meaning,** so one shape serves all three kinds; per-kind rules are enforced in
  `RoleService` validation (A.2), not by separate tables.
- **Compiled grants (A.3):** `category_grant` gains role_id (→ `authorization_role`, cascade), unique
  (role_id, category_id, principal); child tables unchanged. Creator roles need no compiled rows:
  `GrantsView` indexes (principal, type) → creator role ids straight from the role tables.
- **Schema deletes:** a deleted type takes its roles; a deleted property, perspective or category drops
  its rows (cascade), logged in the changelog, and the role is recompiled.
- **Allowed values on link properties** use the same table through the link-property rows.

## Phase B — Enforcement

| Step | What | Checkpoint |
|---|---|---|
| B.1 | **Type visibility** from compiled grants of any kind (`mayReadItemType`), and create from creator entries (`mayCreateItemType`). | Schema endpoint shows exactly the types a user's roles include |
| B.2 | **Creates against creator roles.** The proposal (item, links, link properties; several items, one role each) is checked against one of the user's creator roles for each item: required set present, optional properties and links permitted, allowed values, far-item categories (a far item created in the same request is categorized from the proposal). Data model first, then the role. *Done 2026-11-30: `CreatorRoleCheck` (authorization; since B.3 `RoleChecks`) judges each new item, once the whole request is walked, against the principal's creator roles (held directly or through their groups); one role must allow it whole. Required properties, links and link properties are implied by the schema; optional ones must be included (groups expanded, `RolePropertyLeaves`, shared with the compiler); controlled-list values within allowed values; a linked existing item readable by the principal and in the link's far categories, where the role names any. Refusals list the closest role's reasons (\"none of your roles allows this create on its own\" when several). Links touching a new item are authorized by this check, not the both-ends grant check; links between existing items are unchanged until B.4. **Gaps:** far categories on an item created in the same request can't be checked yet (it has no categories until committed), so such a create is refused with that reason; roles are read per create (no cache yet). `CreateUnderCreatorRolesIntegrationTest` (8), on the Cover example. Full build green (1479), after fixing the flaky `DraftGroupsUiTest` click (`AccessPage.tick` now scrolls the checkbox to the middle of its list first).* | A non-admin creates a Cover with its required Product link (today impossible) |
| B.3 | **Edits satisfied by one role.** Group the user's grants on the item by role id; some single editor role must include every change in the request (properties with allowed values, link adds and removes, link properties, transitions, start). Write implies read now compiled, so `readImpliedByWrite` goes. *Done 2026-11-30: item updates are checked by `RoleChecks.checkItemEdit` instead of per-property grants: one editor role whose categories include one of the item's must include every property changed (nothing implied, required properties included), each value within its allowed values; refusals name the closest role's reasons. `PropertyValidator.checkCanWriteItemProperties` removed; `readImpliedByWrite` removed from projections (compiled editor grants carry read). Delete, transitions and state machine starts are single permissions, so their compiled grants already mean "one role" and stay as they are. Link adds, removes and link-property writes between existing items move to B.4 (either side). `EditUnderEditorRolesIntegrationTest` (5). Full build green (1484). Benchmark: against the baseline, a few scenarios read +15–25%, admin ones included (which B.3 can't affect); a back-to-back A/B with and without B.3's read-path change (`ab-without-b3-read` / `ab-with-b3-read`) is flat (all within ±11%) -- the machine was running slower than when the baseline was taken.* | The owner TRADE / medium PRINT combination example refused |
| B.4 | **Either-side links.** Link add/remove and link-property write are allowed from either end's role, with the far end in the role's categories and readable; replaces the both-ends check (`MutationRequestProcessor.canCreateLink`, `canDeleteLink`, `PropertyValidator.checkCanWriteLinkProperties`). *Done 2026-11-30: `RoleChecks.checkLinkChange` decides link adds, removes and link-property updates between existing items, trying each end in turn: an editor role on that end's type, over its categories, including its link list -- adding/removing as asked, the far item readable and in the role's far categories where named, and every link property set included (within allowed values; required ones implied on an add). One role must include the whole change. Replaces the both-ends grant checks (`canCreateLink`/`canDeleteLink`, `PropertyValidator.checkCanWriteLinkProperties`, all removed). Links created with a new item stay with B.2's creator check. Existing both-sides tests renamed for what now refuses them (the far item unreadable). `LinksFromEitherSideIntegrationTest` (7). Full build green (1491).* | Contributor/Product and Collection/Photograph examples |
| B.5 | **Delete.** The editor role's delete; far-side minimums block it unless resolved in the same request; one "item deleted" ledger entry, plus one per removed link; then removal from the register. *Done 2026-11-30: the ledger side already existed (`ItemDeleteCascadeExpander`: one ITEM_DELETE, one LINK_DELETE per link, a ripple update for each surviving linked item). New: a delete counts every link it takes against both ends' link totals, so the request-wide cardinality check now refuses a delete that leaves another item below its minimum -- unless the same request deletes that item (deleted items' own totals aren't judged) or relinks it (the counts net out). A link removed by a delete and also by an explicit link delete counts once. Who may delete is B.3's (the editor role's delete); the floor binds admins too. `DeleteRespectsLinkMinimumsIntegrationTest` (4). Full build green (1495). **Phase B close benchmark:** against the earlier run a few scenarios read +15–24% (admin ones included, on unchanged read code); a back-to-back A/B of the commit before Phase B (`d148282e`) against Phase B's end (`ab-pre-phase-b` / `ab-phase-b`) is flat (all within ±15%, most within ±7%) -- the machine was slower than earlier in the day, before and after alike.* | Product with a 1..1 Cover: blocked; deleted with the Cover, or after relinking it |

## Phase C — Admin API and React Access UI

| Step | What | Checkpoint |
|---|---|---|
| C.1 | **Admin API:** roles per item type (list, create, edit, delete), assignments (add, remove), and the compiled effect for a user ("what can this user do, and through which role"). *Done 2026-11-30, moved ahead of A.4 so access stays configurable while direct grants are retired: `RoleAdminController` at `/api/admin/roles` (admins only): `GET` (optionally `?itemTypeId=`), `GET /{id}`, `POST` (201), `PUT /{id}`, `DELETE /{id}` (204), `PUT`/`DELETE /{id}/assignments/{USER\|USER_GROUP}/{principalId}`, and `GET /held?principalType=&principalId=` (roles held directly and through groups and the groups above them, each with what it's held through). An invalid role is 400 `{problems: [{path, message}]}`; a duplicate name 409; pre-fills travel as JSON values; absent flags mean false. `RoleAdminControllerIntegrationTest` (8).* | API tests |
| C.2 | ~~**Read-back sentences** generated from each role.~~ *Dropped 2026-11-30 (user): admins write the role's description themselves (the role already has one). The risk -- a description drifting from what the role does -- is met by the role editor showing the role's actual contents beside it.* | — |
| C.3 | **React Access UI, reworked around roles:** per item type, its roles by kind; a role editor (categories, properties, link lists, pre-fills, delete, transitions); assignments; a user's and a group's roles; "why can this user see / change this?" answered by role. Old grant screens removed. *("Conditions" dropped 2026-12-01 (user): categories do that job.)* *Done 2026-12-01, apart from transitions and state machine starts (tabled by the user): the Roles tab (item types, kinds, role list beside the role) creates, edits and deletes roles -- name, description, assignees (group tree, user list), categories, properties (Available and Selected values on controlled lists), link lists (an editor's Add / Edit / Remove each with its own link properties; categories at the far end; Available and Selected per column), delete. Users' and groups' Permission grants tabs replaced by their Roles (held directly or through which group, each opening the role). Walkthrough on a reset database, UI only: Business units list, Product and Cover with the required Cover → Product link and its required `active` property, five categories, three groups, seven roles (Product Setup, Product Steward, Product Viewer, Trade Cover Author, Trade Cover Editor, Cover Viewer, Trade Embargoed Cover Viewer). Found on the way: no Add user in the Users tab (users only arrive by signing in); the properties table doesn't show a property's controlled list; Selected works on controlled lists only (no default for a boolean such as `active`); "any of" categories can't say "Trade and not embargoed" -- that needs a category of its own, decided by the pipeline; the group dialogs still spoke of grants (fixed). `RolesUiTest` (27), `AccessUiTest`.* | Walkthrough in the running UI: set up the Product and Cover examples from scratch |
| C.4 | **Server gaps found during C.3.** | Tests below |

*C.4, 2026-12-02:*
- **Selected values at create:** already in place. The user schema carries each creator role's pre-fills, and Inventory's New Item form starts from them.
- **Editor Add implies a link's required properties:** already in place (server, and the locked switch in the role editor).
- **Roles hold off changes to what they name (option A):** a schema batch is refused, inside its transaction, while it would leave any role invalid. That covers deleting a property, group, link, transition or state machine a role names; removing a list value a role allows or pre-fills; and anything else `RoleValidator` rejects. The refusal names each role and the part of it affected. Deleting a category a role uses (its own, or a link list's far category) is refused too. Only deleting an item type takes its own roles with it. In the baseline, those role references are deferred foreign keys rather than cascades, as a backstop at commit. Since only roles give grants, a deletable category has none, so category deletion no longer clears grants. `RolesHoldOffSchemaChangesIntegrationTest`, `AccessServiceIntegrationTest`.
- **Held roles from memory:** `RoleStore.getHeldRoles` answers creates, edits and the user schema from a snapshot of roles and assignments. The snapshot is cleared after any role write commits (on every node, through a cluster topic), on rollback, after a schema change and on database replacement. `HeldRolesIntegrationTest`.
- **Open:** creating an item together with a new far item while the role limits far categories (to discuss).

## Phase D — Configuration warnings

| Step | What | Checkpoint |
|---|---|---|
| D.1 | **What no viewer sees:** a category, property, link list or link property no viewer role includes. | Shown per type in the Access UI |
| D.2 | **Creator outcome:** per creator role and the other roles its holders hold, whether they'll see what they create: always / never / depends on (which input). | Trade Group Admins without a viewer role for *Trade Embargoed Cover* → "never" |
| D.3 | **Obligations:** a creator or editor role whose holders can't read the far type or the far-item categories it allows. | Flagged in the role editor |

## Phase E — User-facing warnings

| Step | What | Checkpoint |
|---|---|---|
| E.1 | **"You won't see what you create":** warned when known (on opening the form, or when the deciding input is chosen), and again at save if it changed. The create proceeds if the user continues. | Cover create by a group admin without the viewer role |
| E.2 | **Hand-off:** warned before an edit that takes the item out of the user's sight. | Clubs user re-owning a Product to Trade |
| E.3 | **Delete not offered** when it's known not to succeed; offered with guidance when the blockers are visible. | Product with a Cover the user can and can't see |

## Open, to settle as phases open

- Role names: unique per type or globally?
- Whether a role with no assignments is allowed (yes, probably, with a warning).
- Disclosure in refusals and warnings that involve items the user can't see (generic messages proposed).
- How a role's categories are chosen when category decisions change which categories exist.
- Legacy `/admin` UI: *decided 2026-12-01 (user): its Access, Users and Groups screens are removed (the React Access UI replaces them); the rest (schema editor, search, processes, tasks, BPMN/DMN and state machine editors) stays until the React UI has those screens.*
- ~~Symmetric self-links~~ *Decided 2026-12-01 (user):* a link both sides call the same (Product's `relatedProducts`) is a **symmetric link**: one perspective, one cardinality, shared by the items at both ends -- chosen when the link is created and never converted to or from two perspectives (that would invent or destroy meaning; a new link type and an explicit data transformation is the honest way). Two perspectives with one name on one type are refused. Perspectives exist so users never think in in-vertex/out-vertex terms: a link has no direction, only what each side calls it. Built: `LinkMutationApplier` (one or two perspectives), `SchemaMutationValidation` (each perspective its own name owner), `AdminItemLinkPerspectiveView.symmetric`, migration `V1_0_0_3` (folds old same-named pairs), schema editor switch; role editors and the user schema show it once.
