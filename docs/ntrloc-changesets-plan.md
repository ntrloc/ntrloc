# ntrloc Changesets and Sandboxes — Plan of Attack

Status: draft plan, 2026-12-02, for review. Built on `ntrloc-conformance-discussion-notes.md` §22 (changesets,
sandboxes, what a draft means) and §47 (order of work), and on what `ntrloc-drafts-plan.md` built. It replaces
that plan's later phases; the drafts plan stays as the record of Phases 0–2.

## Scope and order

§47's step 2: **changesets and sandboxes for access configuration**, before the schema-evolution core
(step 3) and schema changesets (step 4). Incrementally, one kind of configuration at a time (user,
2026-12-02):

1. **Roles and assignments** (this plan's first phases).
2. Categories and category decision pipelines.
3. Groups and memberships (moving over from today's drafts).
4. Sandboxes for all of the above.

## Decisions this plan rests on

From §22 (agreed 2026-11-17):

- **Changeset:** a draft set of changes, durable, shared by all admins, revisioned; inert until applied;
  applied all or nothing. Every configuration edit gathers into one. Rebasing is changeset rebasing.
- **Sandbox:** an isolated environment overlaying live, at `/api/sandbox/{id}/...`, with at most one
  changeset applied in it; what it writes stays in it. Neither concept needs the other.
- A save names the changeset revision it was made against; an older one is refused ("rebase first").
- The changeset indicator shows only while there are unapplied changesets.

Settled for this plan (user, 2026-12-02):

- **A changeset holds overrides**, each with the live base it was made against, as group drafts do today
  (not a list of operations). It reads as "what this changeset changes", and conflicts are per element.
- **Roles and assignments first**, then the rest one kind at a time.
- **Roles go through changesets from the start of Phase 1.** Once it lands, the Roles screen no longer
  saves to live directly; a role change reaches live only by applying a changeset. This is the starting
  point for manual testing and feedback.
- **Services and stores** (`ntrloc-architecture-rationalization.md` §2) for everything here and in the
  schema-evolution work after it: controller → service → store; a store is CRUD on its own tables, with
  separate reader and writer interfaces; each store has one writing service; a service exists when it adds
  logic; reads never depend on writes. Plus, from the drafts work: **live never depends on, waits on or
  consults a changeset or sandbox** (enforced by ArchUnit), and a changeset's reads float on live.

## Standing rules

As in `ntrloc-drafts-plan.md`: a plan agreed before a step changes behaviour; `mvn -B clean install` from the
repo root before a step is done, the user commits; no faking in tests; review in the running system at each
checkpoint; the projection benchmark before and after any step that touches the read path.

## Phase 0 — Split today's drafts (groundwork, no behaviour change)

A draft today is both things at once: the changes it holds (groups, memberships; its changelog, notices,
reconciliation, apply) and an environment (participants, `DraftScope`, `/api/drafts/{id}/projection` and
`/schema`, "draft mode"). Roles should arrive in a changeset, not in a draft.

**Proposed:** split by renaming, before roles arrive, so the machinery that's built (bases, reconciliation,
notices, apply) is the changeset's from the start, not duplicated next to it.

| Step | What | Checkpoint |
|---|---|---|
| 0.1 | **Packages and rules.** `changeset` (what a draft holds: its record, group and membership changes, its changelog, notices, reconciliation, apply) and `sandbox` (the environment: participants, scope, sandbox-qualified controllers). ArchUnit: live depends on neither; the existing draft isolation rules (no listeners, topics through one class) carry over to both. | Rules in the build, shown failing on a deliberate violation | *Done 2026-12-02: `org.ntrloc.graph.changeset` and `org.ntrloc.graph.sandbox` replace `draft`. ArchUnit: live depends on neither; a changeset never depends on a sandbox; cluster topics only through `ChangesetTopics` (`changeset.`); no listeners in either; single writers `ChangesetService` (`ChangesetStoreWriter`), `ChangesetAccessService` (notices), `ChangesetUserService` (groups), `SandboxService` (`SandboxStoreWriter`).*
| 0.2 | **Changeset registry** from the draft registry: `changeset` table (name, status open / applied / discarded, created by and when, changelog start position, **revision**); `ChangesetStore` (reader/writer) written only by `ChangesetService`. API `/api/changesets` (list, create, get, rename, discard, apply, changes, reconcile, acknowledge), admins only. Every changeset write bumps the revision; writes carry the revision they were made against and get 409 when it has moved. | Today's group-draft integration tests, renamed, pass unchanged in meaning | *Done 2026-12-02 (migration V1_0_0_2): `changeset` (was `draft`, plus `revision`) and its `changeset_*` tables. `ChangesetService` is the registry (start, list, open, close) and `holdForChange`, which every edit takes first: it locks the changeset and moves its revision on (replacing each store's own `holdOpen`). Apply and discard moved to `ChangesetApplyService`, so the content services can call the registry without a cycle. The Access screens' reads and edits in a draft (groups, users, grants view) are the changeset's: `/api/changesets/{id}/admin/...`. Changesets are admins' only: a non-admin gets 404 under `/api/changesets/{id}` (was 403 on some endpoints), and lists none. The revision is returned and moves, but writes don't send it yet: checking it comes with Phase 1's editor.* |
| 0.3 | **Sandbox registry**: `sandbox` table (name, the changeset applied in it or none), participants move to it; `DraftScope` → `SandboxScope`; `/api/drafts/{id}/...` → `/api/sandbox/{id}/...`. A sandbox shows live plus its changeset. Today's drafts migrate as one changeset plus one sandbox each. | Same, through the sandbox paths | *Done 2026-12-02: `sandbox` and `sandbox_participant` (was `draft_participant`); `SandboxService`, `SandboxScope` (with the changeset it shows, or none), `/api/sandbox` (list, create with `changesetId`, get, participants) and `/api/sandbox/{id}/projection`, `/schema`, read through `SandboxAccessService` (the changeset's groups, or live's). A sandbox lasts while its changeset is open. Inviting is no longer written to the changeset's log (participants are the sandbox's). The UI's "draft" is a sandbox with its changeset (`{ id, name, changesetId }`): Access calls go to the changeset, Search and item reads to the sandbox, "New draft" makes both. Words unchanged until 0.4. Tests: changeset and sandbox integration tests (`SandboxIntegrationTest` 9, `SandboxPreviewIntegrationTest` 5, revision test); full build green (1617).* |
| 0.4 | **UI words and switches.** "Draft mode" → "sandbox mode"; the draft menu splits into a changeset menu (changes, review, reconcile, apply, discard) and the sandbox switch; the changeset indicator (count of unapplied changesets). Selenium page objects follow. | Selenium suite green; a walkthrough | *Done 2026-12-02: the header's switch is the sandbox switch ("Live" or a SANDBOX badge and name; Participants…, New sandbox, which starts a changeset of the same name with it); beside it in a sandbox, for admins, the changeset menu (a CHANGESET badge and name, its review mark; Review…, Apply changeset…, Discard changeset…); out of a sandbox, "N unapplied changeset(s)" while there are any. Wording throughout: what's held is the changeset's ("Changed in this changeset", "Keep changeset change", "Moved in both: changeset under …"), where you work is the sandbox ("You're in a sandbox: …"). Internal UI names (`useDraftMode`, `DraftModeSwitch`) are left for when the UI's model changes in Phase 1.* |

**Decided (user, 2026-12-02): split first.** (The alternative, building changesets fresh for roles and
converting groups later, would have meant two registries, reconcilers and notice lists in the meantime.)

## Phase 1 — Roles and assignments in changesets, applied to live

| Step | What | Checkpoint |
|---|---|---|
| 1.1 | **Overrides.** `changeset_role` (per role: the whole role as the changeset has it, or deleted; created roles get their real id at creation and keep it on apply; the live changelog position it was based on) and `changeset_role_assignment` (per role and principal: added or removed, with its base). `ChangesetRoleStore` (reader/writer), written only by `ChangesetRoleService`, which validates with `RoleValidator` against the live schema and logs to the changeset's changelog. | Integration tests per kind of change | *Done 2026-12-02 (migration V1_0_0_3): `changeset_role` (whole role as JSON, or deleted; `created`; `base_position`) and `changeset_role_assignment` (assigned, live's value when set). `ChangesetRoleStore` (reader/writer), written only by `ChangesetRoleService`, which validates with `RoleValidator` plus the name rule, holds the changeset first (`holdForChange`) and logs each change. A role made in the changeset gets its id at once and keeps it (`RoleStore.createRole` now takes a given id). Assigning back to live's value drops the override.* |
| 1.2 | **The changeset's roles** (read model): live's roles and assignments with the changeset's overrides applied, cached per changeset and rebuilt when either side changes. Admin API under `/api/changesets/{id}/roles...`, the same shapes as `/api/admin/roles`; `GET /api/admin/roles` stays live. Role warnings (D.1–D.3) answer for the changeset's roles too. | The Roles screen's reads, pointed at a changeset, show its changes | *Done 2026-12-02: `ChangesetRoles` (computed per read, not cached yet); `/api/changesets/{id}/roles` with list, get, create, replace, delete, assignments, `warnings`, `unseen` (shapes shared with live through `RoleApi`); `RoleWarnings` takes a `RoleSet` (live's by default). *Superseded the same day (notes §51): versions are per element and travel in the data* -- a role (assignments included) is read with an opaque version token and saved whole with it (`PUT /api/changesets/{id}/roles/{roleId}`, body with `assignments` and `version`; `DELETE` with `{ version }`; `POST /reconcile-role` with the role's `version`); the separate assignment endpoints and `/revisions/{n}` paths are gone. Changes to different roles never clash. `ChangesetService.holdForChange(scope, element, version)` locks the changeset row (the cluster-wide mutex: every node shares the database), compares the element's version, moves it on (`changeset_element`, migration V1_0_0_4) and, after commit, sends `changesetChanged` (admins) so every tab in the changeset reads it again; the Roles editor flags a role saved by someone else while it's being edited (take theirs, or keep mine). Earlier that day: *the revision is in the path, not a header* -- a header that changes behaviour is easy to overlook, and an optional one silently skips the check (the same reason system model notes §9.1 puts the draft id in the path). Writes go to `/api/changesets/{id}/revisions/{revision}/roles...` (and `.../revisions/{revision}/reconcile-role`); reads stay at `/api/changesets/{id}/roles`. The check and the bump are one statement (`UPDATE ... WHERE revision = :expected RETURNING revision`), so a stale write is 409 with nothing in between; each write answers with the new revision (`{ role, revision }` or `{ revision }`), which the Roles screen carries from write to write within a save. A write that changes nothing (already assigned) leaves the revision where it was. `/changes` carries `roles`, `roleAssignments` and `revision`.* |
| 1.3 | **Live role writes go.** `POST`/`PUT`/`DELETE` on `/api/admin/roles` and its assignments are removed; `RoleService` keeps them for apply (and seeding/tests). Tests that set roles through the API go through a changeset; `TestRoles` stays on `RoleService`. | Suite green | *Done 2026-12-02: `/api/admin/roles` is read-only (list, get, warnings, unseen, held); writes are 405. `RoleAdminControllerIntegrationTest` makes roles in a changeset and reads them back from live after apply; the cluster test and benchmark seed through changesets.* |
| 1.4 | **Apply and discard.** `ChangesetService.apply(id, revision)`: lock, re-evaluate (validation against today's schema, reconciliation), write each override through `RoleService` in one transaction (creates, updates, assignments, then deletes), close the changeset as applied; live's changelog entries name the changeset. Discard closes it. Overrides stay as the record. | Apply; discard; apply refused while invalid | *Done 2026-12-02: `ChangesetApplyService` applies roles after groups and memberships, before group deletions: created, updated, assignments, deleted, each APPLIED / ALREADY_LIVE / DROPPED, counted in the summary.* |
| 1.5 | **Conflicts.** A role or assignment changed in live since its base (another changeset applied) is a conflict: keep the changeset's, take live's, or edit. A role whose item type, categories, properties or principal is gone is invalid until resolved. Apply waits for all of them (the reconciliation already built for groups, extended). | Integration tests: two changesets on one role; a deleted principal | *Done 2026-12-02: reasons per role: CONFLICT (a role.updated/deleted entry for it after its base: keep the changeset's or take live's), ROLE_GONE, INVALID (`RoleValidator` now), NAME_TAKEN; per assignment: ROLE_GONE, PRINCIPAL_GONE (groups as the changeset has them). `POST /reconcile-role`. Apply refuses while any is open. `ChangesetRolesIntegrationTest` (9).* |
| 1.6 | **The UI.** Editing a role asks for a changeset (an open one, or a new one) when none is selected; the Roles screen then shows the changeset's roles, with marks on what it changes. The changeset menu lists its changes, conflicts, Apply and Discard. The indicator in the header counts unapplied changesets. | Walkthrough; Selenium for create, edit, assign, apply, discard | *Done 2026-12-02: in live the Roles screen is read-only: Edit, New role and Delete open "Choose a changeset" (an open one's sandbox, or a new sandbox with its changeset when none is open); the screen then shows the changeset's roles, a mark on each it changes (red if it needs reconciling), and a "Needs reconciling" section with Keep / Preserve live / Abandon; Review lists role items too; the apply summary counts role changes. The edit isn't resumed after choosing: press Edit again. Gaps: the user and group Roles tabs (held roles) still read live.* |

## Phase 2 — What a changeset would do (impact, in access terms)

Before applying: per principal, what they gain and lose (types, categories, properties, link lists,
create, edit, delete), and the configuration warnings the changeset adds or clears. Shown with Apply.

*Done 2026-12-03:* `AccessFacts` (authorization) turns the roles a person holds into facts -- sees, edits, deletes
items of a type in a category; creates; sees or edits a property; sees, adds, removes a link list's links -- in words.
`ChangesetImpactService`: for every non-admin, their facts from their roles and groups in live against the
changeset's (its roles, and its groups and memberships), gains and losses; and, for the item types whose roles it
touches, the role warnings and "no one sees" findings before and after, added and cleared. `GET
/api/changesets/{id}/impact`; the Apply dialog shows it (people, then warnings added and cleared) before you apply.
`ChangesetImpactIntegrationTest` (5). Known limits: role warnings still judge group membership as live has it; every
user is compared on each read (fine at today's sizes, to revisit with many users).

## Phase 2.5 — Changesets and sandboxes apart in the UI

Phase 0 split them on the server but kept the UI's single "draft" (a sandbox with its changeset), so changing a role
started a sandbox. *Done 2026-12-03:* the header has two switches (notes §22): the **changeset** the tab works in
(Live, an open one, New changeset; Review / Apply / Discard) and the **sandbox** it's in (No sandbox, an open one,
New sandbox, Participants, Close sandbox). `WorkspaceContext` (was DraftModeContext) holds both; Access reads through
the changeset, Search and items through the sandbox. A new sandbox can show the changeset the tab works in; one
showing a changeset closes with it, one that doesn't is closed on its own (`POST /api/sandbox/{id}/close`). Editing
roles while live asks for a changeset only. `WorkspaceUiTest` (was DraftModeUiTest).

## Phase 3 — Categories and pipelines in changesets

**Today:** categories (`authorization_category`: name, description, scope) are created, renamed and deleted
straight in live through `/api/admin/categories` (`AccessService`); a delete is refused while a role names the
category, and only the delete is logged. A pipeline is one per item type (`category_decision_pipeline`: graph,
layout, enabled, plus its derived watch set), written straight to its store by its controller, not logged; one is
made for each new item type (`DefaultPipelineInitializer`). Changing a pipeline doesn't touch existing items: an item
is re-evaluated when it next changes, or on request (`/api/admin/items/{id}/categories/recalculate`).

**Proposed**, following roles:

1. **Elements and overrides.** A category is one element (`category:<id>`), overridden whole (name, description,
   scope) or deleted; a pipeline is one element per item type (`pipeline:<itemTypeId>`), overridden whole (graph,
   layout, enabled). New tables `changeset_category` and `changeset_pipeline`, each with `base_position`, like
   `changeset_role`. Per-element versions and the changeset mutex as for roles (§51).
2. **Live goes read-only** for both: `/api/admin/categories` and `/api/admin/category-decision-pipelines` keep their
   GETs; writes move to `/api/changesets/{id}/categories` and `/api/changesets/{id}/pipelines/{itemTypeId}`, with the
   version in the body. A service and stores per the standing rules (`ChangesetCategoryService`,
   `ChangesetPipelineService`; the live writes move from the controller into a `PipelineService`).
3. **Live changelog** entries for category created/updated/deleted and pipeline created/updated/deleted (including
   the default pipeline made with a new item type, and one going with its item type), so a changeset sees live
   moving underneath it and reconciles: Keep changeset change / Preserve live change / Abandon, as for roles.
4. **Consistency inside the changeset.** Reads and checks use the changeset's view: a role in the changeset may name a
   category the changeset creates; deleting a category is refused while a role or a pipeline *as the changeset has
   them* names it (today pipelines aren't checked); "every output leads somewhere" is checked on save. Apply checks
   the same against live as it is then, and refuses with the reasons if live has moved (e.g. a role now names the
   deleted category).
5. **Apply order:** categories created/updated → roles → pipelines → role deletes → category deletes, all in one
   transaction (with groups as today).
6. **Impact** (Phase 2's dialog): for each item type whose pipeline the changeset changes, its live items evaluated
   under live's pipeline and the changeset's, read-only: how many would gain or lose each category, with a few
   examples. People's access changes follow from roles as now, plus categories deleted.
7. **Existing items on apply:** *open, below.*
8. **UI:** the Schema screen's Categories and pipeline editors read through the selected changeset, and editing in
   live asks for a changeset, as Roles does; changed categories and pipelines get the changeset's marks.

**Decided (user, 2026-12-03):**

- **Existing items don't move on apply**, as today; the impact says what would. Eventually (c): apply schedules the
  recalculation as background work. *(Superseded by step 5.6, 2026-12-03: they now move in the background.)*
- **`enabled` is part of the pipeline's override.** *(Superseded 2026-12-04: pipelines can't be turned off; see below.)*

- **Categories are versioned one by one**, as today's editor saves them (one call per create, rename or delete);
  rebasing against live is per category either way. A set-level version (an item type's categories) stays an
  option if categories move to list-style editing.

*Built 2026-12-03:*

- **Live:** `/api/admin/categories` and `/api/admin/category-decision-pipelines` are read-only. `AccessService` logs
  category created/updated/deleted and refuses deleting one a pipeline names (as well as a role). A new `PipelineService`
  is the only writer of the pipeline store (reader/writer interfaces now). It makes each new type's default pipeline and
  saves pipelines, logging `pipeline.created`/`pipeline.updated`.
- **Changesets:** migration `V1_0_0_2` adds `changeset_category` and `changeset_pipeline`. Categories are made, renamed
  and deleted at `/api/changesets/{id}/categories`, and pipelines saved whole at
  `/api/changesets/{id}/pipelines/by-item-type/{type}`, each with its version in the body. A changeset never makes or
  deletes a pipeline: every type has one.
- **Checking against the changeset's own view:**
  - Roles are validated against its categories, so a role may name one it makes.
  - A category its roles or pipelines name can't be deleted.
  - A pipeline may only name categories it has, and must pass "every output leads somewhere".
- **Reconciling:** `changes` lists categories and pipelines with reasons:
  - categories: CONFLICT, CATEGORY_GONE, NAME_TAKEN, IN_USE;
  - pipelines: CONFLICT, TYPE_GONE, INVALID.
  These are settled at `POST /api/changesets/{id}/reconcile-override`. The reason and resolution types are now shared
  (`OverrideReason`, `OverrideResolution`).
- **Apply order:** group changes, memberships, categories (changed, then new), roles, pipelines, category deletes, group
  deletes.
- **Warnings and impact** judge by the changeset's whole view (`RoleSet` now carries categories and pipelines).
  For each changed pipeline, the impact also counts how many items (up to 2,000 per type) would gain or lose each
  category.
- **UI:**
  - The category and pipeline models read through the selected changeset; editing while live asks for one.
  - The review dialog shows category and pipeline rows.
  - The apply dialog shows their outcomes and the item moves.
  - Schema gets its own mark in the sidebar.
- **Tests:** `ChangesetCategoriesIntegrationTest` (9), `ChangesetPipelinesIntegrationTest` (8), the live controller
  tests (read-only now), and `AccessCategoriesUiTest` working in a changeset (25).
- **Known limits:**
  - Swapping two existing categories' names in one changeset fails on apply (live's unique name isn't deferrable).
  - A pipeline's "when" wording in creator warnings still evaluates against item values as they are.

**Options as first put:**

- **Re-evaluating existing items when a pipeline change is applied.** (a) As today: nothing moves until an item next
  changes or is recalculated; the impact says what would move. (b) Apply recalculates every item of the affected
  types in the same step, so live agrees with its pipelines at once (a bulk write, ledgered as system changes;
  slower applies on large types). (c) Apply schedules the recalculation as background work after commit.
  Recommendation: (a) now, with the impact showing the size, and (b)/(c) taken up with the index-reconciliation
  and operations work, where bulk jobs belong.
- **Pipeline `enabled`:** part of the pipeline's override (recommended), or a live operational switch outside
  changesets.

## Phase 4 — Groups and memberships on the per-element model

**Today**:
- **Two ways to edit.** Groups and memberships change directly in live (`/api/admin/user-groups`) or in a changeset
  (`/api/changesets/{id}/admin/user-groups`, built for drafts and moved over in Phase 0).
- **Changeset edits are small operations:** create, rename, move, delete (with force for subgroups), restore, and
  add or remove a member. Each is a separate call.
- **One version for every group:** the whole changeset holds a single element `groups`, so the mutex serializes group
  edits but no edit checks a version. Alice and Bob editing different groups never clash, but Bob can overwrite
  Alice's rename of the same group without either noticing.
- **Reconciling is per field:** each override keeps live's value when it was set (`base_name`, `base_parent_id`,
  `base_member`, and a touch count for deletes). A rename in the changeset and a move in live don't conflict. Each
  conflict has Keep / Preserve live / Abandon.
- **System writes stay live:** a new user joins `everyone`, and deleting a user removes their memberships.

**Proposed:**

1. **Live goes read-only for groups and memberships.** They change only in a changeset, as roles and categories do.
   System writes stay live (`everyone` membership for new users, a deleted user's memberships), and open changesets
   reconcile against them as now. Users themselves (names, the admin flag, creation) stay live: they're identity, not
   configuration.
2. **A group is one element, its direct members included** (`group:<id>`), the way a role includes its assignments.
   A save names the version the group was read at, and is refused if it has moved on. This keeps a membership change
   and a move of the same group from passing each other unnoticed. Different groups never clash.
3. **The API saves a group whole:**
   - `PUT …/user-groups/{id}` with `{ name, parentId, memberIds, version }`;
   - `POST` to create, with members;
   - `DELETE` with `{ version, force }`, and restore with `{ version }`.
   Adding or removing one member from a user's Groups tab sends that group's version too. Moving a group changes only
   that group's element, not its old or new parent's.
4. **Reconciling keeps its per-field model.** It's finer than roles' whole-element conflict and already has its UI and
   tests: a rename here and a move in live still don't clash. Only how changes are saved and versioned changes.
5. **UI:**
   - The group screens read each group's version and send it back.
   - "Changed meanwhile" is handled as on Roles: take their changes, or keep mine.
   - In live, editing a group asks for a changeset.

**Decided (user, 2026-12-03):** 1 -- live groups and memberships are read-only; 2 -- a group's direct members are part
of its element.

- **4 -- reconciling against live is per group, as roles (user, 2026-12-03).** Any live change to a group the
  changeset touches (renamed, moved, deleted, a member added or removed, including by the system) since the
  changeset's change was made is a conflict to settle. Example: Alice adds Pat to A while Bob's applied changeset moved
  A under C; Pat would inherit C's roles. Per field, that would have been only a notice. Not covered by either model:
  changes to groups *above* A (C gaining a role, or moving). The apply dialog's impact shows those as each person's
  gains. A warning for "members added to a group whose ancestors changed in live" is a possible later step.

*Built 2026-12-03:*

- **Live:** `/api/admin/user-groups` is read-only (list, members). Groups change in live only by applying a changeset.
  System writes stay live (new users join `everyone`; deleting a user removes their memberships).
- **Versions:** each group is its own element (`group:<id>`), replacing the shared `groups`.
  - Create, save, delete, restore, and adding or removing a member all send the group's version and answer with the
    new one.
  - Rename and move are one save of the group (`PUT …/user-groups/{id}` with `{ name, parentUserGroupId, version }`).
  - Deleting with subgroups moves their versions on too.
- **Reconciling whole:** migration `V1_0_0_3` adds `changeset_group_base`, set when a live group is first touched and
  reset on Keep. Any live rename, move or member change to the group since then is a `CONFLICT` with `field` null:
  Keep, or Preserve live (which drops all of the changeset's changes to the group, members included, bringing it back
  if deleted).
  - This replaces the per-field conflicts and `CHANGED_IN_LIVE`.
  - A group live has caught up with entirely isn't in conflict.
  - Changing the group again doesn't settle a conflict.
  - Name taken, parent gone, cycle, new subgroups, and user/group gone stay as they were.
- **UI:**
  - Group and membership edits in live ask for a changeset (`useChangesetChooser`).
  - Every change sends the group's version.
  - Whole-group conflicts show at the top of the group's Info / Members tab, on a deleted group's panel, and in Review.
- **Tests:**
  - `ChangesetGroupConflictsIntegrationTest` (25) is rewritten for whole-group conflicts, including the
    "member added while live moved the group" example and per-group versions.
  - `ChangesetGroupsIntegrationTest` (22), and the live group controller test (read-only now).
  - `AccessUiTest` works in changesets and applies (12, plus being asked while live).
  - `DraftGroupsUiTest` (7) is updated for whole-group conflicts.

## Phase 5 — Sandboxes

Status: draft, 2026-12-03, steps revised after review; ready to start once agreed.

**Where sandboxes stand.** A sandbox shows live's items, read with grants from its changeset (roles, groups,
memberships) or from live's when it has none: `/api/sandbox/{id}/projection` and `/schema`, for admins and
participants. Gaps found while drafting:

- **Writes in a sandbox go to live.** Search's delete and Inventory's create, update and validate post to
  `/api/mutation` whatever the tab is in. Notes §22 says what a sandbox writes stays in it.
- **The user schema in a sandbox is live's.** `UserSchemaCache` always reads `/api/schema`.
- **Acting for someone doesn't reach the sandbox.** The UI sends `On-Behalf-Of` on sandbox projections, but
  the sandbox endpoints ignore it, and an admin sees everything. That makes a sandbox useless for its main
  job: seeing what a user would see under the changeset.
- **Items keep live's categories.** A changeset that changes a pipeline or adds a category shows no
  difference in a sandbox, so grants on a new category reach no items.
- **Binding.** The changeset switch is independent of the sandbox. In a sandbox with no changeset, picking one
  doesn't bind it, and in a bound sandbox you can switch to work in another changeset.

**Steps (revised 2026-12-03, after the discussion below):**

| Step | What | Checkpoint |
|---|---|---|
| 5.1 | **No item writes from a sandbox.** Writes are a later phase (user). In a sandbox, the UI offers no item writes (create, edit, delete, start a state machine) and says why. Live's `/api/mutation` stays live's. | UI test: in a sandbox, Search and Inventory offer no writes *Done 2026-12-03:* Search already hid Edit and Delete in a sandbox. The item pane now says why ("Items can't be changed in a sandbox.") and hides Recalculate categories, which would have written live's register. Inventory reads through the sandbox (expanding links, choosing an existing item) and, in a sandbox, shows that note in place of New item / Save / Discard, and links nothing. `ItemPaneUiTest.inASandbox_theItemIsShownButNotChanged`; Inventory, a prototype, checked in the browser. |
| 5.2 | **The sandbox owns its changeset.** A sandbox has at most one changeset and a changeset at most one sandbox. An empty sandbox's first edit attaches the changeset chosen or created then. Closing a sandbox detaches its changeset, which stays open in live. An attached changeset is worked on only under its sandbox (`/api/sandbox/{sandboxId}/changeset/...`). `/api/changesets/{id}/...` refuses edits, apply and discard while it's attached (409, naming the sandbox), and live's list shows where it's attached. In a sandbox, the changeset switch shows its changeset and can't change it. | Integration: both orders; refusals from live; detach on close. UI test *Done 2026-12-03 (migration V1_0_0_2, a unique index: one open sandbox per changeset):* `ChangesetAttachments`, declared in the changeset package and implemented by the sandbox package's registry, says where a changeset is attached. `ChangesetScope` records where a request came from (live, or a sandbox), and every changeset endpoint answers at both addresses. Writes to an attached changeset from live are refused by the resolver, and again under the changeset's lock in `holdForChange`, which attaching also takes. Apply is refused while attached, from both addresses. Discard works only where the changeset is worked on, and leaves its sandbox showing live as it is. `PUT /api/sandbox/{id}/changeset` attaches one to a sandbox with none, and the changeset list says where each is attached. A non-admin applying or discarding now gets 404, like every other changeset endpoint (was 403). UI: requests to an attached changeset go to its sandbox's address. In a sandbox the changeset switch shows only its changeset, with Discard but not Apply ("To apply it to live, close the sandbox"). In an empty sandbox, the changeset chosen or started is attached. From live, choosing an attached changeset enters its sandbox. Closing a sandbox leaves the tab in live, still working in the changeset. `AttachedChangesetIntegrationTest` (7); four new `WorkspaceUiTest` tests replace "closes with it". |
| 5.3 | **The sandbox's own user schema.** `UserSchemaCache` reads `/api/sandbox/{id}/schema` in a sandbox. That schema answers from the changeset's categories and pipelines as well as its grants (category names, create prefill and narrowing). | Integration: a category added in the changeset is named and its pipeline's prefill applies *Done 2026-12-03, and wider than planned:* the user schema reads no categories or pipelines (so nothing to do there), but a sandbox's grants came from **live's roles**: only its groups and memberships were the changeset's (a comment from before Phase 1 said roles weren't held in changesets yet). So a role changed in a changeset did nothing in its sandbox, nor in the Access screen's changeset view of permissions. Now `RoleCompiler.grantsView` compiles the changeset's roles and assignments into a `GrantsView` in memory, on each read, with nothing written. `ChangesetAccessService.getGrantsView(changesetId)` uses it, so the sandbox's projections and schema and the changeset's permissions view all answer from the changeset's roles. The sandbox's user schema takes its creator roles from the changeset too (`HeldRoles`), for what may be set when creating. UI: `UserSchemaCache` reads `/api/sandbox/{id}/schema` in a sandbox, and again when its changeset changes. Tests: `SandboxPreviewIntegrationTest` (a viewer role, and a creator role with its prefill, made in the changeset: in the sandbox only); `RoleCompilationIntegrationTest.compiledInMemory_liveRolesGiveTheGrantsLiveStores`. Not in Selenium: non-admins can't open the admin UI, and admins see everything, so the UI's effect shows only when acting for someone (5.4). Compiled per read: fine at today's sizes; cache by changeset revision if it shows. |
| 5.4 | **Acting for someone in a sandbox.** The sandbox's projection and schema honour `On-Behalf-Of` under live's rule (admins only, checked before the header is read), with the acted-for user's sandbox grants and groups. | Integration: an admin acting for Pat sees what the changeset gives Pat; a non-admin's header is 403 *Done 2026-12-03:* the sandbox's projection and schema endpoints take `On-Behalf-Of` through live's `resolveOnBehalf`: a non-admin sending it gets 403, and an admin's requests read as the user, with the user's grants, groups and creator roles as the sandbox's changeset has them (`SandboxScope.actingFor`). Entering the sandbox is still checked for the admin, so an admin can act for anyone, invited or not. The UI already sent the header on sandbox reads. Tests: `SandboxPreviewIntegrationTest` (acting for the user sees what the changeset gives them, in the sandbox only; a participant's header is 403); `UserMenuUiTest.impersonatingInASandbox_searchOffersWhatItsChangesetGivesThem` (also the UI test for 5.3). |
| 5.5 | **Everyone in the sandbox sees where it stands.** A banner, for everyone in the sandbox (participants included), while its changeset needs reconciling. `sandboxChanged` goes to the sandbox's participants and admins when its changeset or categories move, so their tabs read again. | Integration and UI test *Done 2026-12-03, narrowed:* **non-admins never use this UI** (user): they take part in sandboxes through other UIs, so this step is for admins, and `sandboxChanged` for participants waits for those UIs. The strip under the header (`DraftNoticeBar`, on every screen, including while acting for someone) already showed while the tab's changeset needs reconciling. In a sandbox it now says so for the sandbox: "This sandbox's changeset conflicts with live: N changes need reconciling. Until then, the sandbox shows the changeset's side." Review… opens the reconcile dialog. `WorkspaceUiTest.aSandboxsChangesetInConflict_isShownUnderTheHeader`. |
| 5.6 | **The category engine, and recalculation in live (option c),** shown on a new Background work card in Operations. Live's engine works out an item's categories under a given set of pipelines. Applying a pipeline change starts a recalculation of that type's existing items in live: a saved cursor per type (pipeline version, next item id), worked in short transactions that write the categories and move the cursor together, by any node (`SKIP LOCKED`), idempotent, stopping cleanly on SIGTERM. Items edited during the pass are categorized on write, as now. | Integration: apply moves existing items; a node killed mid-pass, the other finishes it with the same result *Done 2026-12-03:* live's engine was already there: `PipelineCategoryDecisionService.recalculation`, behind the per-item Recalculate. `PipelineService.save` starts a pass (`category_recalculation`, one row per type: cursor, counts, who) in the apply's own transaction when the pipeline then decides differently (changed; a layout change alone starts nothing. Until 2026-12-04 also: enabled, or newly enabled). `BackgroundWorker` (every node, every 2 s, stops taking batches on shutdown) works batches of 50: lock a pass (`SKIP LOCKED`), recalculate each item through `MutationRequestProcessor` as the admin whose change started it, each in its own transaction, then move the cursor. The ledger commits on its own (`REQUIRES_NEW`), so an item's categories can't commit with the cursor; instead an item done twice writes nothing the second time. An item that fails is recorded (`category_recalculation_failure`) and skipped. A pass whose admin is deleted stops, and says so. New index `register_item (item_type_id, item_id)` for the walk. Operations has a **Background work** card: each pass with a bar, done and left, items moved, who and when, "no progress since…" after a minute, and failures; it keeps up over `backgroundWorkChanged` (admins only). The Apply dialog says items now move in the background. `BackgroundRecalculationIntegrationTest` (4), `ClusterIntegrationTest` "a category recalculation a crashed node was working is finished by the others" (a third node works the pass alone and its connections are cut while it holds a batch; the test checks the crash came mid-batch, then that every item ends categorized once), `OperationsUiTest.aRecalculationUnderWay_isListedWithWhatsLeft_untilItsDone`. |
| 5.7 | **Categories in a sandbox.** For each type whose pipeline the changeset changes, the sandbox holds every item's categories in `sandbox_item_category`: seeded with one copy of live's rows, then corrected by a cursor pass through 5.6's engine. Live's edits are pulled: a poller reads live's ledger from the sandbox's position and queues the changed items of those types (small queue, one entry per sandbox and item). A type no longer changed drops its rows. Reads choose per type: unchanged types read `register_item_category` exactly as live does, changed types the sandbox's table, a mix as two `UNION ALL` branches. The sandbox shows "being evaluated" while work is pending, and items whose categories differ from live's. The Background work card lists each sandbox with work in flight and how much is left. | Integration: a changeset pipeline moves items in the sandbox, grants reach them, live unchanged, a live edit is picked up, a trait query over mixed types. **Live projection benchmark before and after** (its SQL must not change) *Done 2026-12-04 (migration V1_0_0_5, since folded into the baseline):* a type is held when the changeset's pipeline for it differs from live's. Its row in `sandbox_category_type` and a copy of live's categories (`sandbox_item_category`, by item id) are written in one transaction, so reads switch to the sandbox's table only once it's complete; a pass then corrects every item under the changeset's pipeline. An item's categories in the sandbox are live's, less what a pipeline gave it, plus what the changeset's pipeline decides (`PipelineCategoryDecisionService.categoriesUnder`, read-only). A changed pipeline restarts the pass; a type no longer changed, a closed sandbox or a detached changeset drops the rows. Live's edits: each sandbox keeps a position in live's ledger (`sandbox_category_sync`) and queues the changed items of the types it holds (`sandbox_category_queue`, one per item). It stops at an entry not yet committed, and reads only entries at least 5 s old (`ntrloc.sandbox.ledger-settle`), so a transaction still inserting can't be skipped; an entry uncommitted for a minute is passed over (`ntrloc.sandbox.ledger-abandon`). **New index on live's ledger** (`ledger_entry (sequence_number)`): without it each poll scans the whole ledger; its cost to live is one index entry per ledger entry. The work is `SandboxCategories`, a `BackgroundTask` that `BackgroundWorker` runs only while live's recalculation has nothing to do; a batch locks one sandbox (`SKIP LOCKED`), each item in a savepoint, failures recorded and skipped. Reads: `CategorySource` (live, or a sandbox with its held types and its changeset's category names) goes from the sandbox's projection endpoints to `RegisterStore`, where the access clause is chosen per type (one table for a single type; per branch in the cross-type `UNION ALL`), as are link visibility and each row's categories. **Live's SQL is unchanged:** the benchmark run with SQL logging before and after gave the same 34 projection statements, byte for byte. Benchmark (10,000 products, 40 iterations, two runs after): admin scenarios within ±3%; non-admin 0 to +11% on half the scenarios, all under the 15% threshold; with identical SQL, most likely noise (the benchmark's own pipeline also starts a 5.6 pass that runs during timing). Not handled: a category the changeset deletes stays on items in the sandbox, but it isn't shown (names come from the changeset) and no grant can name it, so it gives no access. UI: a strip under the header in the sandbox ("Working out categories in this sandbox (…): N items left", then "N items are in other categories than in live"), from `/api/sandbox/{id}/categories/status`; the Background work card lists each sandbox with work in flight. `SandboxCategoriesIntegrationTest` (7). No Selenium yet (new UI, for review first). |
| 5.8 | **Clone a changeset**, from live or from a sandbox. The copy has the same overrides and bases, starts detached in live, and gets new ids for the elements it creates. | Integration: clone, change both, apply one, the other reconciles *Done 2026-12-04:* **several changesets may now be open at once** (agreed in docs/ntrloc-system-model-notes.md §9.2; `ChangesetService.start` refused a second until now, and a clone is a second). `POST .../clone` (`{name}`), at both addresses: from live for a detached changeset, from its sandbox for an attached one (from live, an attached one is refused, 409, as for any change to it). `ChangesetCloneService` locks the original and copies, in one transaction, through each store's own service: element versions, group and membership changes and group bases, category, role, assignment and pipeline overrides, and acknowledged notices, all with the original's bases, so the clone reconciles with live exactly as the original would. The copy starts at the original's changelog position and is detached in live; its changelog starts with `changeset.cloned` (the original's history isn't copied). Groups, roles and categories the original creates get new ids (`ChangesetIdMap`); every reference follows, in id columns (SQL, from a JSON map of old to new) and in element keys, roles' and pipelines' JSON (by the ids' text). UI: "Clone changeset…" in the changeset menu, named "Copy of …"; from live the tab then works in the copy, from a sandbox it stays there. `ChangesetCloneIntegrationTest` (3: everything copied with new ids; the checkpoint, both rename one live category, apply one, the other is refused until reconciled, then applies; an attached changeset is cloned from its sandbox, not from live); `ChangesetControllerIntegrationTest.severalChangesetsMayBeOpen` replaces `onlyOneChangesetMayBeOpen`. Two clones creating a same-named group or role meet as "name taken" when the second is applied, as planned. |

**Order:** 5.1 first, since it closes a hole. 5.2 to 5.5 are small. 5.6 is built in live, where it's testable
without sandboxes, before 5.7 uses it. 5.8 is last (user).

**First draft's notes on 5.4 (superseded by 5.6 and 5.7 above):** the sparse store and the single "category
source" are replaced by whole-type storage and per-type reads, as discussed below.

**First draft's questions (answered below):**

1. **Writes in a sandbox.** Notes §22 settled that sandbox data is fully isolated, but how it's stored
   (sandbox items next to live's, a sandbox ledger, side effects such as processes and notifications) was
   paused mid-discussion (system change preview notes). I'd keep Phase 5 read-only (5.1) and take writes as
   a phase of their own once that discussion is finished. Or should writes come into Phase 5?
2. **How fresh re-evaluation is.** In the background, kept current (proposed), or a "Re-evaluate" button
   that takes a snapshot? Background matches "a sandbox floats on live". A snapshot is simpler but goes
   stale without saying so.
3. **What re-evaluation covers.** Only the types the changeset's pipelines touch (proposed), or every item?
   Every item is simpler to reason about, but costs a full pass per sandbox.
4. **Bind once.** Should the changeset switch be locked in a sandbox (proposed)? Or may you work in another
   changeset there while the sandbox still shows its own?
5. **Forking a changeset** (§22, agreed in principle) isn't in this phase. Include it, or leave it for
   later?

**User (2026-12-03):**

- **Writes in a sandbox are deferred** to a later phase with a design of its own. Phase 5 is read-only (5.1).
- **Questions 2 and 3 needed clarifying** (below).
- **On questions 4 and 5:** a sandbox must be able to start from a changeset and keep changing that changeset
  inside the sandbox. That could be done by handing the changeset over to the sandbox, or by forking it into a
  sandbox changeset. Still open for discussion. The two questions overlap.

**Clarified (2026-12-03):**

- **Question 3 isn't a real choice.** Categories don't depend on who's looking. Only a pipeline decides
  them, and deleting a category removes it. So an item whose type's pipeline the changeset doesn't touch, and
  which isn't in a category the changeset deletes, has the same categories in the sandbox as in live.
  Evaluating every item gives the same answer at a higher cost.
- **What the sandbox should show is a real question.** Applying a pipeline change doesn't move existing
  items today (Phase 3: "existing items should not move"; background recalculation, option (c), comes later).
  A sandbox that re-evaluates items shows the world after recalculation, not right after apply. Right after
  apply, nothing would have moved.
- **Question 2:** whether the sandbox's re-evaluated categories follow later changes on their own. Those
  changes are live edits to items and the sandbox's own edits to the changeset's pipelines. The sandbox can
  follow them in the background, or keep a snapshot until someone presses "Re-evaluate".

**User (2026-12-03), changesets and sandboxes:**

- **A changeset** is a set of proposed configuration changes. Overlaid on live, they keep the configuration
  internally consistent. It isn't active in live until applied.
- **A sandbox** is a secondary, isolated environment where admins and users test a changeset before it's
  made official. A changeset can't stay theoretical there: it has to be active in the sandbox.
- **No copy for the sandbox's sake.** The changeset is *attached* to the sandbox, which owns it. It *is* the
  sandbox's configuration, while still tracked as a changeset.
- **Sequence:**
  1. Create a changeset in live.
  2. If it's a simple change that needs no testing, apply it in live. Otherwise create a sandbox with it,
     and it becomes that sandbox's configuration.
  3. If testing goes well, kill the sandbox. That detaches the changeset, which can then be applied in live.
     Or destroy the changeset altogether.
- The user asked what's missing. Points raised in reply are below; question 2 is still to come.

**Raised (2026-12-03), for discussion:**

- **Sandbox first.** §22 called a sandbox with no changeset the common start ("create the sandbox, then make
  changes"). Does a sandbox start empty and own the changeset its first edit creates?
- **Between detach and apply.** Once detached, the changeset can be edited in live before it's applied, so
  what's applied may not be what was tested (the open "apply what I reviewed" item). Possible answers: apply
  from inside the sandbox as one step (apply, detach, close); or record the revision tested and warn on apply
  if it has moved.
- **What "owns" forbids from live.** While attached, is the changeset read-only from live (visible, but
  edited only in its sandbox), and can it be applied without first killing the sandbox?
- **Consistency while live moves.** Once another changeset is applied, the attached one rebases and may need
  reconciling. Meanwhile the sandbox runs it as it stands (the changeset's side of each conflict). The
  "always consistent" guarantee is checked at apply, not held at every moment.
- **Forking** is then only for trying alternatives (§22's decision point), not for sandboxes. Deferred.

**Decided (user, 2026-12-03):**

1. **A sandbox may start empty.** It owns the changeset its first edit creates (or the one chosen then).
2. **The gap between detaching and applying is acceptable.** What's applied after testing is up to the
   admins.
3. **An attached changeset is operated on only where it's attached.** Nothing about it is edited from live.
   Every operation on a changeset happens in its environment: live while it's detached, or the sandbox it's
   attached to.
4. **While the attached changeset is in conflict with live,** the sandbox shows that, visibly, for as long
   as the conflict lasts.
5. **Forking becomes cloning.** A changeset can be cloned, from live's (detached) changeset or from a
   sandbox's changeset.

**What this changes in the steps (proposed):**

- **Attach and detach.** A sandbox has at most one changeset, and a changeset at most one sandbox. Closing a
  sandbox detaches its changeset, which stays open in live. Today the sandbox closes with its changeset
  instead.
- **Addressing.** Following "in the path, never a header", an attached changeset is worked on under its
  sandbox: `/api/sandbox/{sandboxId}/changeset/...`, the same endpoints as `/api/changesets/{id}/...`.
  The latter refuse writes, apply and discard while it's attached (409, naming the sandbox). Reads from
  live stay open, so live can list it and see that it's attached and where.
- **Conflict banner** in the sandbox, for everyone in it, participants included, while the changeset needs
  reconciling.
- **Clone** (`POST /api/changesets/{id}/clone`, or under the sandbox for an attached one). The copy has the
  same overrides and bases, and is detached in live. Elements the original creates get new ids in the clone.
  Two clones creating a same-named role or group meet as "name taken" when the second is applied.

**Decided (user, 2026-12-03):** cloning is the last part of Phase 5.

**Question 2 depends on how the inventory behaves in a sandbox (user, 2026-12-03).** Open; see the reply of
that date. The framing: does a sandbox's inventory follow live (live's items as they are now, with the
sandbox's own derived answers, such as categories, kept current), or is it a copy taken when the sandbox
starts? The later design for sandbox writes builds on whichever is chosen.

**User (2026-12-03), what a sandbox is for:**

- **Ideally, a sandbox is an isolated but accurate view of the system, for reads and writes.** If everyone
  concerned accepts what it shows and its changeset is applied, live behaves exactly as the sandbox did.
  That's the value of a sandbox.
- **The live register is sacrosanct.** Only live writes to it. Sandboxes may read it.
- **Performance:** the database shouldn't do wasteful work that could have been avoided.
- So, read-only, a sandbox needs its own place for item category ids, apart from the live register.

**Reply (2026-12-03):**

- **Yes, its own store, and sparse.** It holds rows only for items whose categories under the changeset
  differ from live's. It also keeps a per-type mark of how far evaluation has got, to tell "evaluated, same
  as live" apart from "not evaluated yet". Only types whose pipeline the changeset changes are evaluated.
  Live edits are picked up by reading live's ledger from that mark (pull).
- **Accuracy collides with apply as it is today.** Applying a pipeline change doesn't move existing items
  (option (c), recalculation, is for later). So after apply, live would show existing items in their old
  categories. An accurate sandbox would then show almost nothing different, and a re-evaluating sandbox
  would show something live won't do. Either the sandbox waits for (c), or (c) arrives with it: one
  evaluator, writing to the live register after apply and to the sandbox's store before.

**User (2026-12-03):** a sandbox projection reads `register_item_category` for items whose type's
categories and pipeline the sandbox hasn't changed, and the sandbox's own table for items whose type it has
changed.

**Reply (2026-12-03): yes, decided per type, which revises "sparse" above.**

- **Which table to read is known per type when the query is built.** An unchanged type's SQL is exactly
  live's, at no extra cost.
- **So a changed type is held whole in the sandbox, not sparsely.**
  - Sparse would mean combining both tables for one type (the sandbox's rows, plus live's for the rest).
    That costs more on every read.
  - Whole means a changed type reads only `sandbox_item_category`, as simply as live reads its own table.
  - The cost is one row per item and category of the changed types, per sandbox, dropped with it.
- **Filling it:**
  - Start with one set-based copy of live's rows for the type (`INSERT ... SELECT`), so the table is
    complete at once.
  - Then evaluate under the changeset's pipeline, correcting the rows that differ.
  - Until that finishes, the type shows as "being evaluated".
- **A query over several types** (cross-type, or a link's far end) gets one clause per group:
  - `(ri.item_type_id IN (:unchanged) AND ri.id IN (... register_item_category ...))`
  - `OR (ri.item_type_id IN (:changed) AND ri.id IN (... sandbox_item_category WHERE sandbox_id = :sandbox ...))`
  
  This applies only when the query covers a changed type. The batch lookup of a page's category ids
  splits the same way.

**Trait projections (user, 2026-12-03):** a trait's implementing types may be a mix, some read through
`register_item_category` and some through the sandbox's table. **Reply:** that's the mixed case. A trait
query already resolves to its implementing types before SQL is built, so it splits into two `UNION ALL`
branches (unchanged and changed types), each as simple as live's query, with sorting and paging around the
union. The projection benchmark gets a trait query over mixed types.

**User (2026-12-03):**

- **Performance:** only live projection performance is a concern, not the sandbox's.
- **Re-evaluation, even read-only, has at least two sources of work.** Both are probably best handled by
  low-priority, asynchronous background queues, perhaps one queue:
  1. A category decision (pipeline) changed in the sandbox: recalculate the categories of the items whose
     pipeline changed.
  2. An item added, changed or deleted in live: queue it for category processing into each sandbox
     concerned.

**Reply (2026-12-03), proposed:**

- **One queue, `sandbox_category_work`.** Each entry names a sandbox and either an item or a whole type.
  - A whole-type entry is worked in chunks by item id, and supersedes the item entries for its type.
  - Entries are unique per sandbox and item, so repeated edits collapse into one.
  - Workers take batches with `FOR UPDATE SKIP LOCKED`, so any node can work the queue. They run at low
    priority, in small batches.
- **Source 2 is pulled, not pushed.** Live mustn't push to or wait on a sandbox (the isolation rule).
  - Live's ledger is append-only, so it already serves as the queue of live's changes.
  - Each sandbox keeps a position in it. A sandbox-side poller reads the ledger past that position and
    enqueues the items of the types the sandbox changed. Other types are ignored.
  - Live does no extra work, and a sandbox that falls behind just catches up.
- **Stale results.**
  - Each result is stamped with the pipeline's element version and the item's ledger position.
  - When the pipeline changes during a pass, the pass restarts under the new version, and results under the
    old one are discarded.
- **A third source:** a type stops being changed, because the change was dropped or reconciled to live's.
  Its sandbox rows are dropped, and it reads live's table again.
- **Status:** pending work per sandbox and type, for the "being evaluated" indicator.
- **The engine belongs to live**, so option (c) can use it later with a queue of live's own. The sandbox
  uses it, and live never depends on the sandbox.

**User (2026-12-03):** be careful with whole-type processing. ntrloc runs in ephemeral environments
(e.g. Kubernetes), and a shutdown midway has to be handled gracefully.

**Reply (2026-12-03), proposed: nothing long-running lives in memory.**

- **Every piece of work is a short transaction** that writes its results and its progress together. A node
  killed midway loses only the batch in flight: its transaction rolls back, and its `SKIP LOCKED` row locks
  go with the connection, so another node picks it up. There are no leases to expire.
- **A whole-type pass is a durable cursor, not a job.** One row per sandbox and type holds the pipeline
  version and the next item id. Each chunk evaluates up to N items after the cursor, writes their categories
  and moves the cursor, all in one transaction. After a crash, any node resumes from the cursor. A new
  pipeline version resets the cursor in one statement.
- **The alternative:** expand a type into one queue entry per item, in one `INSERT ... SELECT`. It's equally
  safe, but it means millions of queue rows for a large type. **Decided (user, 2026-12-03): the cursor.**
  Millions of queue rows would cause headaches, especially with several sandboxes.
- **Evaluation is idempotent.** Doing an item twice writes the same rows, so a repeat after a crash is
  harmless.
- **The ledger poller is the same:** the sandbox's ledger position moves in the same transaction as the
  entries it enqueues.
- **On SIGTERM,** workers stop taking batches. The one in flight finishes or rolls back.
- **Test:** kill a node during a pass (as `ClusterIntegrationTest` does) and check the other node finishes
  it, with the same result as an uninterrupted pass.

**Decided (user, 2026-12-03):** option (c) comes into Phase 5 (step 5.6), or is deferred if that's easier.
Phase 5 includes it: it's what makes the sandbox accurate, the engine is shared, and building it in live first
is the simpler order.

**User (2026-12-03): background processing should be visible to admins.** Some small thought first.

**Proposed (for discussion):**

- **One shape for all background work.** Live recalculation, sandbox evaluation, and later index
  reconciliation (whose design proposed an `operations` partition) all report the same things:
  - kind, and what it's for (type, changeset, sandbox);
  - state: queued, running, done, stalled, failed;
  - items done and an estimated total;
  - started, last progress, rate;
  - failures.
  
  The cursor row itself holds these, so there's no separate bookkeeping to fall out of step.
- **Stalled is derived, not reported:** pending work with no progress for a while. A killed node then shows
  as a pause, not a hang.
- **Failures don't block.** An item the engine can't evaluate (e.g. a pipeline error on its data) is recorded
  with its reason and skipped, so one bad item doesn't hold a cursor forever. Failures are listed, and can be
  retried once fixed.
- **Where it shows:**
  - a header indicator for admins while anything is running, as for unapplied changesets;
  - a "Background work" screen listing current and recent work, with progress and failures, kept current
    over the existing event stream;
  - in a sandbox, "being evaluated" for everyone in it.
- **Open:**
  - controls (pause, resume, cancel, priority), or none at first;
  - how long finished work stays listed;
  - whether the screen is Phase 5 or its own step.

**Decided (user, 2026-12-03), background visibility:**

- **Visibility only, for now.** Pause, resume and the like come in a later phase. History isn't a concern.
- **It belongs in the Operations section of the UI.**
- **First, admins most need to see** which sandboxes have work in flight, and how much work each has left.
  This matters even to admins who aren't in a sandbox at the moment.
- **General principle:** any work the system is doing should be visible to admins, not only sandbox work.

**So (proposed):** a "Background work" card in Operations, next to the changelog card.

- **5.6 adds it**, showing live's recalculations.
- **5.7 adds sandboxes:** one row per sandbox with work in flight, with what's left. That's items ahead of
  each type's cursor, plus queued live edits.
- It stays current over the event stream, and lists nothing when nothing is running.
- Future background work reports there too.

**Decided (user, 2026-12-04): pipelines can't be turned off.** A pipeline that was off stopped running but kept the
categories it had given, which no longer followed their items: an item's categories depended on when it was last
written. No admin need was found that the switch serves better than what exists. A pipeline that's wrong is fixed or
emptied through a changeset, and since 5.6 its categories really go, where "off" would have left the access in
place. Editing without acting halfway is what changesets are for, and trying a pipeline is the impact and the sandbox.
The admin UI never offered the switch. So every item type's pipeline always runs, and an empty one decides nothing.
Migration `V1_0_0_4` (since folded into the baseline) dropped `enabled` from `category_decision_pipeline` and `changeset_pipeline`; a pipeline that
was off becomes the empty pipeline (what it decided for new items), and categories it gave before stay until the
type's pipeline next changes (no admin to attribute a pass to). If an emergency stop is wanted later, it's a quick
"empty this pipeline" that still goes through a changeset.

## Later phases (outline)

| Phase | What |
|---|---|
| 3 — Categories and pipelines | Category create and delete, and pipeline edits, as overrides; the "every output leads somewhere" rule part of evaluation; impact: items that would change category (computed, not written). |
| 4 — Groups and memberships | Today's draft group changes become changeset overrides fully (Phase 0 moved them; this aligns their API and UI with roles'). |
| 5 — Sandboxes | Apply a changeset in a sandbox; use the app there as a given user (impersonation); category re-evaluation inside the sandbox, against live items, without touching live. *Drafted above.* |

Then §47 step 3, the schema-evolution core.

**Decided (user, 2026-12-02):**

- **A role override is the whole role**, at least for now (the editor saves whole roles).
- **Any number of open changesets may touch the same thing.** Once one is applied to live, every other
  outstanding changeset rebases onto live and reconciles, for any kind of change it holds, not just roles.

## Open, to settle as phases open

- Whether a changeset may mix kinds from the start (roles and, later, categories) — yes by §22, but the
  UI's first version shows roles only.
- Where the selected changeset lives in the UI (per tab, not persisted, per §22) and how a second admin
  sees the first's edits (pushed, or on next read as with drafts today).
