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
- **Phase 2 agreed and started, 2026-12-04** (decisions 9–11). Benchmark baseline `phase2-baseline` taken first.
- **Step 2.1 done, 2026-12-04:** full build green (1,705 tests). migration `V1_0_0_2` (table
  `schema_structural_revision`; to fold at the phase's end). `StructuralDefinitions` (a type's or trait's property
  definitions, inherited included, and the test for a new revision, `tightens`); `StructuralRevisions.keepUp` runs
  in every schema batch: revision 1 for a new type or trait, the next revision for a tightening change (noted as
  `structure.revised`, key `structure:<id>`), and any other change kept in the latest revision's copy in place (so an
  item at the latest can set a new optional property). Tests: `StructuralDefinitionsTest` (7),
  `StructuralRevisionIntegrationTest` (7); two `SchemaHistoryIntegrationTest` expectations now include the
  `structure.revised` entry. Benchmark vs `phase2-baseline`: first run flagged "deep page / admin" +30.9% (its whole
  distribution shifted; nothing in 2.1 touches reads); the re-run gave +3.8%, all scenarios within ±11%. Most likely
  a different plan on that run's fresh data; watch that scenario in later comparisons.
- **Step 2.2 done, 2026-12-04:** full build green (1,708 tests). migration `V1_0_0_3`
  (`register_item.structural_revision`; to fold at the phase's end). `ItemCreateEntry.structuralRevision`, stamped
  by the coordinator in `prepare` with the type's latest (so every write path, processes and fixtures included,
  gets it); the register row carries it, and an update's swapped-in row copies it.
  `RegisterStoreReader.structuralRevision(itemId)`. `ItemStructuralRevisionIntegrationTest` (3). Benchmark vs `phase2-baseline`: all scenarios
  within ±10% (deep page / admin +6.9%, so the 2.1 spike was noise).
- **Step 2.3 done, 2026-12-04:** full build green (1,718 tests). Decision 12 agreed (implicit moves, no
  partial conformance, may stop short of the latest). `StructuralDefinitions.problems` (what keeps values from
  meeting a revision; values for properties that no longer exist are ignored); `StructuralRevisions.judge` (the
  latest revision from the item's own on that its values fully meet, else refused with the problems against its
  own revision, a property its revision lacks naming what the first revision that has it needs);
  `db.coordinator.ItemRevisions` (committed values, binary included, plus the diff) used by `PropertyValidator`
  (refusals, replacing the old check against the current schema) and by the coordinator, which stamps
  `ItemUpdateEntry.structuralRevision` on a move (register row takes it). `PropertyValues` holds the type checks
  and list-value comparison, shared with `PropertyValidator`. Creates and links unchanged. Tests:
  `ItemRevisionWriteIntegrationTest` (6), `StructuralDefinitionsTest` (+5); the old "required after creation"
  test in `MutationRequestProcessorIntegrationTest` removed (decision 12 replaces its rule). Benchmark vs
  `phase2-baseline`: within the +15% threshold everywhere; facets / user +14.4% (earlier runs +6.8%, +4.8%; 2.3
  touches writes only), so watch it in 2.4's comparison.
- **2.2–2.3 reworked onto the conformance register, 2026-12-04** (decision 13): migration `V1_0_0_3` now creates
  `register_item_conformance` (item, type, revision, judged-at schema revision) instead of a `register_item` column.
  `ItemCreateEntry`/`ItemUpdateEntry` carry `Conformance(revision, judgedAt)` (update: only when it writes
  properties); the coordinator posts it with the item's data (`ConformanceRegister`), locking the row and judging
  again when a promotion judged it against a newer schema revision; deletes remove the row.
- **Step 2.4 done, 2026-12-04:** full build green (1,723 tests). `StructuralRevisions` publishes
  `StructuralRevisionsMade` for item types with a new revision; `background.ConformancePromotions` (@Order(5))
  starts a pass per type (`conformance_promotion`, in `V1_0_0_3`) and works it a batch at a time: lock the batch's
  conformance rows, read their committed values (`RegisterStoreReader.committedValues`), judge each with
  `StructuralRevisions.judgeFor` (the same rule as writes), one `promote` update per revision reached, move the
  cursor, all in one transaction. Operations' Background work card lists promotion passes. Tests:
  `ConformancePromotionIntegrationTest` (4, incl. both race cases, checked to fail without the guard);
  `ClusterIntegrationTest` "a promotion a crashed node was working is finished by the others". Benchmark vs
  `phase2-baseline`: all within ±14%; facets / user +3.5% (2.3's +14.4% was noise).
- **Live check, 2026-12-04** (fresh DB, domain-1 + React UI): making `notes` required promoted the Book with notes
  to 2 and left the other at 1; on the latter, setting `subtitle` alone was refused with the gap ("…needs: 'notes'
  is required") and setting both moved it to 2; with a row held locked, Operations showed "Moving items up to
  revision 3: Book", which cleared once the pass finished.
- **Step 2.5 done, 2026-12-04:** full build green (1,727 tests). `ProjectedItem.conformance`
  (`ProjectedConformance`: revision, latest, gaps), set only on a single-item projection's top-level item and left
  out of the JSON otherwise. `db.ItemConformanceReader`: one query (`ConformanceRegister.standing`) when the item is
  at the latest; when behind, the gaps to the latest (`StructuralRevisions.gapsToLatest`), naming only properties
  the reader may read on that item. Category ids are read lazily, as before. Admin endpoint
  `GET /api/admin/schema/item-types/{id}/revisions` (latest, items behind, items per revision). UI: the item pane
  says when an item is behind and what it lacks; the item type's Structure tab has a Revisions card.
  `ItemConformanceReadIntegrationTest` (4); `SchemaViewUiTest` expects the Revisions card. Benchmark vs
  `phase2-baseline`: item with links +3.1% (admin and user), everything within +14%. Live: Book's Revisions card
  read "1 item behind… 3 (latest) 1, 2 1, 1 0"; the book at 2 showed "At revision 2 of its type; the latest is 3.
  'subtitle' is required", the one at 3 no notice; search results say nothing of revisions.
- **Phase 2 done, 2026-12-04.** `V1_0_0_2` and `V1_0_0_3` folded into the baseline on 2026-12-05
  (`schema_structural_revision` after `schema_revision`, `register_item_conformance` with the register tables,
  `conformance_promotion` with the background-work tables); local DB reset.
- **Phase 3 agreed, 2026-12-05** (decisions 14–19). Starting with 3.0.
- **Step 3.0 done, 2026-12-05:** full build green (1,732 tests). Baseline: `schema_tombstone` (kind, id, name,
  removed_at; key kind + id), kept by triggers on the ten schema element tables: AFTER DELETE records the tombstone
  (cascaded rows included), BEFORE INSERT refuses a tombstoned id of the same kind (the codebase's first triggers,
  chosen so cascades can't be missed). `SchemaTombstoneIntegrationTest` (5). Benchmark vs `phase2-baseline`: all
  within threshold; with links / admin +13.3% (+14.0% at 2.5; tombstones don't touch reads, so a drift to watch).
- **Step 3.1 done, 2026-12-05:** full build green (1,740 tests). `PropertyUsage.REQUIRED_ON_CREATE`
  (`requiredOnCreate()`: true for it and REQUIRED). Creates must supply it (an explicit null counts as missing):
  `PropertyValidator`, the guided assembly, creator roles' implied properties, the user schema's `required`.
  Conformance counts it as optional; `tightens` now treats any → REQUIRED as tightening, so closing the transition
  makes a revision. The ratchet: `StructuralDefinitions.cleared` (`Kind.CLEARED`, "'x' can't be cleared once set"),
  applied by `StructuralRevisions.judgeWrite` from the item's own revision (`ItemRevisions` passes before and after
  values). Link properties: the same rules from the current definition (`checkRequiredLinkPropertiesOnUpdate`). UI:
  "Required on create" in the usage picker; roles treat it as required. `RequiredOnCreateIntegrationTest` (6),
  `StructuralDefinitionsTest` +2. Benchmark vs `phase2-baseline`: all within threshold; with links / admin +13.2%.
  Live: set on Book's `region` in the property dialog (shown "String (required on create)", still revision 1); a
  create without it refused, a change allowed, a clear refused.
- **Messages aligned, 2026-12-05:** `PropertyValidator`'s messages dropped their "Property" prefix, matching the
  revision judge's ("'region' is required"); "must be set" is now "is required", "cannot" is "can't".
- **Step 3.2 done, 2026-12-05:** full build green (1,747 tests). `PropertyUsage.DEPRECATED`. A create can't set it
  ("'x' is deprecated and can't be set", in `checkRequiredProperties`, links too). The freeze:
  `StructuralDefinitions.writeProblems` (was `cleared`; adds `Kind.FROZEN`, "'x' is deprecated and can't be
  changed" for any set, change or clear), from the item's own revision; links from the current definition.
  Conformance counts it as optional; deprecating makes no revision. User schema: `UserPropertyView.deprecated`, never
  settable on create; the item pane shows it read-only. UI: "Deprecated" in the usage picker.
  `DeprecatedPropertyIntegrationTest` (6), `StructuralDefinitionsTest` +1. Benchmark vs `phase2-baseline`: all within
  threshold (with links / admin +10.2%). Live: Book's `title` deprecated in the dialog ("String (deprecated)", still
  revision 1); a create setting it and an update changing it refused, other edits fine; the edit form shows it
  read-only.
- **Step 3.3 done, 2026-12-05:** full build green (1,754 tests). `SchemaApplyingEvent` now carries the schema before
  and after and collects refusals (`refuse`); `SchemaService` refuses the batch once, naming every reason, and
  `removedProperties()` says what it removes. Roles (`RoleService`, as before, now via `refuse`), category pipelines
  (`PipelineService`: any `propertyId` in a pipeline), state machine guards and display label patterns
  (`PropertyReferenceCheck`: guards' `propertyName`, the SpEL pattern's identifiers, for each type that had the
  property and has no other of that name). `StructuralRevisionStore.dropRemovedProperties` (in `keepUp`) takes removed
  properties out of every revision's copy; register values stay. `AdminSchemaView.allProperties()`.
  `PropertyRemovalIntegrationTest` (7). Benchmark vs `phase2-baseline`: all within threshold. Live: removing Book's
  `region` refused while the display label named it ("Display labels still name what this change removes; change them
  first: Book's display label names 'region'."), then removed with the label changed in the same save; revision 1's
  copy holds only `title`; a `region` tombstone; Dune's register row still holds "APAC".
- **Step 3.4 done, 2026-12-05:** full build green (1,759 tests). Baseline: `schema_transition` (property, usage,
  opened_at; kept by `Transitions.keepUp` in each schema batch, ended when the usage changes) and `transition_sample`
  (property, item type, UTC day, items). `RegisterStoreReader.countItemsHolding`. Package `org.ntrloc.graph.transition`:
  `TransitionProgress` (per concrete item type that has the property: items still lacking it (required on create) or
  holding it (deprecated), of how many; stalled when open `ntrloc.transitions.stalled-after-days` (90) and no lower
  than the count then; ready to close when no item of any type is in the way; the last 90 days' samples),
  `TransitionSampler` (BackgroundTask @Order(20), one count per transition and type per day; gauge
  `ntrloc.schema.transition.items`), `TransitionAdminController` (`GET /api/admin/schema/item-types/{id}/transitions`,
  admins only). Operations shows "Counting today's transition progress" while counts are due. UI: a Transitions card
  in the item type's Structure tab. `TransitionProgressIntegrationTest` (5); `SchemaViewUiTest` expects the new card.
  A 3.2 test (`DeprecatedPropertyIntegrationTest`'s link case) found "role" by name across all links and sometimes
  took the seeded domain's; it now takes its own link's. Benchmark vs `phase2-baseline`: all within threshold (two
  earlier runs flagged different scenarios just over +15%: noise, nothing in 3.4 is on the read path). Live: Book with
  `region` required on create and `embargoed` deprecated: "2 of 3 items still lack it", "2 of 3 items still hold
  it"; once filled, `region` "Ready to close"; today's samples taken by the background task. The card refreshes on
  schema changes and background work, not on item writes.
- **Phase 3 done, 2026-12-05.** The one-button close comes with §47 step 4 (decision 19).
- **Phase 4 agreed, 2026-12-05** (decisions 20-24 and the write rules). The user plans a round of manual testing
  through scenarios once far enough along to judge how it feels; when isn't set yet.
- **Step 4.1 done, 2026-12-05:** full build green (1,764 tests). Baseline: `schema_structural_revision.link_type_id`
  (link types' revisions beside item types' and traits'; `StructuralRevisionStore.Owner`) and
  `register_link_conformance` (link, link type, revision, judged_at). `LinkConformanceRegister`; `LinkCreateEntry` and
  `LinkUpdateEntry` carry a `Conformance`; the coordinator concludes and posts it as for items, with the same race
  guard, and deletes it with the link. `LinkRevisions` judges a link write by the link's own revision;
  `PropertyValidator.checkLinkWrite` (names-only resolution, as for items) replaces the current-definition link
  checks (decision 16's interim). Gap messages name the element (`StructuralRevisions.Element`: "this link's revision
  1"). `LinkRevisionIntegrationTest` (6); removed `MutationRequestProcessorIntegrationTest`'s link test that refused an
  edit lacking a newly required property (the old rule; 2.3 removed its item counterpart). Benchmark vs `step-3.4c`:
  first run flagged "with links / user" +15.2% (a collection read; 4.1 touches no read path), a quiet rerun +4.1%,
  all within ±10%. Live: Product-Contributor with `role` made required: link type at revision 2; Le Guin's link
  edited in place (note) stays at 1; Austen's completed with a role moves to 2; a new link without a role refused.
- **Step 4.2 done, 2026-12-05:** full build green (1,769 tests). Baseline: `link_conformance_promotion`.
  `LinkRevisionsMade` (published by `StructuralRevisions.keepUp`), `LinkConformancePromotionStore`,
  `LinkConformancePromotions` (BackgroundTask @Order(6), right after items' promotion; same batch, cursor and lock
  rules as 2.4), `LinkConformanceRegister.lockBehind`/`promote`, `RegisterStoreReader.committedLinkValues`. Operations
  lists link passes ("Moving links up to revision N: Contributor.products / Product.contributors").
  `LinkConformancePromotionIntegrationTest` (4, both race cases); `ClusterIntegrationTest` "a link promotion a crashed
  node was working is finished by the others". That new test, running first, warmed the shared JVM enough that the
  existing recalculation crash test's node finished all 600 items before being caught mid-batch (a latent race,
  confirmed with a probe): it now uses 3,000 items, as the item promotion crash test does. Benchmark vs `step-3.4c`:
  run right after the build flagged "with links / user" +16.4% (as in 4.1), a quiet rerun +3.0%, all within ±8%;
  from now on the benchmark runs on its own after the build. Live: three links, two with a role; `role` made
  required; the pass moved those two to revision 2, Austen's stayed at 1.
- **Step 4.3 done, 2026-12-05:** full build green (1,775 tests). Baseline: `schema_cardinality_revision` (perspective,
  revision, schema_revision, min, max; NULL max: no limit). `CardinalityRevisionStore`, `CardinalityRevisions`
  (`keepUp` in each schema batch, after structural revisions): a raised minimum, a lowered maximum, or a maximum where
  there was none makes the next revision; anything else updates the latest in place; a perspective inherited from a
  trait or supertype keeps its id, so one set is shared; a new perspective with a minimum on types that already have
  items starts at revision 1 without it and revision 2 with it. Each new revision is logged as `cardinality.revised`
  (`cardinality:<perspective>`). `CardinalityRevisionIntegrationTest` (6). Benchmark vs `step-3.4c`, run on its own
  after the build: all within ±5% (item with links / admin -12.8%). Live: Product (with an item) and Contributor
  linked 0-5 / 1-n; lowering 5 to 3 made `contributors` revision 2; `products` (Contributor had no items) started at
  revision 1 with its minimum.
- **Step 4.4 done, 2026-12-05:** full build green (1,782 tests). the item's conformance row gains `cardinality` (JSONB, perspective id to
  revision; a perspective missing hasn't been judged yet, as when a type gains one from a trait, and is judged from
  revision 1). Choices made while building, for review:
  - **Judged as it posts, not concluded ahead.** A link write's effect on each end is judged at commit, holding the
    end's conformance row, against the committed links (`ItemCardinality.post`). A count depends on every write
    committed to the item, so a conclusion carried on the entry would need the race guard every time anyway. A new
    item is at the newest revision its count meets, per perspective, which is the latest (creates target the latest).
  - **Validation** (`ItemCardinality.judgeChange`), for an existing item's net change on a perspective: allowed when
    the count then meets the item's own revision or a later one (and moves it to the newest it meets). Adding past
    the latest maximum is always refused (the ratchet). Otherwise a removal short of the own revision's minimum,
    or an addition past its maximum, is refused with the existing messages ("Perspective 'products' requires a
    minimum of 1 link(s), but found 0"). An item that doesn't meet its own revision yet may move toward it.
  - **The minimum follows decision 18:** before promotion moves an item up to a raised minimum, its own revision
    decides, so it may still drop below it. The maximum ratchets whatever the item's revision, as agreed.
  - `CardinalityRevisionsMade` starts a `cardinality_promotion` pass (`CardinalityPromotions`, @Order(7)) per
    perspective, over the item types that have it; Operations shows "Moving items up to link count revision N:
    Product.contributors".
  `CardinalityConformanceIntegrationTest` (7). `ClusterIntegrationTest`'s two promotion crash tests failed in the
  first full build: the crashing node finished the whole 3,000-item pass (about 300 ms; measured) before the test's
  polling saw it mid-pass. They now hold one row halfway through the pass locked, as a write in flight would, so the
  node stops there with the earlier batches committed and is killed mid-pass however fast batches go (the middle is
  taken in the database's uuid order, byte by byte, not `UUID.compareTo`'s signed halves); 3 of 3 runs green.
  Benchmark vs `step-3.4c`, on its own after the build: all within +8% / -11%. Live: Product 0-5 contributors,
  Contributor 0-n products; P1 with 4 contributors, P2 with 2, one contributor unlinked. Max lowered to 3 and
  products' min raised to 1: the passes moved P2 and every linked contributor to revision 2; P1 and the unlinked
  contributor stayed at 1. Linking a 5th contributor to P1 was refused ("allows a maximum of 3 link(s), but found
  5"); removing a contributor's only link was refused ("requires a minimum of 1 link(s), but found 0"); deleting one
  of P1's contributors left it at 3 and moved it to 2; linking the unlinked contributor to P2 moved it to 2.
- **Step 4.5 done, 2026-12-05:** full build green (1,789 tests; run again after the link view fix). Going-forward cardinality (decision 20) and transitions that count links and
  items. Choices made while building, for review:
  - **Two settings per perspective**, `minimum_on_create` and `maximum_going_forward` (`schema_entity_link_perspective`;
    in the admin schema, the mutations and the link editor as "Minimum for new items only" / "Maximum stops new links
    only"; a setting without its limit is dropped). New items meet both limits as before.
  - **Revisions judge the binding limits:** a minimum on create binds no existing item, nor does a maximum going
    forward, so setting either updates the latest revision in place (decision 6), and making it apply to every item
    (closing the transition) is a tightening, a new revision, after which promotion moves the items that meet it.
    `schema_cardinality_revision` keeps both flags; `Revision.metBy` applies them.
  - **The minimum on create is a ratchet,** taken from the item's own revision as required on create's is (decision
    18): no removal leaves an item below it; an item below it may gain links. The maximum going forward needs nothing
    new: adding past the latest maximum was already always refused (4.4).
  - **Transitions generalized:** `schema_transition` has an id and a property or a perspective (one of the two, each
    cascading) and a kind (`TransitionKind`: required on create, deprecated, minimum on create, maximum going forward).
    `transition_sample` is per transition and scope (an item type or a link type), counting `remaining`. A link
    property's transition counts links (lacking or holding it) per link type, shown on each end's item type through
    its own perspective ("contributors: role"); a perspective's counts items below the minimum or over the maximum per
    item type. The metric is now `ntrloc.schema.transition.remaining`, by scope, subject and kind.
  `GoingForwardCardinalityIntegrationTest` (7); `TransitionProgressIntegrationTest` follows the renamed fields.
  Benchmark vs `step-3.4c`, on its own after the build: all within +9% (a slight upward drift across scenarios; 4.5
  touches no read path). Live: Product 0-5 contributors with an optional `role`; P1 with 4 contributors (2 with a
  role), P2 with 1, P3 none. In the link editor, minimum 2 for new items only and maximum 3 for new links only (each
  switch shows only once its limit is set): no new revision; the Transitions card showed "2 of 3 items still have too
  few links" and "1 of 3 items still have too many links". A new product without 2 contributors, a 5th contributor on
  P1, and removing P2's only link were refused; removing one of P1's links (the maximum's transition then "Ready to
  close") and linking one to P3 went through. `role` made required on create: "contributors: role, 2 of 5 links still
  lack it" on Product, "products: role" on Contributor. Making the maximum apply to every item made revision 2, and
  the pass moved all three products to it. The link view's label first ran into the target's box (measured: the label
  2px below the box's top, across it); going-forward notes now sit on their own line held to the arrows' width.
  A schema batch with a property missing its type answers 500 (a NullPointerException), not 400: older than this
  work, noted for a later fix.
- **Step 4.6 done, 2026-12-05:** full build green (1,796 tests). Behind, in reads, for links. Choices made while building, for review:
  - **The item:** `ConformanceRegister.standing` (still one query) also returns the perspectives on which the item's
    cardinality revision is below the latest (one not yet judged isn't counted). `ProjectedConformance.perspectives`
    lists them (perspective name, revision, latest, and what the latest asks, e.g. "the latest allows at most 3
    links"; null when the item already meets it and moves up shortly), left out of the JSON when empty. No link counts:
    the reader may not see every link. A perspective is listed only for a reader who may read an item type at its far
    end, as its links are.
  - **Its links:** each projected link of the single item (not deeper ones) that's behind its link type's latest
    carries a `ProjectedConformance` (revision, latest, gaps naming only link properties the reader may read from this
    item); links at the latest carry none, and the field is left out. One query for all the item's links
    (`LinkConformanceRegister.standings`); values and gaps are read only for links behind.
  - **Collections** are unchanged (decision 11).
  - **Admin:** `GET /api/admin/schema/item-types/{id}/revisions` adds, per perspective of the type, its cardinality
    revisions (limits, going-forward flags) with how many of the type's items are at each, behind, and not judged yet;
    and per link type it has a perspective onto, the link type's revisions with link counts. The Revisions card shows
    both under the structure's table; the item pane says when the item's links are behind on a perspective, and under
    each link behind, its revision and gaps.
  `LinkConformanceReadIntegrationTest` (7; it waits for the promotion passes where a link or item that already meets
  the latest would otherwise still be read as behind). Benchmark vs `step-3.4c`, on its own after the build: the first
  run gave item with links +12.5% (admin) and +11.2% (user), everything else within +9%; a rerun gave +6.6% and -4.5%.
  The one added query (the links' standings) was a real, small cost on that read. Folded away the same day (user's
  suggestion, option 1 of two): `LinkSelection.standings`, set only by the single-item read for its own links (never
  nested ones, never collections), adds `register_link_conformance` and the link type's latest revision to the existing
  link query (`RegisterStore.links`); `LinkRow.standing` carries it, and a link that's behind brings its standing and
  raw values in `ProjectedLink.behind` (never in the JSON, like `createdByUserId`), from which `ItemConformanceReader`
  judges its gaps without a further query. `LinkConformanceRegister.standings` removed; `ProjectedUserInfoEnricher`
  keeps both fields when it rebuilds links. Full build green (1,796); benchmark `step-4.6c` vs `step-3.4c`: item with
  links -3.9% (admin), -8.1% (user), everything within +7%. Live: the link still behind carries its gaps, the others
  nothing; no `behind` key in the JSON; collection links have no `conformance`. Live: Product with 4 contributors (2 with a role); maximum lowered to 3
  and `role` made required. The item pane said "Its contributors links are at revision 1 of 2: the latest allows at
  most 3 links.", and under each of the 2 links without a role "This link is at revision 1 of its type; the latest is
  2. 'role' is required"; the links with a role said nothing. The Revisions card listed "contributors: how many links"
  (2 (latest) 0-3: 0 items; 1 0-5: 1 item) and "contributors: link properties" (2 links at each). Removing a role-less
  link left the product with 3: its perspectives entry went, and one link stayed behind.
- **Phase 4 done, 2026-12-05.**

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
12. **Moving up is implicit, and all or nothing** (user, 2026-12-04): clients never ask for a move. An item
    conforms to a later revision only when all its properties do; there is no partial conformance. So an item
    can't take a property (optional included) that its own revision doesn't have unless the write leaves it fully
    conforming to a revision that does, in which case the write moves it there. A write always leaves the item at
    the latest revision its properties fully conform to, which may be one in between (at 3 while the latest is 4).
13. **A conformance register; no conformance history** (user, 2026-12-04). An item's current revision lives in a
    conformance register (one row per item), not on its data row. A create or a property write carries its
    conclusion (revision, and the schema revision it was judged against) on its own item-ledger entry, and posting
    it updates the conformance register in the same transaction. Promotion (step 2.4) is set-based updates of the
    conformance register alone, with no per-item record: what admins need is current conformance and how many
    items are behind, not its history. Supersedes the separate conformance ledger of schema evolution notes §5.7.
    A posting judged against an older schema revision than the conformance register's row is judged again, for
    that item, as it posts, so a promotion that raced a write never leaves an item above what its values meet.
14. **A removed property's values stay in the register** (user, 2026-12-05): nobody can see them, so no pass
    clears them. They must never resurface, so an id is never reused: decision 17.
15. **Removal works like a foreign key** (user, 2026-12-05): a property can't be removed while anything refers to it
    (roles, category pipelines, state machine guards, display label patterns, later facts). The refusal names them.
16. **Link properties take the new usages' write rules now** (user, 2026-12-05); link conformance waits for Phase 4.
17. **Ids stay UUIDs; removed elements leave tombstones** (user, 2026-12-05): one tombstone record per kind
    (item type, trait, property, ...), since ids of different kinds never meet. An id that has a tombstone can't be
    given to a new element of that kind, whoever supplies it.
18. **Write rules come from the item's own revision** (user, 2026-12-05): an update is checked against the
    constraints of the revision the item conforms to, ratchet (required on create) and freeze (deprecated)
    included. Example: `region`, optional, is made required on create; that updates the latest revision (3) in
    place. A Book at 3 can no longer clear it. A Book still at 2 (say it lacks `subtitle`, required from 3) may,
    since at 2 `region` is plain optional, until it reaches 3.
19. **Transition progress belongs to the schema configuration** (user, 2026-12-05), not Operations: how many items
    still stand between a property and its transition's end. At zero, one button closes the transition, by
    starting a changeset holding only the change that completes it. That button needs schema changes in
    changesets, so it comes with §47 step 4; Phase 3 shows the progress and "ready to close".
20. **Going-forward cardinality forms** (user, 2026-12-05, Phase 4): "minimum on create" (new items need the link;
    existing ones conform without it) and "maximum going forward" (over-limit items keep their links but can't add
    more), each a transitional setting that opens a transition, like the Phase 3 usages. Retroactive cardinality
    changes stay possible and make revisions.
21. **Widening a target makes no revision; narrowing would** (user, 2026-12-05): widening invalidates no link, so the
    latest perspective revision is updated in place (decision 6). Narrowing or changing a target sideways is a new
    link type (§20.0).
22. **Per-link facts belong to the link; per-side facts belong to the item** (user, 2026-12-05, worked through with
    Product-Contributor and a newly required `role`). A link's property values are facts about that link: link types
    have revisions (a complete copy of their property definitions, the same "tightens" test as item types), and
    each link stands at the newest revision its values meet. How many links an item has on a perspective is a fact
    about that item's side. Contracts follow the same split (Phase 6): link terms are implemented per link revision,
    relationship terms per side revision, so a product whose links are at different revisions is never seen through
    one lens for some and another for others.
23. **An item's relational conformance is its cardinality, per perspective** (user, 2026-12-05). Targets can't put
    an item behind (decision 21; a narrowed target is a new link type). The item's one row in the conformance
    register holds its structural revision and its cardinality revision per perspective, under one `judged_at`
    (answers the user's question: one conformance record per item). A link's values never hold back an item, so
    nothing couples the two ends through link data. "This product's links lack `role`" is worked out from its links.
24. **Links have their own conformance register** (user, 2026-12-05, option b over working it out on demand): link,
    link type, revision, judged-at, kept exactly as items' is (decision 13): a link create or update carries its
    conclusion on its own ledger entry, posting records it with the same race guard, and a background pass promotes
    links after a new link-type revision. Counts per revision stay cheap, and Phase 6 implementations can find each
    link's revision directly.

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

**Read performance, from Phase 2 on** (user, 2026-12-04): Phase 2 starts changing behaviour, so the projection
benchmark is run against a named baseline after every step, to spot unintended effects early. Baseline:
`phase2-baseline` (Phase 1 done, before any Phase 2 code). Each step's result is noted in Progress.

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

## Phase 3 — Usages and transitions (agreed 2026-12-05)

Write rules come from the item's own revision (decision 18). Link properties take the same write rules
(decision 16). Cardinality "from now on" moves to Phase 4, with link cardinality's range plus a mode.

| Step | What | Checkpoint |
|---|---|---|
| 3.0 | **Tombstones** (decision 17) for each schema element kind: item type, trait, property, property group, link, perspective, controlled list, state machine, state, transition. Deleting one records its tombstone in the same transaction; creating one with a tombstoned id is refused. | Integration per kind |
| 3.1 | **Required on create.** A create must supply it; an update can't clear it once set (the ratchet); for conformance it counts as optional. Optional or required → required on create updates the latest revision in place; required on create → required makes a new revision. | Integration; UI in the running app |
| 3.2 | **Deprecated.** A create can't set it; an update can't set, change or clear it (the freeze); its values stay readable. Deprecating, or undeprecating to optional, makes no revision. | Integration; UI |
| 3.3 | **Removal like a foreign key** (decision 15): refused while roles, category pipelines, state machine guards or display label patterns refer to it, naming them. The removed definition leaves every revision's copy; its values stay in the register (decision 14). | Integration |
| 3.4 | **Transition progress** in the schema configuration (decision 19): per property in transition, items still lacking it (required on create) or holding it (deprecated), the transition's age, a daily count sample for the trend, a stalled flag (default: no progress in 90 days), "ready to close" at zero; counts emitted as a metric. | Integration; UI in the running app |

## Phase 4 — The relational axis (draft steps, for review)

Decisions 20-24. Benchmark baseline: `step-3.4c`, the last Phase 3 run (same code as before Phase 4, quiet machine).
A separate `phase4-baseline` run was taken while code was being compiled alongside it and came out noisy (one
scenario +25% against the unchanged code), so it was set aside.

Write rules (agreed, user, 2026-12-05; worked through with Product-Contributor, where no rule could fill `role`):
- A new link must meet its link type's latest revision, and leave neither end over its perspective's latest maximum.
- Link property writes follow decision 12, per link: judged by the link's own revision; editing an incomplete
  link without completing it is allowed; setting what its revision lacks is a move, allowed when the link then
  fully meets a later revision. Required on create and deprecated take their rules from the link's own revision
  (replacing decision 16's interim).
- A lowered maximum always ratchets: an item over it can lose links but never gain one past the latest maximum,
  whatever its own cardinality revision.
- Removing a link is allowed unless it leaves the other end below its minimum; the refusal says so ("this would
  leave Contributor X with no products").
- Nothing fills a missing value in for anyone: no defaults; the gaps stay visible.

| Step | What | Checkpoint |
|---|---|---|
| 4.1 | **Link revisions and the link conformance register** (decisions 22, 24). Link types get revisions in `schema_structural_revision`; `register_link_conformance`; link create and update ledger entries carry their conclusion; posting records it, with Phase 2's race guard; link property writes judged by the link's own revision. | Integration: a tightened link property makes a revision; edits in place; a move; a refusal naming the gap |
| 4.2 | **Link promotion:** Phase 2's pass, per link type, shown in Operations. | Integration, and a node killed mid-pass |
| 4.3 | **Cardinality revisions per perspective** (decision 23): a raised minimum or lowered maximum makes one; widening makes none (decision 21). A perspective declared on a trait or supertype has one set, shared by every type with it. A new perspective with a minimum, on a type that has items, starts with a revision without the minimum. | Integration |
| 4.4 | **Items record a cardinality revision per perspective** in their conformance row; link writes judge both ends' counts (the ratchet, other side's minimum); promotion per perspective. | Integration: over-limit item can drop not add; the minimum refusal |
| 4.5 | **Going-forward cardinality** (decision 20), and transitions that count links (lacking or holding a link property) and items (below a minimum on create, over a maximum going forward). | Integration; UI |
| 4.6 | **Behind, in reads:** single-item conformance adds cardinality gaps per perspective; each projected link that's behind carries its own annotation; only what the reader may see; collections unchanged (decision 11). Admin: link types' and perspectives' revisions with counts. | Integration; benchmark; UI in the running app |

## Later phases (outline)

| Phase | What |
|---|---|
| 5 — Representations | The admin schema (histories, revisions in use and retired, open transitions); the create schema (no transitional concepts); the update descriptor on single-item reads; the read representation (deprecated flag, alternate shapes in use). |
| 6 — Facts | Accessors declared per item type and link, implemented per S/R revision, read by category decisions and transition guards; removal blocked while a fact's implementation reads the property. |
| 7 — Migrations | A migration as a definition, executed in bulk by admins; the same definition drives per-item recommendations; the gap advisory. |

Then §47 step 4: schema changes in changesets, impact analysis, sandbox preview.

## Open, to settle before building

Nothing open for Phases 1–2. Still open in §20.0, for later phases: cardinality modes, target widening, state
machine changes with items mid-flow, virtual properties, processes.
