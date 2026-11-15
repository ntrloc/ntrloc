# ntrloc — Conformance Discussion Notes

> **Working notes, started 2026-11-13.** A fresh pass at schema/item conformance, from the problem up.
> Earlier notes (`ntrloc-schema-evolution-design-notes.md`, incl. its §0 review) are consulted only where
> they earn their place; nothing there is assumed to carry over. **Agreed** is settled; **Proposed** is put
> forward, not yet confirmed; **Open** is undecided.

## 1. Why conformance matters

**Agreed.** Any solution has to address all of these:

1. **Things that read data act on it:** marker decision pipelines, transition guards, processes,
   decision tables, queries and sorts, UI forms. Data of an unexpected shape gives wrong or undefined
   results; with markers, wrong access.
2. **The schema is a promise to people:** a rule like "every product has a cover" is relied on in
   reports, decisions and downstream systems, whether or not code notices it's broken.
3. **Writes have to be decidable:** editing an item that doesn't meet the current definition needs a
   defined answer (can it be saved, what must be fixed first).
4. **Outside consumers have a contract:** API clients and integrations break or misbehave like internal
   readers, and ntrloc can't see or fix them.
5. **Knowing the state of your data:** how far it is from what's now required, and the trend.

**Agreed.** Almost any schema change can affect conformance, not just narrowings: a widening leaves data
valid against the definition but can break whatever relies on the old shape. Conformance is about data
against what is relied on, not only against the definition.

## 2. The problem

**Agreed.** The schema has to change while data exists and live traffic keeps flowing. Every consumer of
the data, inside ntrloc and out, must keep behaving predictably. People must be able to see and close the
gap between the data they have and the data they now require. All of this happens:

- **without taking the system offline;**
- **without off-hours data migrations;**
- as far as possible, with admins and UAT partners **seeing the effect of the change, and of any
  migration, on production before it serves live traffic.**

Consequences:

- Migration work, where a change needs it, runs online: alongside live traffic, in small batches,
  throttled, pausable, resumable, coping with live writes to items before and after it reaches them.
- Mixed data (some fitting the new schema, some not) exists at some point; the question is who sees it.
- Preview covers three things: the schema change, what a migration does to the data, and the effect of
  both on what the system decides (markers, access, guards, processes).

## 3. Who sees the change

**Agreed (the intent).** Consumers don't see the change happening at all — not the new schema, not
partly-migrated data — until a point the admins specifically agree to. Until then live serves the old
schema and the old data unchanged.

## 4. Data that can't be migrated

**Agreed.** After the switch, data does **not** have to conform to the new schema. Admins can agree to a
switch knowing some items won't fit.

**Agreed (why).** Most systems act as if data definitions never change. That pushes the reality onto
admins (ad-hoc migrations) and users (locked out while they run), and the migrations often invent dummy
values so records *appear* to conform. That data is tainted: fabricated only to satisfy a constraint.
ntrloc doesn't do that. Stored data is a truthful record of what was known; a value nobody knows is not
supplied to make an item fit. (Same principle as schema evolution notes §1, which still applies.)

**Agreed: the main benefit.** Fabrication happens because systems force mass migrations; remove the
force and the reason to fabricate goes with it. Example: Lightbox v2 makes `approved` (boolean)
required; item ab1f4 has no value. Setting it to `false` to make it "conform" would claim a decision
nobody made. ab1f4 stays v1 until someone supplies the real value, and then moves up to v2.

**Agreed: the goal is still full conformance, eventually.** Supporting older versions doesn't change
that the end goal is everything conforming to the latest version; "eventually" is the operative word.
People bring data up at whatever pace makes sense to them. An item records the newest version it meets
(once ab1f4 has `approved: true` it's v2, though it would also satisfy v1), and never moves back down.

**Agreed (2026-11-13): migrations can't be avoided completely, and aren't the enemy.** Example:
Lightbox v2 makes `publishable` required (a narrowing, so a new version). The admins talk to the users
and everyone agrees to backfill `false`. The system should let them create a migration that runs in
batches and sets `publishable` to `false` wherever it's null. This is normal and sooner or later
unavoidable. What ntrloc removes is the *downtime*: the migration runs in the background without
affecting live traffic.

**Proposed: an agreed backfill isn't fabrication.** Fabrication is a value invented only to satisfy a
constraint, with nobody deciding what it means. An agreed backfill is a decision ("no value means not
publishable"), made by accountable people, recorded. The ledger should attribute each backfilled value
to the migration (and who approved it), so it stays distinguishable from a per-item decision.

**Consequence.** Non-conforming data is a normal, lasting state after a switch, not a transient one.
Points 1 and 4 (§1) have to be met for it: consumers must behave predictably for items that don't fit
the current schema.

## 5. Writes to existing items: the admins choose

**Agreed.** New items must meet the current schema. What a write to an *existing* item must meet is the
admins' choice; ntrloc can't assume their intent.

Example: `SystemInfo` originally had no vendor fields; thousands of items were created. Years later the
admins add vendor properties and make them required. New SystemInfo items can't be created without them.
For the old items, either:

1. **Lenient:** people may still update old items without supplying the new values. Conformance to the
   latest schema isn't mandated yet. (Avoids the helpdesk failure: in a real product, required vendor
   fields blocked corrections to stale contacts, so people stopped correcting anything and the data got
   worse — schema evolution notes §2.3.)
2. **Strict:** any update to an old item must supply the new values. The admins use people's need to
   update something as the moment they must complete the rest. Appropriate in some cases; highly
   situational.

**Agreed (the result).** Either way, data is brought into conformance gradually rather than all at once,
and the values are supplied by real people making real decisions, with an audit trail of who supplied
what. Nothing is fabricated.

## 6. Versions, and who governs an item

**Agreed.**

- **Lenient and strict are settings on a version of the item type.** Creating V2 doesn't close V1:
  admins can say "V1 items can still be updated in place", and later remove that, so any update to a V1
  item must bring it to V2. The same thing, scheduled by the admins, covers "lenient now, strict later".
- **Lenient never permits a downgrade.** It only means "a newer version exists, but you don't have to
  bring this item up to it". A write can't leave an item conforming to an older version than it did, and
  can't make it worse along what the newer version tightened.
- **Consumers are versioned and bound to item type versions.** Processes (and decision tables) are
  versioned and mechanically bound to the schema; the same goes for state machines and the rest. A type
  change that creates V2 may need a V2 of each consumer working on that type to stay compatible.
- **An item is governed by the consumers of its own version.** Only V1-compatible processes, state
  machines etc. act on V1 items; once an item is brought to V2, the V2 ones apply, not V1.

**Pinned.** Granularity of lenient/strict (per version, per requirement, ...). Come back to it once the
rest settles.

## 7. Writers of older versions: visibility

**Agreed.** Integrations that can't send new values are a change-management problem ntrloc can't solve on
its own. What ntrloc can bring is operational visibility: **who is still writing older versions, and at
what rate**, in OpenTelemetry data, ntrloc's operations screen, or both.

Example: SystemInfo V2 is created and V1 left writable. Other groups are told they have two months to
send V2-conformant data. A month before closing V1 writes, the admin finds who is still writing V1,
reminds them, and keeps tracking their V1 writes until the close.

**Proposed.**

- Per writer (user, token, service account; client where known), per type version: writes that leave an
  item on an older version, over time. Creates are always latest, so they don't count.
- **"Would be refused if V1 closed now":** the count that matters for the close decision. A write to a V1
  item that brings it to V2 doesn't count.
- Before closing, a preview: which writers' recent writes would have been refused.
- **A writer is a principal.** The ledger's `created_by` (the user) is enough. User-guide guidance:
  integrations get their own **system integration accounts**, distinct from real people, so each
  integration is its own writer.
- **Metrics tag by writer** (`ntrloc.writes.older_version`, tagged with item type, version, writer, and
  whether the write would be refused if the version closed). A tag value per integration account is a
  small, bounded set; people are one `interactive` value, since a tag per person is unbounded. Per-person
  detail stays in the ledger; trace spans can name the exact principal and item at no series cost.
- **Open:** how ntrloc tells an integration account from a person. `security_user` has no account kind
  today.

## 8. Work in progress when an item moves to a newer version

**Agreed.** Often there's no problem. A V1 item in state S4 can be brought to V2 if V2 is bound to the
same state machine version, or to a different one where S4 is still a valid state.

**Open.** The hard case: an item in a state that no longer exists in the newer version's state machine.

**Proposed.** Treat the item's state as one more part of conformance. An item whose state isn't valid
in V2's state machine doesn't conform to V2, just like a missing required property. The same rules then
apply:

- It stays V1 and is governed by V1 consumers. Under lenient, it carries on as before.
- It comes up to V2 when a real decision puts it in a valid state: a V1 transition into a state V2
  also has (along with anything else V2 requires, under strict).
- Or the admins declare a mapping (old state → new state) as part of the change: an admin decision,
  recorded, previewable, not fabricated. Open: whether a mapped move runs entry effects and guards, or
  only relocates.
- **A stuck item can be found before the change:** an item in an old state from which no V1 transition
  leads to a state valid in V2 can never come up except by a mapping. Under strict it also can't be
  updated at all. The draft can find these mechanically and list them.

**Agreed: the proposal above has a real chicken-or-egg problem.** A user has the V2 data, but the item
can't become V2 because it's in a state V2 lacks; it can only change state through V1 transitions, and
none lines it up for V2. The user is stuck, not for lack of information but because of how the versions
fit together. The state-as-conformance framing is in doubt.

**Open: ways out** (not yet weighed):

- **Bridge transitions:** the newer state machine declares transitions from old states into its own,
  with guards and permissions like any transition. Moving an item up is then a real transition by a real
  person, in the same write as the V2 data.
- **Refuse to create the trap:** applying a change that leaves any old state with no route into the new
  version (no shared state, no bridge, no mapping) is a consistency finding. Since it's mechanical, the
  trap can be ruled out rather than detected afterwards.
- **Decouple state from type version:** an item records its type version and its state machine version
  separately; V2 data can sit in a V1 state until the item moves. Removes the deadlock, but an item is
  then governed per consumer rather than by one version.

**Proposed: compatibility at the granularity of elements, not whole consumers.** Example: type T, state
machine S with S1, S2, S3. An item is V1, in S1. V2 changes the guard on entering S2. The item can still
be promoted to V2: S1 is compatible with both V1 and V2, so nothing blocks it; from then on, a move into
S2 is measured against V2's guard.

- What matters for promotion is **what the item is now** (its current state, values, links), not the
  parts of its consumers it hasn't reached.
- **How the item got here isn't re-checked.** If V2 adds a guard on entering S1, an item already in S1
  isn't judged by it, just as stored values aren't re-validated against rules made after they were written.
- The deadlock (above) shrinks to its real size: it exists only for an item whose **current** state V2
  lacks, not for any change to a state machine.
- **Open:** whether the same holds for a running process instance (its current position and the
  bindings in play there, not the whole process).

**Worked example (Lightbox).** v1: `publishable` optional; Approval = REQUESTED → REVIEWING →
APPROVED / DENIED (DENIED → REQUESTED). v2: `publishable` required; Approval = REQUESTED → EDITOR REVIEW
→ LEGAL REVIEW → APPROVED, each review with its own DENIED state back to REQUESTED. Item ab1f4: v1,
REVIEWING, no `publishable`.

**And it gets worse:** what if `publishable` is read-only to users, writable only by the state machine?

- Whether ab1f4 can ever reach v2 then depends on what **v1's** transitions write. If v1's
  REVIEWING → APPROVED sets `publishable`, there's a route (APPROVED exists in v2). If only v2's machine
  writes it, there's none: v2 data can only come from v2's machine, which only governs v2 items.
- Either way it's decidable from the definitions: for each old state, is there a route through acts
  available to a v1 item to a state v2 has, with v2's requirements written along the way?
- **Same state, different meaning.** v1's APPROVED means editor-approved; v2's means editor- and
  legal-approved. Promoting a v1-APPROVED item into v2's APPROVED would claim a legal review that never
  happened: fabrication, of a decision rather than a value. A shared state isn't automatically a safe
  route.

Running process instances: not discussed yet.

## 9. What state machines are for (open)

Raised by the deadlock (§8). A radical thought, not a proposal: what if state machines were completely
independent of an item's core data? To test it, first: what value do state machines bring?

- **User's concrete case:** Jira-like story and subtasks, each with states (Open, In progress, Closed);
  the story's transitions depend on its subtasks' states.
- **Candidates (not yet discussed):** a constrained lifecycle (only defined moves); authorization on
  acts, per transition; guards on moves; effects (processes) on transitions; a shared, queryable phase
  (facets, markers); a history of what happened; coordination across linked items (the Jira case).

**User's framing (2026-11-13):** what could the system *not* do without state machines? If all a state
machine does is manipulate properties and links, it's a "macro": a guided, governed way of deciding
whether and how properties change when a user clicks a button.

**Proposed reading.** Every candidate above can be expressed as a property plus rules about *how it may
change*: which changes are allowed, by whom, under what conditions, with what effects. The one thing
schemas don't otherwise have is **constraints on change rather than on value**; a state machine is
(a) a status property, (b) change constraints on it, (c) named, permissioned acts that may set several
values at once. If so:

- State is core data, versioned with the type like any property.
- An item in a state V2 lacks is an ordinary value gap (a value no longer allowed), handled like any
  other (§4–§6). The §8 deadlock isn't a special case; a "bridge" is just an act whose starting value
  is a legacy one.
- Open: what, if anything, would be lost.

**Agreed.** States are worth keeping: they let admins meet users where they are and model work the way
people think about it. They also make conformance markedly harder.

**Proposed.** Separate the concept from its representation. Admins and users keep state machines as a
first-class concept (diagram, states, transitions, acts). Underneath, a state machine is part of the
item type's version (§9 reading), not a separately versioned element bound to it. That keeps the value
and removes the extra version line.

**Open: segregating state from item data** (user, after the Lightbox example). Revisits the proposal
above ("part of the type version"); both stay open.

- **What it could solve:**
  - Data conformance is never blocked by state: ab1f4 can reach v2's data whatever its state.
  - **A lifecycle finishes on the machine version it started on** (as process engines run instances on
    their definition's version). ab1f4's review completes under v1's rules; its next review starts on
    v2's machine. Most items need no state mapping at all; they drain.
  - **No false claims:** an item approved under v1 stays "approved under v1" (editor only); nothing
    claims a legal review.
  - A value only a state machine may write (`publishable` in the twist) may really be a lifecycle
    outcome, not item data; segregation gives it a home.
- **What it doesn't solve:**
  - A machine version's guards and effects that read or write item data still need a compatibility
    relation with the item's type version.
  - Readers of state (markers, the Jira story/subtask case) meet states from several machine versions
    at once.
  - A lifecycle that never finishes keeps its old machine version alive; moving it still needs an admin
    mapping (the rare case, no longer a gate on data conformance).

**Open, user leaning extrinsic:** is state intrinsic to an item, or extrinsic?

- **For extrinsic:** an item can be in several lifecycles at once; lifecycles start and end (attach at
  START, detach at END) while the item persists; the same item can go through a review many times; a
  state's meaning comes from the machine version (v1 APPROVED isn't v2 APPROVED), not from the item.
- **For intrinsic:** users think of "this ticket is closed" as a fact about the ticket, and search and
  facet by it like a property.
- **Proposed refinement:** the *position* in a lifecycle is extrinsic; an *outcome* a lifecycle produces
  (`publishable`) can be written into the item's data, intrinsically, as a real decision with an audit
  trail.
- **Payoff:** if lifecycles are extrinsic, a lifecycle's machine version needn't match the item's type
  version, only be mechanically compatible with its data. A v2 Approval could run on a v1 item (v1 has
  `publishable`, optional) and write the value that brings it to v2. The chicken-and-egg dissolves.

**Agreed (user):** `publishable` isn't intrinsic at all. Better example: a **photo portfolio**. It is what
it is: a name, its photos, maybe more. "Publishable" is a statement someone made, or derived, from
decisions outside the portfolio (editorial signed off, legal signed off, so it can be shown on the
website). Nothing about the portfolio changed: not its name, not its photos. This supersedes the
refinement above that an outcome is written into item data.

**Proposed:**

- **Test for intrinsic:** would describing the thing itself change? Name and photos: yes. Approvals,
  sign-offs, "may be shown": no; those are statements about it.
- **Not markers.** (Withdrawn: "publishable" as a marker.) Don't conflate state machines with markers.
- **Consequence for the example:** v1 → v2 wasn't a change to the portfolio type at all; the type stays
  as it was and no portfolio becomes non-conforming. What changed was the approval lifecycle. Many
  changes that look like item type changes may really be changes to extrinsic things.
- **Open:** whether some lifecycle outcomes are genuinely intrinsic (e.g. a signed contract).

**Agreed (user): a state machine could carry properties of its own.** Not implemented, but valuable.
Example: the portfolio reaches legal review; lawyer X has questions and wants to talk to editorial: who
in editorial signed off?

**Proposed:**

- A lifecycle run is its own record, with its own data (who signed off, notes, conditions, assigned
  reviewer), defined by the machine version: extrinsic data with its own schema.
- Two kinds of answer to "who signed off?": the **audit** of the act (who took the transition, when;
  automatic, always there) and **lifecycle properties** (what participants recorded: notes, conditions,
  named approver). Both are about the lifecycle, not the portfolio.
- Conformance then exists for lifecycle data too, per machine version, independently of item data.

**Agreed (user):** state machines can't be *completely* independent of an item's properties; that would
be a step too far.

**Proposed: extrinsic, not independent; the dependency runs one way.**

- **A lifecycle may read item data.** Guards: "can't send to legal review without at least one photo".
  Checked mechanically: a machine version is compatible with the type versions whose data its guards
  can read.
- **A lifecycle may write item data,** through acts. Those are ordinary item writes, under the same
  conformance rules (lenient/strict, no downgrade) as any writer.
- **The item never depends on the lifecycle.** An item's conformance, and its type's requirements,
  never mention lifecycle state. A rule like "a resolution note is required once resolved" is a guard
  on entering *Resolved*, owned by the machine, not a requirement owned by the type.

**Agreed:** no case yet of an item depending on its state. **But the one-way rule doesn't settle
conformance in every respect.** Example (user): a Jira-like story can't move from Open to In progress
unless its points are set.

- **Missing value: no problem.** A story with no points can't start; that's the guard doing its job.
- **The item type changes under the guard: the open problem.** Story v2 replaces `points` (integer)
  with `size` (S/M/L). The machine's guard reads `points`. A story in Open whose data moves to v2 has a
  lifecycle whose guard no longer fits its data. The dependency runs one way, but promoting the item can
  still break the lifecycle that reads it.
- **Granularity limits it:** only guards that read a changed element matter, and only those still
  reachable from the lifecycle's current state.
- **Open: what then?**
  - (a) promotion waits while an incompatible lifecycle is in flight (the lifecycle blocks the item:
    item-on-state dependency by the back door);
  - (b) the lifecycle moves to a compatible machine version (mapping/bridge again);
  - (c) the draft refuses a type change that breaks a machine with lifecycles in flight unless it comes
    with a compatible machine version;
  - (d) a machine version states its guard per type version it supports (v1: points set; v2: size set),
    so one machine version stays compatible with both.

**Worked example (Story).** v1: `points` Integer, optional. Lifecycle: OPEN → IN PROGRESS (entry guard:
points is not null) → DONE. v2: `points` as S/M/L, optional. Story ab1f4: v1, OPEN, no points.

**Agreed:**

- **Meaning can't be enforced;** there's only so much ntrloc can do.
- **Property types can't be changed.** v1 → v2 means dropping the Integer `points` and creating a new
  String `points`.
- **The state machine didn't need to change, nor any item's state:** "is not null" is mechanically
  compatible with an integer or a string. Compatibility depends on what a guard *uses* (presence vs a
  value comparison), not just which property it reads.

**Open (raised by the above):**

- Guards bind to properties by id (so renames can't break them). The new `points` is a new property,
  so the guard still names the dropped one. Either the guard is re-bound to the new property (a small
  change to the machine: its logic and structure stay the same), or something else carries it across.
- **Compatible isn't the same as unchanged behaviour.** A story with v1 points = 5 has no new `points`
  in v2; its 5 is a leftover. If it promotes, it can't enter IN PROGRESS until re-estimated in S/M/L.
  Probably right, but it's an effect of the change that the draft should show.

**Agreed (user):** ab1f4 can move to v2 not only because its data fits v2, but because nothing about its
lifecycle state is incompatible with v2 either.

**Proposed: refine the one-way rule.** Two separate questions:

- **Does the item's data conform to v2?** Decided from its data and the type version alone; type
  requirements never mention state. (The one-way rule, unchanged.)
- **Can the item move to v2?** Its data conforms, *and* every lifecycle it's in stays compatible: the
  guards and bindings still reachable from its current state work with v2's data.

So state never makes an item non-conforming, but it can matter to whether it moves. Ties to options
(a)–(d) above: (a) is "don't move"; (c)/(d) make sure the second question always has a yes.

**Open (user):** a state is just a position marker (setting aside lifecycle variables). There may be
something to **state machine conformance** as opposed to item type conformance, at least for its
data. But maybe not: conformance may not be truly separable if there's any dependency, even one-way.

**Proposed: conformance is separable; compatibility is the joint.** Three relations:

1. **Item conformance:** an item's data against its type version.
2. **Lifecycle conformance:** a lifecycle run (its position, and its own data if it has any) against
   its machine version: the position exists in that machine; lifecycle data meets its requirements.
3. **Compatibility:** a machine version against a type version, through the guards and bindings that
   read item data. Decided from definitions alone, not from any item's data; per run, only the part
   reachable from its position matters.

Each thing's conformance is judged on its own data against its own definition; the dependency lives
entirely in (3), between definitions. Moving an item up needs (1) for the new type version and (3) for
its lifecycles; moving a lifecycle to a new machine version needs (2) and (3).

**Agreed (user): the split doesn't remove the chicken-or-egg trap.** The item's data fits v2, but it
can't be promoted because a lifecycle it's in is incompatible with v2 (its state doesn't exist for the
new version, or exists but is mechanically incompatible).

**Proposed: the trap can't be dissolved, but it can be ruled out before apply.**

- The trap needs both: the item can't move ((3) fails for its current machine version) *and* the
  lifecycle can't move (no machine version compatible with v2 has its position, or offers a route).
- Both are facts about definitions plus which positions are occupied, so the draft can list every
  trap before apply: "Story v2 is incompatible with Lifecycle v1 from IN REVIEW; 37 stories are there;
  no compatible machine version has IN REVIEW."
- Each resolution is an admin decision, made at change time by whoever has the knowledge: restate the
  guard for v2 (d); keep the state in a compatible machine version; a mapping or bridge.
- **Consistency rule:** a change can't leave an occupied position with no route forward.
- **Never strict plus a trap:** an item that can't move and can't be updated is frozen. At most,
  under lenient, the admin may choose to apply with trapped items left on v1 (still usable, visible as
  stragglers).

## 10. Variance (user's hunch, 2026-11-13)

**Open.** The user's mind drifted to covariance/contravariance. **Proposed:** it fits, because
compatibility is a question of which way data flows.

- **Readers** (guards, conditions, pipelines, outside consumers) take data *from* items. A reader
  written for v1 works on v2 items if every v2 item is also a valid v1 item (v2 is narrower).
- **Writers** (acts, integrations, people) put data *into* items. A writer producing v1 data works under
  v2 if everything it produces is valid v2 (v2 is wider).
- So: **a narrowing can break writers, never readers; a widening can break readers, never writers;
  a drop, reshape or replacement can break both.** The SystemInfo vendor case is a narrowing: it broke
  writers (integrations, the helpdesk edit), not readers. Story's `points` replaced is both.
- **A reader's requirement is what it actually uses.** "is not null" needs only "a value is present";
  "points ≤ 8" needs "a number". The weaker the requirement, the more versions a reader stays
  compatible with (Story's guard survived the replacement for this reason, apart from its binding).
- **A lifecycle both reads and writes item data,** so it's exposed in both directions; that's why it
  traps more easily than a pure reader or writer.
- **Promotion never traps a lifecycle through its reads after a pure narrowing** (v2 items are valid v1
  items, so v1 guards still work). Traps need a widening, removal or reshape of something a guard
  reachable from the item's position reads.

## 11. A defined transition path for items (user's hunch, 2026-11-13)

**Open.** What the user may really be reaching for: a *defined transition path* for items from one
type version to the next.

**Proposed sketch:** moving an item from v1 to v2 is itself a defined transition, part of the change,
like a transition in a state machine but between versions. A path would say:

- **what must be supplied** to arrive (the narrowed requirements), and by whom: real people or real
  sources, never invented;
- **what becomes leftover** (dropped properties) and stays readable as history;
- **for each lifecycle position an item may be in:** stays as is (compatible), goes to a mapped
  position, or the guard is restated for v2;
- **when it's taken:** automatically when a write makes the item fit; by an explicit act; or by a
  transformer, only where the value is derivable from real data;
- **enforcement:** lenient or strict, scheduled.

What it pulls together: lenient/strict (§5–6), bridges and mappings (§8), visibility (§7), the
consistency rule against traps (§9: every occupied shape and position has a path), and variance (§10:
narrowings need values supplied; widenings need readers restated).

**Open:** whether the path is authored by admins or derived by the system (likely derived where
mechanical, authored where meaning is involved); how paths compose (an item on v1 when v3 exists).

## 12. Worst case: a composite lifecycle

**Example (real-world product pre-production tracking).** Product approval: Proposed → three parallel
approvals (cover art, editorial, illustration; each REQUESTED → REVIEWING → APPROVED / DENIED, DENIED →
REQUESTED) → Awaiting ISBN once all three are approved → Done. The three flows were semi-independent.

**Proposed:**

- Drawn as one machine, a position is a combination ("cover: APPROVED, editorial: REVIEWING,
  illustration: DENIED"), and mappings and paths have to cover every combination.
- **Composed instead:** each approval is its own extrinsic lifecycle with its own version; the outer
  lifecycle reads their states (its gate: all three APPROVED), like the Jira story and subtasks.
  Adding legal review to editorial is a new editorial version only; cover art, illustration and the
  products in them are untouched.
- By variance (§10), the outer lifecycle is a reader of the inner states: affected only by changes that
  widen or remove what it reads (dropping or renaming APPROVED), not by a stage added before it.
- Positions stay single per lifecycle, so mappings and paths stay about one state.

## 13. What makes a new version (2026-11-14)

**Open:** whether non-version changes are "revisions" or entries in a version changelog.

**Proposed (user): a widening doesn't justify a new version.** Everything that conformed still
conforms, so there's no conformance boundary to mark.

Caveats (proposed):

- **Widenings break readers (§10).** Inside ntrloc, readers are caught by the consistency check and
  restated in the same change (a draft can't apply while a guard tests one product on a now-to-many
  link). No version is needed for that.
- **Outside consumers get no boundary.** An API client that assumed one value now meets several, with
  no version change to warn it. That argues for a changelog (or similar notice) even where there's no
  version.
- **A widening can let stragglers move up.** An item stuck on v1 only because of a requirement v2 later
  relaxes may now meet v2; a widening triggers a promotion check.

**Proposed (user): single → multiple is a change in *kind*, not a widening.** A value becomes a
collection. Max cardinality 4 → unbounded is a true widening: still a collection, just a longer one.

- Fits variance (§10): single → multiple breaks writers too (they send a value where a list is
  expected) and readers (equality vs membership), so it's in the "reshape" row, not the widening row.
- Consistent with "property types can't be changed" (§9): if single vs multiple is part of a property's
  type, it can't be changed in place either; it's a new property.
- **Agreed (user): the same for links,** for consistency if nothing else: "to one" vs "to many" on a
  link side is a change of kind. The old notes' canonical widening, a cover reused for a box set (one
  product → several), is a change of kind.

**Agreed (user):** the set of changes is finite. Some are non-breaking (a required property made
optional, a new optional property); others are breaking and mandate a new version.

**Proposed classification** (version = conformance boundary: existing data might not fit):

| Change | Data may stop conforming? | Breaks readers | Breaks writers | New version |
|---|---|---|---|---|
| Add optional property / link (min 0) | no | no | no | no |
| Add required property / link (min > 0); add a trait with required properties | yes | no | yes | **yes** |
| Optional → required; raise min count | yes | no | yes | **yes** |
| Required → optional; lower min count | no | yes | no | no |
| Lower max count (within multiple) | yes | no | yes | **yes** |
| Raise max count (within multiple) | no | yes | no | no |
| Tighten a value constraint (range, length, pattern; remove a list value) | yes | no | yes | **yes** |
| Loosen a value constraint (add a list value) | no | yes | no | no |
| Single ↔ multiple (property or link side) | n/a: new element | yes | yes | **yes** |
| Change a property's type | not allowed: new property | | | |
| Rename | no | no (bound by id) | no (API by name?) | no |
| Remove property / link type | no (values become leftovers) | yes | yes | **open** |

**Open:** removal. It doesn't make data non-conforming, but it breaks readers and writers. "Breaking"
and "needs a version" may not be the same thing.

**User, on removal and renames:**

- **Removing an optional property doesn't trouble non-human readers:** they already handle its absence;
  removal just makes it always absent. (Removing a *required* property would break readers that assumed
  it.) Writers still break.
- **Renames break outside writers and readers too,** since they use names (ntrloc's own readers bind by
  id and don't).
- This reinforces the guidance and tools for inbound, system-oriented writers (§7).

**Proposed:**

- Versions stay about conformance; outside-consumer breakage (removals, renames) is handled separately.
- **The same pattern as older-version writes (§5–7):** after a rename or removal, the old name is
  accepted for a window (lenient), its use is counted per writer ("who still writes `vendorName`"), and
  later refused (strict), on a schedule the admins set.
- Outside *readers* are harder to see: reads aren't in the ledger, and a response carries every field.
  Queries and projections that name a property could be counted.

## 14. Human and system interaction

**Agreed (user):** human interaction (through a UI) and system interaction differ by nature, for both
reading and writing. Human interaction is far more forgiving. System interaction is no less important
and needs advance thought, but it's different.

**Proposed (why):**

- **The UI is built from the current schema** (live schema model), so renames, new properties and
  removals show up on their own. People read labels, understand meaning, and can be asked for what's
  missing at the moment they edit.
- **A system is built against a snapshot.** It doesn't adapt, it fails without anyone watching (often in
  batches, overnight), and it can't supply a value it doesn't know.
- So the breaking-change tooling (windows, per-writer visibility, scheduled closes: §7, §13) is mostly
  for system interaction; for humans the UI largely absorbs it.
- **Possible answer to the pinned granularity question (§6):** lenient/strict may differ by interaction
  kind, e.g. strict for people editing in the UI (it can ask for the vendor details), lenient for systems
  (they can't supply them).
- **Kind is about the channel, not the account:** a person running a script with a personal token is a
  system interaction. Telling them apart may rest on the session vs token, not only on integration
  accounts (§7's open account-kind question).

## 15. Partial progress toward a newer version

**Agreed (user):** allow supplying *some* of a newer version's requirements without demanding all of
them, even for people in the UI. Example: SystemInfo V2 adds four required properties; a person who
knows two of them can save those two. (Matches schema evolution notes §2.3: "partial progress is fine".)

**Proposed:**

- **A V1 item can hold values for properties only V2 defines.** Each value is checked against the newest
  definition of its property. The item stays V1 until every V2 requirement is met, then moves up.
- ~~The values are inert until then.~~ **Corrected (user):** hiding them would be a problem: how would
  anyone know they were there, or find partially-filled items? **Visible, but not acted on:**
  - **Visible:** the values are data like any other: shown in the UI, returned by the API, searchable.
    "SystemInfo items with some V2 values but not yet V2" is a query, and the work list for finishing
    them.
  - **Not acted on:** what decides things for a V1 item (its pipelines, guards, processes) is bound to
    V1's elements and can't reference V2-only properties, so those decisions don't change until the item
    moves. Not a rule that hides anything; V1's logic just doesn't know them.
- **The UI shows the way:** on a V1 item, the V2 properties appear as "needed for V2", with progress
  (2 of 4).
- **Writes that only supply V2 values are always allowed:** they're progress. Lenient/strict governs
  only whether *other* edits must complete V2 first.
- **Open:** whether strict should ever demand all at once, or only that an edit doesn't leave V2 work
  untouched.

**Agreed (user): migrations can be partial progress too.** Example: V2 adds a required property and
changes a multi-valued property to single-valued. Users won't hand-pick a single value for every item;
they ask the admins for a migration: "if the list includes A, use A; otherwise if it includes B, use B;
otherwise C". The migration brings items *closer* to V2; they become V2 only when users supply the other
property, which everyone agreed must be done by hand.

**Proposed:**

- **One model for every contributor:** people, integrations and migrations each supply some of V2's
  values; the item moves when all are met. A migration needn't complete conformance.
- Multi → single is a change of kind (§13), so the migration writes the *new* single-valued property
  from the old one's values; the old list stays as a leftover, so the original data isn't lost.
- Each migrated value is attributed to the migration (its rule, who approved it), distinguishable from
  values people chose (§4).
- **A migration fills only what's empty:** it never overwrites a value someone already supplied for V2.
- The draft previews it: "1,240 items: A for 800, B for 300, C by default for 140".
- Since V1's logic can't reference V2-only properties (above), a migration writing them doesn't change
  what's decided for V1 items; but the values do become visible as they land. **Open:** whether that
  visibility before the switch is acceptable, or the migration runs in the draft.

## 16. Read conformance levels

**Open (user):** a reader could say which level of "read conformance" it wants, e.g. in the projection
spec: **strict** ("only the official properties per item") or **loose**. Like XHTML's Strict and
Transitional document types.

**Proposed:**

- **Strict:** only properties the item's own version defines. Values for newer-version properties
  (partial progress, migrated values) and leftovers aren't returned.
- **Loose (transitional):** everything the item holds, each value labelled (official / toward V2 /
  leftover).
- **Answers the question above (§15):** a migration writing V2-only values can run in live; strict
  readers see nothing of it until each item moves to V2. Loose readers see progress as it lands.
- **Defaults follow §14:** loose for the UI (people want to see partial progress and leftovers),
  strict for the API (systems are built against a snapshot).
- **Possible third level: "as version N".** A reader asks for items shaped as a given type version.
  Could protect outside readers from renames and removals (§13), the case the changelog alone can't.
  Open whether that's worth its cost.

**Agreed (user): incremental migration from one version to the next is desirable.** An item can be
brought toward a newer version a piece at a time (by people, integrations or migrations), not only in
one step. Concepts first; storage later.

**Storage, noted for later (not checked in depth):** the register keeps each type's item properties in
one JSONB keyed by property id, per type rather than per version, so V1 values, values toward V2 and
leftovers can sit side by side. Likely additions: the item's version; strict reads filtering by it;
leftovers kept rather than stripped (to verify on the write path, which replaces rows wholesale). The
bigger cost is probably version-aware queries, not storage.

## 17. Elements that aren't items, but affect them

**Agreed (user):** items are, and will always be, what users mean by "the data in the system". But many
schema elements that aren't items affect them: properties, controlled list values, *which* list a
property is bound to, *whether* it's bound to one, link properties, and more. They have to be taken into
account; how is open.

**Proposed: the item type is the unit of conformance.** Every element contributes to the item types
that use it, and a change that could make items non-conforming shows up as a new version of each
affected item type. Elements keep their own change history (changelog); the conformance boundary is
drawn only at item types, where users look.

Consequence: **shared elements propagate.** A controlled list, a trait or a supertype used by several
item types: one change can create versions of all of them at once.

Classified with §10/§13:

| Change | Kind |
|---|---|
| Add a controlled-list value | widening |
| Remove a controlled-list value | narrowing: new version of every type with a property bound to the list (if any item holds the value or not: it's decided from definitions) |
| Rename / relabel a list value | rename (bound by id) |
| Bind a property to a different list | change of kind (stored values are the old list's ids): new property |
| Free text → bound to a list, or the reverse | change of kind: new property |
| Add a required property to a trait | narrowing for every type with the trait |
| Change a supertype | its changes propagate to every subtype |
| Narrow which item types a link end may connect to | narrowing for the types at the other end |
| Link property changes | as for item properties; **open:** whose version: the link type's, or the item types at both ends? |

**Agreed (user): links cascade.** A change to a link may create a new link type version, and it must
also create new versions of the item types it connects. More so where an end is a trait: a new link
type version yields a new trait version and, by extension, a new version of every item type with that
trait. A lot of cascading, but unavoidable.

**Agreed (keeping the cascade manageable):**

- **Computed, not authored.** The admin makes one change; the draft works out every affected version.
- **Presented as one change with many effects,** not as unrelated versions.
- **Only narrowings and changes of kind cascade.** Widenings, renames and additions of optional
  elements create no versions anywhere.
- **Most cascaded versions are cheap:** where existing items already fit (no links of that type, or all
  links already have the value), every item moves up at once.
- **Each version's changelog names its cause** ("v7: Vendor list value removed"), so a version bump on a
  type nobody touched is explained.

## 18. Views as a first-class concept (2026-11-14)

**Open (user):** names, read levels and outside consumers keep coming up; that may mean **views**
deserve to be a first-class concept in ntrloc.

**Agreed (user): what leads to views is integration stability.** System-to-system readers and writers
breaking as data definitions change is nothing new; it's among the most common integration pain points.
If ntrloc is positioned as the answer to administrative headaches (migrations, downtime), it should be
positioned as the answer to integration headaches too.

**Proposed: the same principle, applied to integrators.**

- Admins change the schema at their pace; **integrations adopt changes at theirs.** Items move to new
  versions "eventually" (§4); integrations move to new view versions eventually, with the same tools:
  visibility of who hasn't moved, admin-set windows and closes.
- **Preview extends to integrations:** because each integration binds to a view, ntrloc knows exactly
  what it uses, so a draft can say which integrations a change would break, before apply. Most systems
  can't: the contract is the whole schema, implicitly.

**Agreed (user): views must be read/write.** So a major part of views is **translating both reads and
writes into the current lingua franca of the data model**.

**Proposed (translation):**

- **Mechanical where it can be:** renames, omitted properties, wrapping a single value as a one-item
  list. Derived from the definitions, bound by id, checked by the consistency check.
- **Authored where meaning is involved:** a write of a list into what is now a single-valued property
  needs a rule ("A if present, else B, else C"). **A write translation is a migration rule applied to
  each incoming write.**
- **A view's writer is an older-version writer** when its view lacks what a newer version requires: its
  writes are partial progress (§15), governed by lenient/strict, counted per writer (§7).
- **Round trips must be safe** (the "lens" laws from bidirectional-transformation research):
  - *read then write back unchanged changes nothing:* a write through a view only touches what the
    view maps; it never clears what the view can't see;
  - *write then read gives back what was written,* where the translation allows; where it's lossy
    (several values shown as one), the view says so.

**Agreed (user): read views and write views are fairly different things,** with different
considerations.

**Proposed (how they differ):**

| | Read view | Write view |
|---|---|---|
| What it is | an output shape | an input contract |
| Freedom | anything a projection can do: flatten links, derive, summarise, omit; lossy is fine | must map unambiguously onto real properties and links; nothing derived is writable |
| Translation | canonical → view, mechanical | view → canonical, may need authored rules (§18 above) |
| Conformance | none: reading changes nothing | lenient/strict, partial progress, older-version writer (§5–7, §15) |
| Access | markers decide what's visible | property write permissions, through the view |
| Breakage | a mapping no longer resolves | the same, plus the window/close pattern for removed or renamed inputs |
| How many | many, cheap | fewer, deliberate; data comes in through them |

- **The round-trip laws only matter where a consumer reads and writes the same shape.** Separating the
  two means most read views needn't obey them. A write view could name the read view it pairs with,
  and the round-trip guarantee applies to that pair.
- A read view is close to a saved, named, versioned projection; a write view is closer to an input
  dialect of the schema.

**Open (user): links to the authoritative representation.** Where a read view has transformed an
item so as not to break its readers' expectations, the response could link to the item's
authoritative representation, HATEOAS-style.

**Proposed:**

- Makes "the view says when it's lossy" (above) concrete, per item: a reader that needs the truth can
  follow the link.
- Doubles as a migration aid: an integration owner sees the same item in the current shape, item by
  item, before moving.
- Standard link relations exist: `canonical` (RFC 6596); `latest-version`, `successor-version`,
  `predecessor-version` (RFC 5829).
- Fits the window/close pattern: HTTP `Deprecation` (RFC 9745) and `Sunset` (RFC 8594) headers can tell
  a client its view version is deprecated and when it closes, in every response.
- **Agreed (user, absolute):** nothing, under any circumstances, bypasses visibility or write rules.
  Following a link never shows more than markers allow; a view never writes what its writer couldn't.
- **Agreed (user): these signals are like `Retry-After`,** and clients ignore them. (Example: a fleet
  scaled up against a slowing external API, hit its rate limits and made the outage worse, ignoring the
  API's retry-after header.) **Proposed:** in-band signals are necessary but not sufficient:
  - ntrloc watches whether clients act on them: per-writer and per-view use after deprecation (§7);
  - views have owners, so ntrloc can notify the owner directly, not only the client;
  - before the close, optional **brownouts** (scheduled short outages of the deprecated view, a known
    practice for retiring APIs) make an ignored signal noticed while there's still time.
- **Open:** link only when a translation changed the item, or always (with a flag saying whether it
  did)?

**Proposed sketch:** a view is a named, versioned contract between ntrloc and a consumer: which item
types, which properties and links, under what names, in what shape. The schema is identity (ids,
constraints, conformance); a view is presentation for someone.

What it would pull together:

- **Names:** a property has an id and a canonical name; a view maps ids to the names its consumer uses.
  Renaming the canonical name is then global and outside versioning; each view keeps its own names
  until its owner changes them. Answers the names question in §19.
- **Read levels (§16):** strict, loose and "as version N" become kinds of view rather than a query flag.
- **Outside consumers:** an integration binds to a view, not to the schema. Schema changes that break a
  view's mapping (a removal, a change of kind) are consistency findings, since views bind by id.
- **Per-consumer visibility (§7):** who uses which view, at which version.
- **Writes too?** If an integration writes through its view, renames never break it, and removals get
  the window/close pattern (§13) per view.
- Precedent: database views as a stable interface over changing tables; API versioning.

**Open:**

- Read-only, or read/write?
- Who owns a view: admins, or the team behind the integration?
- Is the UI a view (one that always follows the canonical names), or outside the concept?
- Relationship to projections (a saved, named, versioned projection?).
- **Term collision:** system model notes §8.5 already use "view" in code (data shaped for a consumer,
  e.g. `UserGrantsView`). Same idea at a different level; the product concept may need its own name.

## 19. The larger message (user, 2026-11-14)

**Agreed.** In the user's experience, teams build v1 and v2 APIs and track nothing: v1 never retires,
there's never an obvious path to v2, and it all accumulates. If ntrloc truly embraces change (changing
schema elements and, with them, data that is at least temporarily heterogeneous), it pushes that embrace
of change out to its integrations. That's positive mechanically and philosophically: change isn't
specific to ntrloc; it has impact at the organizational level.

The message for senior management: **this system will not let you hide from reality, but it will give
you the tools to confront it.**

**Proposed:** old versions accumulate because three things are missing, and ntrloc supplies each:

- **visibility:** who still uses v1, how much, trending which way (§7, views);
- **a path:** what moving to v2 takes, per item and per integration (§11, §15, view translation);
- **a close:** a date the admins set, signalled in-band, followed up out of band (§18).

## 20. Every interaction is at a version (user, 2026-11-15)

**Agreed (user):** every item is at a version, and every read and write goes through a version.

**Proposed:** the item's version and the interaction's version are distinct. A v2 reader can read a
v1 item (§16); a v1 writer can update a v2 item through a write view (§18), without downgrading it.
No interaction is unversioned: a caller that names none gets one resolved and made explicit. The
ledger records both the version a write was made through and the version the item ended up at.

**The race (user example):** an item at V1 has `displayName`. (1) A user reads it in the UI. (2) The
user edits `displayName` but hasn't submitted. (3) An admin renames it, in place, to `commonName`.
(4) The user submits; the write fails, because `displayName` is no longer a V1 name. The read and
the write were made against two different things, both called V1.

**Proposed:** a version is the contract between a read and the write that follows it, so it must be
immutable: anything that changes what a request against V1 means can't be made to V1 in place. Test:
would a request built against the version before the change still mean the same thing after it?
Binding by id fixes the race for ntrloc's own UI, but not for callers that bind by name, and not for
other in-place changes (e.g. a narrowed constraint).

**Additions break readers too (user):** a consumer that treats V1 as a contract (5 properties)
can fail when a 6th appears; e.g. Jackson rejects unrecognized fields by default. So "V1 may grow
only by adding" doesn't hold either.

**Proposed:** every change to what a version means creates a new version; a version is an immutable
snapshot. This revises §13's "a widening doesn't justify a new version": the classification no
longer decides *whether* a version exists, but *what it costs* (do items, writers or readers have
to do anything). A non-breaking new version (e.g. an optional property added) is one every item at
the old version already meets, and one the old version's view can serve without translation loss.
A reader through V1 gets exactly V1's shape, so the 6th property never reaches it (strict read,
§16). Open: what, if anything, is left for a changelog/revision (descriptions, display labels?),
and how many versions this produces in practice.

**Data vs representation (user):** two different things were mixed. The data definition is what
conformance is about and demands a new version. The representation (property names, perspective
names, display labels: the input/output mapping) arguably doesn't. Semver-style: the *version* is
the major number; a representation change is a *revision* (minor).

**Proposed:**
- An item is at a version (major) only. A revision never touches data or conformance, so no item
  moves, nothing is checked or migrated. That is where the cost saving comes from.
- A revision is still immutable and addressable, and callers interact through `version.revision`.
  Otherwise the rename race returns: a caller floating on "latest 1.x" sees `displayName` become
  `commonName` between its read and its write. Revisions are cheap, not mutable.
- So "minor" here means "doesn't touch the data", not semver's "backward compatible": a rename is
  incompatible for name-binding callers, yet still only a revision.
- A revision is in effect a view ntrloc publishes over a version (§18).
- Adding an optional property is a data change, so a version, even though every item meets it.

**Agreed (user):** callers always interact through the full `version.revision`. The semver analogy
only goes so far.

**Does the split help more than it hurts? (user question) Proposed: yes, because the distinction
exists anyway.** A single sequence would still have to mark each version "representation only", or
"how many items are still at v1" (§7, the core conformance metric) gets polluted by renames: items
look behind when their data isn't. The two numbers just make that mark explicit. Second gain: a
perspective rename as a data version would cascade versions through connected item types and
every trait implementer (§17); as a revision the cascade is representational only, so nothing
moves. Costs: two axes for callers and translations (a caller on 1.2 reading an item at 2.x), and
rules for how a new version inherits the latest revision's names.

**Provisionally agreed (user, 2026-11-15):** version boundaries are at the data conformance
level; revision boundaries are at the data representation level. Both are immutable; callers
interact through the full `version.revision`; items are at a version only.

**Addition, removal, deprecation (user on the fence, 2026-11-15).** Admins can also deprecate a
property.

**Proposed (reopens "optional addition is a version"):** the Jackson argument is already answered by
revision pinning (a 1.2 reader never sees a field added in 1.3), so it no longer forces a version.
Candidate test: a change needs a **version** if an item that conformed before wouldn't after, or if
an item that can exist after can't be faithfully represented through the previous revision.
Otherwise a **revision** is enough.
- Optional addition: revision (old readers omit it; old writers unaffected).
- Widening (max 4 → any): version. A 1.2 reader can't represent 5 values. (Revisits §13 again.)
- Deprecation: a notice, so a revision; it changes nothing about conformance or shape. If it also
  refuses writes, it's a narrowing for writers.
- Removal: values are never deleted (no hiding reality); older revisions still show them. Possibly
  removal is a sequence rather than one change: deprecate (notice) → close writes → drop from new
  revisions. Whether it's breaking depends on whether old readers relied on the property's
  presence (required vs optional).

**User positions (2026-11-15):**
1. **Agreed:** optional addition is a revision.
2. **Cardinality widening (4 → many):** holds logically as a version, but concerns the user in
   practice. Open.
3. **Agreed (as far as possible):** deprecation is a revision. It's advisory; there's room in how it's
   interpreted and enforced.
4. **Leaning:** removal is closer to a revision. The value staying in the data isn't terrible; newer
   revisions just don't display it. Older revisions could still accept it on writes.

**Proposed, on (4):** removing a *required* property can't be only a revision: V1 still requires it, so items created without it
wouldn't meet V1. It's two steps: required → optional, then removal.

**Proposed, on (2):** required → optional is itself a cardinality widening (min 1 → 0), so (2) and (4)
meet. Calling a widening a version doesn't help the old reader anyway: under "nothing hides
reality" a 1.2 reader of a 5-value item gets all 5 (loose, labelled) or an error, never 4. What a
widening needs is less a version than visibility: who still reads through revisions that can't
represent the result, before the admin applies it.

**Correction (user):** §15's "how would anyone know they were there?" concerns items in flight
between versions, not revision behavior. Values kept after a removal don't raise it.

**Required vs cardinality (user):** related but different. Required properties and min cardinality
exist to stop users submitting incomplete data: an item may be meaningless without key information,
so the system must demand it. For reads a missing value doesn't matter mechanically; there's just
nothing to return. Torn between purism and pragmatism.

**Why the version line matters (user):** much hangs off versions (state machines, processes,
markers, marker decisions), so things can get complicated fast. Be very careful about what makes one.

**Proposed: a version boundary is where requirements tighten.** Within a version, revisions may
only loosen (optional → required never; required → optional, raise a max, remove, add optional:
yes). An item at V1 is measured against V1's latest revision, the loosest; an older revision keeps
enforcing its own stricter write rules on writers through it (a 1.2 writer still has to supply a
property 1.2 requires), which harms no one, and reads aren't affected. Two catches: (a) a raised max
still breaks a 1.2 reader that can't hold 5 values; it needs a warning with reader visibility, not a
version. (b) Loosening can break what hangs off the version: a guard or process that assumes a
required value. Those are internal, so ntrloc can check them mechanically when the change is made
(compatibility, §9), and a failure there is what would force the version.

**What is a version for? (user, 2026-11-15)** Versions came up in earnest because of marker
decision pipelines: a pipeline predicated on a single-value property breaks if that property becomes
a list. The schema would be internally inconsistent, which is prohibited.

**Proposed:** a version exists so that **two internally consistent definitions can coexist**: the
old one with everything that still depends on it, the new one with everything that has moved.
Dependents are items (conformance) and internal logic (pipelines, guards, processes, state
machines, marker decisions). Without versions there are two options: block the change, or move
everything at once, which §2 rules out.
- When everything that depends on a change *can* move at once (definitions only: change the property
  and fix the pipeline in the same draft), the draft and the switch keep the schema consistent and
  no version is needed. Drafts give atomicity; versions give coexistence.
- What can't move at once is data and things in progress: existing items, marker decisions already
  made, items mid-lifecycle, running processes. That's when a version is needed.
- So the test becomes: does the change invalidate something that can't be moved in the same switch?
  "Requirements tighten" is one case of it (existing items); a pipeline that can't be updated
  atomically is another. Revisions stay as the external-representation layer.
- (The specific example is now a new property anyway: single → multiple is a change of kind, §13.)

**Newly added required fields (user):** *possibly* a version. If the admins force submission of the
fields to create or even modify an item, no version is needed. If the goal is to allow updates
*without* them while they're filled in gradually, a version helps: the helpdesk problem (§5).

**Proposed:** in the forced case the existing items still don't meet the new definition; they can't
all be filled in at the switch. Without a version they'd be at a definition they don't meet,
which breaks "an item is at the newest version it meets" (§6) and needs a second notion
("non-conforming at its own version") for the metric. With a version they stay honestly at V1, and
forcing is just V1 closed to writes at the switch. So strict and lenient (§5) would differ in the
*window* (zero vs open), not in whether there's a version. Open: the user's no-version option
remains possible if a non-conforming-at-own-version state is acceptable.

**Cardinality changes (user):** single → multiple and multiple → single matter for versions,
*especially* multiple → single: reading a list as a single value is ambiguous at best. Possibly the
most consequential change.

**Proposed:** this is why §13 made it a change of kind, so a new property: nobody ever reads a list
as a single value, because the single property is a different property. Multiple → single is
lossy and needs a choice rule ("A else B else C", §15), which is a human decision attributed in the
ledger; single → multiple is lossless. Where versions come in: adding the new property (optional)
is a revision; making it required is a version; deprecating and removing the old one is a revision
sequence, unless something internal depends on it and can't be updated at the switch (pipelines,
guards). Revisions also hide the "new property" from callers: a new revision can give the new
property the old name, while older revisions still map that name to the old list.

**Good shape (user):** the underlying flexibility, the draft system (a sandbox for admins and users)
and views (integration stability) put us in good shape. **User experience is critical, for users
and admins.** Part of the concern about versions: their power will go unappreciated if using it
means jumping through hoops.

**Proposed: versions are computed; decisions are asked.**
- Admins never "create version 2". They change things in a draft; ntrloc classifies each change
  (revision or version, by the tests above), computes the cascade, and shows the consequences.
- The admin is asked only what is genuinely theirs: the window (strict/lenient, a close date), a
  migration's choice rule, an agreed backfill.
- Users don't see versions. The UI always speaks the current revision; an item that is behind shows
  up as "this item needs X", not as "V1".
- Integrators pin once and get told (signals, out-of-band notice) when there's something to do.

**Eliminate property deprecation (user, 2026-11-15):** an old concept that has outlived its
usefulness. Deprecation can be achieved by converting every write permission on every marker, for
that property, into a read permission.

Today `PropertyUsage.DEPRECATED` (alongside OPTIONAL/REQUIRED) refuses all writes to the property
(`PropertyValidator.checkDeprecated*`), i.e. it's already "close writes", not an advisory notice.

**Done (user, 2026-11-15):** `PropertyUsage.DEPRECATED` and everything referencing it removed (validator
checks, call sites, admin UI options, tests). Usability aspects to discuss later.

**Proposed, alongside:**
- One mechanism instead of two, and finer: some writers (a cleanup team, a migration account) can
  keep write access while everyone else loses it. Previewable in a draft, reversible.
- Consistency rule: required + nobody can write = nobody can create or update the item (the
  "nobody has edit rights on publishable" trap). Must be caught before apply; in practice, required
  → optional first.
- Callers get "not permitted" rather than "deprecated"; the advisory notice (§20 item 3: deprecation
  as an advisory revision) needs a home that isn't a usage state, e.g. a note on the revision that
  drives the Deprecation/Sunset signals.
- Grants aren't sticky: a later grant can restore writes. Probably fine; it's the admins' call.
- UX: "deprecate this property" can stay as one admin action that rewrites the grants in a draft.

## 21. Still to discuss

- **Removal and versions** (§13): does removing a property or link type create a version, or only a
  changelog entry?
- **Revisions vs a changelog** for changes within a version (§13).
- **Transition paths** (§11): authored or derived; how they compose (v1 item when v3 exists).
- **Lifecycles:** state-in-type-version vs extrinsic (§9, leaning extrinsic); running process
  instances when an item moves up (§8).
- **Strict** (§15): ever "all at once", or only "don't work around V2"? Pinned granularity (§6).
- **Read levels** (§16): is "as version N" worth its cost?
- **Outside consumers** of items on older versions (internal consumers: §6).
- **The switch:** what "the change" consists of when it reaches live, and what the admins' agreement
  switches; live writes between the start of a change and the switch.
- Changes where previewing a migration isn't feasible ("as far as possible").
- Telling integration accounts and channels apart (§7, §14).
- **Names:** can property names and link perspective names truly be "global" changes, outside the
  changelog/versioning logic? Inside ntrloc everything binds by id, so a rename changes nothing; to
  outside systems the name *is* the contract (§13). Ties to the rename window/close pattern and to
  "as version N" reads (§16), which would need old names.
