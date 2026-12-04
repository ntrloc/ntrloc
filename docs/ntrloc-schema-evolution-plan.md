# ntrloc Schema Evolution — Plan of Attack

Status: draft plan, 2026-12-04, for review. Built on `ntrloc-conformance-discussion-notes.md` §20.0 (the
consolidated position, 2026-11-30) and §47 (order of work). `ntrloc-schema-evolution-design-notes.md` stays the
earlier record; where it and §20.0 differ, §20.0 holds (design notes §0.6).

## Scope and order

§47's step 3: **the schema-evolution core, in live**. Schema changes are still made directly in live, as today;
step 4 moves them into changesets, with impact analysis and sandbox preview. One axis and one concept at a time:

1. Groundwork: schema history, the schema revision, and the edit rule that needs no versions.
2. The structural axis (S): versions and revisions per item type; items record theirs; promotion.
3. Property usages and transitions: required on create, deprecated, removal.
4. The relational axis (R), per perspective.
5. Schema representations: the create schema, the update descriptor, the read representation.
6. Facts (contracts): accessors with implementations per version, read by pipelines and guards.
7. Migrations: definitions, bulk execution, per-item recommendations.

## Decisions this plan rests on (§20.0, agreed)

- **The goal:** let the schema change over time with tools that make it less painful (no downtime, no user
  blackouts), never so far that the system becomes overly complicated. Blast radius and conceptual complexity
  decide. No split-brain: an item is never seen through one revision for some things and another for others.
- **One item, one revision, per axis.** Structural (S: property definitions) and relational (R: link
  definitions, per perspective). Within an axis, a shape change makes a **version** and a constraint change a
  **revision**. The revision test: does the change make an already-valid request invalid? The version test:
  shape.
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
- **Categories transcend item versions;** category decisions and state machines read current definitions.

## Standing rules

As in the changesets plan: a plan agreed before a step changes behaviour; services and stores per
`ntrloc-architecture-rationalization.md` §2; `mvn -B clean install` from the repo root before a step is done, the
user commits; no faking in tests; review in the running system at each checkpoint; the projection benchmark
before and after any step that touches the read path; background work visible in Operations; no internals in
HTTP responses.

## Where things stand (2026-12-04)

- Schema mutations (`SchemaService.applyMutations`) change the `schema_*` tables in place. Nothing records them:
  the live changelog covers users, groups, roles, categories and pipelines only. There's no schema revision.
- Items record no version. The register keys property values by property id, so a removed property's values
  can't resurface under a new property of the same name.
- Property usages are `OPTIONAL` and `REQUIRED` only (deprecated was removed in `cf880ee`; it comes back, §47).
- **The helpdesk failure is still there** (design notes §7): an update is checked against the item's resulting
  state, so an edit that doesn't touch a newly required property is refused while the item lacks it.
- Link cardinality is checked only on writes that change a link count: forward-only, as intended.
- Already built and reused here: the live changelog (`config_change_log`), cursor-based background passes
  (step 5.6), the Background work card, changeset element versions (§51).

## Phase 1 — Groundwork

| Step | What | Checkpoint |
|---|---|---|
| 1.1 | **Schema history.** Every schema mutation appends to the live changelog, in the same transaction, one entry per element changed (`item-type:<id>`, `property:<id>`, `link:<id>`, `perspective:<id>`, `controlled-list:<id>`, `state-machine:<id>`, ...), with before and after. Open changesets hear of schema changes as notices, like any live change. | Integration: each mutation kind is logged once, with its element; a rejected batch logs nothing |
| 1.2 | **The schema revision.** One per applied batch of schema mutations (UTC milliseconds, strictly increasing), recorded with its changelog entries and returned by `/api/schema`. Nothing reads it yet besides clients. | Integration |
| 1.3 | **The edit rule without versions.** An update is checked for what it changes: it can't clear a required property or set a disallowed value, but an item that already lacks a required property can still be edited otherwise. Creates still check everything. Matches "edits in place are lenient" for every item until versions exist. | Integration: the helpdesk case, and clearing a required value is still refused |

## Phase 2 — The structural axis (outline; steps to be detailed once Phase 1 is agreed)

- Classify each schema change against an item type: shape (new S version), constraint tightening (new S
  revision), or neither (loosening, names, descriptions: schema revision only).
- Record each item type's S history with a snapshot of its property definitions per revision, so conformance to
  any revision can be judged.
- Items record their S (register and ledger). Creates are at the latest.
- Edits in place are judged against the item's own revision (replacing 1.3's interim rule); writing what its
  revision lacks is a move, refused with the gap shown unless the item then fully conforms to the latest.
- Promotion after a change: a background pass (5.6's machinery) moves each item to the newest revision it fully
  meets; also on the write that completes it.
- Projections annotate only items that are behind (§34).

## Later phases (outline)

| Phase | What |
|---|---|
| 3 — Usages and transitions | Required on create and deprecated; removal = never existed (blocked while referenced); transitions listed in Operations with counts, trend and age; the closing step suggested as a changeset. |
| 4 — Relational axis | R per perspective, recording only the perspectives where an item is behind; link property values count toward both ends; cardinality as one range plus a mode (open). |
| 5 — Representations | The admin schema (histories, revisions in use and retired, open transitions); the create schema (no transitional concepts); the update descriptor on single-item reads; the read representation (deprecated flag, alternate shapes in use). |
| 6 — Facts | Accessors declared per item type and link, implemented per S/R version (patches), read by category decisions and transition guards; removal blocked while a fact's implementation reads the property. |
| 7 — Migrations | A migration as a definition, executed in bulk by admins; the same definition drives per-item recommendations; the gap advisory. |

Then §47 step 4: schema changes in changesets, impact analysis, sandbox preview.

## Open, to settle before building

1. **Where schema history lives:** the live changelog (`config_change_log`, one history for all configuration;
   recommended) or a separate schema ledger (design notes §5.5).
2. **Step 1.3 now, or wait for versions?** It fixes the helpdesk failure at once, and Phase 2 replaces it with
   the per-revision rule.
3. **Items that exist when versions arrive:** today's definitions become each type's S 1.0. Items that fully
   conform are at 1.0. Those that don't (e.g. missing a property required after they were created) have no
   revision to be at: recommended, an explicit "before 1.0" (edits lenient, promoted to 1.0 once they conform).
4. **Notation:** "version" already names changeset element versions (§51, opaque tokens). Proposed: "S 1.4",
   "R 2.1 (covers)" for items' axes; schema revisions as timestamps.
5. **Order of the later phases,** in particular whether facts (6) should come before the relational axis (4),
   since shape changes on properties lean on them (`isEmbargoed()` = `status` if present, else `embargoed`).
6. Still open in §20.0 and not needed for Phases 1–2: cardinality modes, target widening, state machine
   changes with items mid-flow, virtual properties, processes.
