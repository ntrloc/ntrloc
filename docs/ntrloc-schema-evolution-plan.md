# ntrloc Schema Evolution — Plan of Attack

Status: draft plan, 2026-12-04, under review (decisions below). Built on `ntrloc-conformance-discussion-notes.md` §20.0 (the
consolidated position, 2026-11-30) and §47 (order of work). `ntrloc-schema-evolution-design-notes.md` stays the
earlier record; where it and §20.0 differ, §20.0 holds (design notes §0.6).

## Scope and order

§47's step 3: **the schema-evolution core, in live**. Schema changes are still made directly in live, as today;
step 4 moves them into changesets, with impact analysis and sandbox preview. One axis and one concept at a time:

1. Groundwork: schema history and the schema revision.
2. The structural axis (S): revisions per item type; items record theirs; promotion.
3. Property usages and transitions: required on create, deprecated, removal.
4. The relational axis (R), per perspective.
5. Schema representations: the create schema, the update descriptor, the read representation.
6. Facts (contracts): accessors with implementations per revision, read by pipelines and guards.
7. Migrations: definitions, bulk execution, per-item recommendations.

Facts may come before the relational axis if that proves easier (user, 2026-12-04: no preferred order).

## Progress

Kept current at every step, so the work can be picked up after an interruption.

- **2026-12-04:** plan agreed through decision 8; Phase 1 approved.
- **Step 1.1 done, 2026-12-04:** `SchemaElements` reads every row of the schema's own tables
  (a controlled list with its values); `SchemaHistory` compares them before and after a batch, in the batch's
  transaction, and appends one live-changelog entry per element created, updated or deleted (`property.updated`,
  key `property:<id>`, before and after). `SchemaHistoryIntegrationTest` (5) passes.
- **Step 1.2 done, 2026-12-04:** migration `V1_0_0_2` (table `schema_revision`, seeded with
  one; `config_change_log.schema_revision`). A batch takes a lock (`SchemaRevisionStore.lock`, so batches go one at a
  time), and if it changed anything makes one revision from the database's clock: the later of now and the last one
  plus a millisecond. Its changelog entries carry it; `AdminSchemaView` and `UserSchemaView` (so `/api/admin/schema`,
  `/api/schema` and the sandbox's schema) say which revision they're at. `SchemaHistoryIntegrationTest` (8) passes.
  `V1_0_0_2` was folded into the baseline the same day (`schema_revision` with the schema tables; the column in
  `config_change_log`'s definition); the local database was reset.
- **Phase 1 done, 2026-12-04:** full build green (1,691 tests). In the running app, saving a new item type made one
  schema revision and one `item-type.created` entry carrying it, attributed to the admin; `/api/admin/schema`
  reports the revision. (The default pipeline's `pipeline.created` entry has no schema revision: pipelines are
  access configuration, not schema tables.)
- **Phase 2 agreed, 2026-12-04** (decisions 9–11). **Next:** step 2.1, once the user says go.

## Decided (user, 2026-12-04)

1. **Schema history is part of the live changelog,** like every other configuration change. Schema changes will
   be part of changesets (§47 step 4), and keeping changesets and the changelog alike makes that consistent.
2. **No existing items to carry over.** When this is built, the database is reset; every item is created at its
   type's first revision. There are no items from before revisions to accommodate.
3. **Only revisions, no versions.** Every schema-element change is a revision; the version/revision split (§20.0:
   shape makes a version, a constraint a revision) is dropped. As the discussion went on, the line between them
   mattered less and less.
4. **"Facts" means the contracts (interfaces) of §20.0;** no preferred order between them and the relational axis.
5. **No stopgaps:** build toward the final design. The interim edit rule (step 1.3) is dropped; the
   per-revision edit rule comes with Phase 2.
6. **A revision only when needed:** an item type's revision moves on only for a change that can leave existing
   items not conforming. A new optional property needs none: every item already conforms. Names are global and
   immediate (§20.0 rule 3), so renames never make one either.
7. **Element revisions are integers,** increasing by one per revision of that element. Kept simple for now.
8. **The schema revision stays a timestamp** (UTC milliseconds), as §20.0 has it. It's about how often each thing
   changes: an element's revision counts that element's own changes, which are rare, so a number suits it; a
   schema revision is made by any number of element changes at once, so a moment in time suits it better. To be
   revisited once it's working and we see how it feels. Strictly increasing: the later of now and the last one
   plus a millisecond, under a lock, so batches in the same millisecond or a lagging clock can't reorder it.
9. **Traits and supertypes have revisions of their own** (user, 2026-12-04), by the same test as item types: a change
   to one that would make a revision for an item type makes a revision for it. A new revision of a trait or
   supertype makes a new revision of every type that implements or extends it.
10. **A revision is a complete record** (user, 2026-12-04): each holds a full copy of what it consists of (for a
    type's structure, every property definition: name, type, cardinality, usage, allowed values), not a
    difference from the one before. An item is judged against its own revision's copy after the schema has moved on.
11. **"Behind" only on single-item reads** (user, 2026-12-04): collection projections don't mention revisions at
    all, for now. A single-item projection gives the detail: the item's revision, the latest, and what stands
    between them.

## Decisions this plan rests on (§20.0, agreed)

- **The goal:** let the schema change over time with tools that make it less painful (no downtime, no user
  blackouts), never so far that the system becomes overly complicated. Blast radius and conceptual complexity
  decide. No split-brain: an item is never seen through one revision for some things and another for others.
- **One item, one revision, per axis.** Structural (S: property definitions) and relational (R: link
  definitions, per perspective). (§20.0 split changes into versions and revisions; that split is dropped, decision
  3 above.)
- **An item moves only when it fully conforms:** by promotion after a change, on the write that completes it,
  or by a targeted save. The target is always the latest; promotion goes to the newest revision the item fully
  meets. Conformance never decreases. No partial progress, no stored staged moves.
- **Edits in place are lenient** within the item's own revision; writing what its revision doesn't have is a
  move. Data valid when it was set isn't wrong.
- **Rules:** every request has a schema revision (a global UTC-millisecond identifier, made only by a schema
  change); an item is read as the data it holds, nothing fabricated or translated; round trip; names are global
  and immediate; creates target the latest.
- **Property usages:** optional, required, **required on create** (a ratchet: can't clear once set; existing
  items conform without it), **deprecated** (can't set, frozen, readable until removal). Removal makes the
  system act as if the property never existed.
- **Transitions** are opened by transitional settings (required on create → required, deprecated → removed,
  cardinality "from now on" → all items). Their consequence is a metric: items not yet at the target, over time.
- **Categories transcend item revisions;** category decisions and state machines read current definitions.

## Standing rules

As in the changesets plan: a plan agreed before a step changes behaviour; services and stores per
`ntrloc-architecture-rationalization.md` §2; `mvn -B clean install` from the repo root before a step is done, the
user commits; no faking in tests; review in the running system at each checkpoint; the projection benchmark
before and after any step that touches the read path; background work visible in Operations; no internals in
HTTP responses.

## Where things stand (2026-12-04)

- Schema mutations (`SchemaService.applyMutations`) change the `schema_*` tables in place. Nothing records them:
  the live changelog covers users, groups, roles, categories and pipelines only. There's no schema revision.
- Items record no revision. The register keys property values by property id, so a removed property's values
  can't resurface under a new property of the same name.
- Property usages are `OPTIONAL` and `REQUIRED` only (deprecated was removed in `cf880ee`; it comes back, §47).
- **The helpdesk failure is still there** (design notes §7): an update is checked against the item's resulting
  state, so an edit that doesn't touch a newly required property is refused while the item lacks it. Phase 2's
  per-revision edit rule fixes it.
- Link cardinality is checked only on writes that change a link count: forward-only, as intended.
- Already built and reused here: the live changelog (`config_change_log`), cursor-based background passes
  (step 5.6), the Background work card, changeset element versions (§51).

## Phase 1 — Groundwork

| Step | What | Checkpoint |
|---|---|---|
| 1.1 | **Schema history.** Every schema mutation appends to the live changelog, in the same transaction, one entry per element changed (`item-type:<id>`, `property:<id>`, `link:<id>`, `perspective:<id>`, `controlled-list:<id>`, `state-machine:<id>`, ...), with before and after. Open changesets hear of schema changes as notices, like any live change. | Integration: each mutation kind is logged once, with its element; a rejected batch logs nothing |
| 1.2 | **The schema revision.** One per applied batch of schema mutations (UTC milliseconds, strictly increasing), recorded with its changelog entries and returned by `/api/schema`. Nothing reads it yet besides clients. | Integration |

## Phase 2 — The structural axis (draft steps, for review)

Properties only; links are the relational axis (Phase 4). "Conforms" means, for a property: present if required,
of its type and cardinality, and within its controlled list if it has one.

| Step | What | Checkpoint |
|---|---|---|
| 2.1 | **Type revisions.** Each item type has structural revisions 1, 2, 3, ...; revision 1 when it's created. Each holds a complete copy of the type's effective property definitions (its own, its traits', its supertypes'), each with type, cardinality, usage and allowed values (decision 10). A schema batch compares each type's rules before and after: if the after rules could refuse an item the before rules accepted, the type gets the next revision, made by that schema revision. What tightens: a new required property; optional → required; list → single; a controlled list's values removed, or a list put on a free property. Traits and supertypes have revisions too, by the same test, and a new one of theirs makes a new revision of every type implementing or extending them (decision 9). Loosening, new optional properties, removals and renames make none. | Integration: each tightening makes one revision; each loosening, rename or optional addition makes none; a trait change reaches its types |
| 2.2 | **Items record their revision.** `register_item` and the item's ledger entries carry its structural revision. A create is at the latest, and must conform to it, as today. | Integration |
| 2.3 | **Edits in place.** An update is judged against the item's own revision's rules, not the latest: the helpdesk case passes. Setting a property its revision doesn't have is a move: allowed only if the item then conforms to the latest, refused otherwise with the gap listed. A write after which the item conforms to a later revision moves it there. | Integration: the helpdesk case; a move refused with its gap; an edit that completes an item moves it |
| 2.4 | **Promotion.** After a type gets a new revision, a background pass (5.6's machinery, shown on the Background work card) moves each item to the newest revision it fully meets. Conformance never goes down. | Integration, and a node killed mid-pass as in 5.6 |
| 2.5 | **Behind, in reads.** A single-item projection of an item behind its type's latest says so in detail: its revision, the latest, and what stands between them (properties missing or not allowed by the latest). Collection projections say nothing of revisions (decision 11). The admin schema shows each type's revisions and how many items are at each. | Integration; UI shown in the running app |

## Later phases (outline)

| Phase | What |
|---|---|
| 3 — Usages and transitions | Required on create and deprecated; removal = never existed (blocked while referenced); transitions listed in Operations with counts, trend and age; the closing step suggested as a changeset. |
| 4 — Relational axis | R per perspective, recording only the perspectives where an item is behind; link property values count toward both ends; cardinality as one range plus a mode (open). |
| 5 — Representations | The admin schema (histories, revisions in use and retired, open transitions); the create schema (no transitional concepts); the update descriptor on single-item reads; the read representation (deprecated flag, alternate shapes in use). |
| 6 — Facts | Accessors declared per item type and link, implemented per S/R revision, read by category decisions and transition guards; removal blocked while a fact's implementation reads the property. |
| 7 — Migrations | A migration as a definition, executed in bulk by admins; the same definition drives per-item recommendations; the gap advisory. |

Then §47 step 4: schema changes in changesets, impact analysis, sandbox preview.

## Open, to settle before building

Nothing open for Phases 1–2. Still open in §20.0, for later phases: cardinality modes, target widening, state
machine changes with items mid-flow, virtual properties, processes.
