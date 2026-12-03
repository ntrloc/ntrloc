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

## Later phases (outline)

| Phase | What |
|---|---|
| 3 — Categories and pipelines | Category create and delete, and pipeline edits, as overrides; the "every output leads somewhere" rule part of evaluation; impact: items that would change category (computed, not written). |
| 4 — Groups and memberships | Today's draft group changes become changeset overrides fully (Phase 0 moved them; this aligns their API and UI with roles'). |
| 5 — Sandboxes | Apply a changeset in a sandbox; use the app there as a given user (impersonation); category re-evaluation inside the sandbox, against live items, without touching live. |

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
