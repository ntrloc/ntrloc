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
- **Candidates (not yet discussed):** a constrained state machine (only defined moves); authorization on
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
  - **A state machine finishes on the machine version it started on** (as process engines run instances on
    their definition's version). ab1f4's review completes under v1's rules; its next review starts on
    v2's machine. Most items need no state mapping at all; they drain.
  - **No false claims:** an item approved under v1 stays "approved under v1" (editor only); nothing
    claims a legal review.
  - A value only a state machine may write (`publishable` in the twist) may really be a state machine
    outcome, not item data; segregation gives it a home.
- **What it doesn't solve:**
  - A machine version's guards and effects that read or write item data still need a compatibility
    relation with the item's type version.
  - Readers of state (markers, the Jira story/subtask case) meet states from several machine versions
    at once.
  - A state machine that never finishes keeps its old machine version alive; moving it still needs an admin
    mapping (the rare case, no longer a gate on data conformance).

**Open, user leaning extrinsic:** is state intrinsic to an item, or extrinsic?

- **For extrinsic:** an item can be in several state machines at once; state machines start and end (attach at
  START, detach at END) while the item persists; the same item can go through a review many times; a
  state's meaning comes from the machine version (v1 APPROVED isn't v2 APPROVED), not from the item.
- **For intrinsic:** users think of "this ticket is closed" as a fact about the ticket, and search and
  facet by it like a property.
- **Proposed refinement:** the *position* in a state machine is extrinsic; an *outcome* a state machine produces
  (`publishable`) can be written into the item's data, intrinsically, as a real decision with an audit
  trail.
- **Payoff:** if state machines are extrinsic, a state machine's machine version needn't match the item's type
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
  as it was and no portfolio becomes non-conforming. What changed was the approval state machine. Many
  changes that look like item type changes may really be changes to extrinsic things.
- **Open:** whether some state machine outcomes are genuinely intrinsic (e.g. a signed contract).

**Agreed (user): a state machine could carry properties of its own.** Not implemented, but valuable.
Example: the portfolio reaches legal review; lawyer X has questions and wants to talk to editorial: who
in editorial signed off?

**Proposed:**

- A state machine run is its own record, with its own data (who signed off, notes, conditions, assigned
  reviewer), defined by the machine version: extrinsic data with its own schema.
- Two kinds of answer to "who signed off?": the **audit** of the act (who took the transition, when;
  automatic, always there) and **state machine properties** (what participants recorded: notes, conditions,
  named approver). Both are about the state machine, not the portfolio.
- Conformance then exists for state machine data too, per machine version, independently of item data.

**Agreed (user):** state machines can't be *completely* independent of an item's properties; that would
be a step too far.

**Proposed: extrinsic, not independent; the dependency runs one way.**

- **A state machine may read item data.** Guards: "can't send to legal review without at least one photo".
  Checked mechanically: a machine version is compatible with the type versions whose data its guards
  can read.
- **A state machine may write item data,** through acts. Those are ordinary item writes, under the same
  conformance rules (lenient/strict, no downgrade) as any writer.
- **The item never depends on the state machine.** An item's conformance, and its type's requirements,
  never mention state machine state. A rule like "a resolution note is required once resolved" is a guard
  on entering *Resolved*, owned by the machine, not a requirement owned by the type.

**Agreed:** no case yet of an item depending on its state. **But the one-way rule doesn't settle
conformance in every respect.** Example (user): a Jira-like story can't move from Open to In progress
unless its points are set.

- **Missing value: no problem.** A story with no points can't start; that's the guard doing its job.
- **The item type changes under the guard: the open problem.** Story v2 replaces `points` (integer)
  with `size` (S/M/L). The machine's guard reads `points`. A story in Open whose data moves to v2 has a
  state machine whose guard no longer fits its data. The dependency runs one way, but promoting the item can
  still break the state machine that reads it.
- **Granularity limits it:** only guards that read a changed element matter, and only those still
  reachable from the state machine's current state.
- **Open: what then?**
  - (a) promotion waits while an incompatible state machine is in flight (the state machine blocks the item:
    item-on-state dependency by the back door);
  - (b) the state machine moves to a compatible machine version (mapping/bridge again);
  - (c) the draft refuses a type change that breaks a machine with state machines in flight unless it comes
    with a compatible machine version;
  - (d) a machine version states its guard per type version it supports (v1: points set; v2: size set),
    so one machine version stays compatible with both.

**Worked example (Story).** v1: `points` Integer, optional. State machine: OPEN → IN PROGRESS (entry guard:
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
state machine state is incompatible with v2 either.

**Proposed: refine the one-way rule.** Two separate questions:

- **Does the item's data conform to v2?** Decided from its data and the type version alone; type
  requirements never mention state. (The one-way rule, unchanged.)
- **Can the item move to v2?** Its data conforms, *and* every state machine it's in stays compatible: the
  guards and bindings still reachable from its current state work with v2's data.

So state never makes an item non-conforming, but it can matter to whether it moves. Ties to options
(a)–(d) above: (a) is "don't move"; (c)/(d) make sure the second question always has a yes.

**Open (user):** a state is just a position marker (setting aside state machine variables). There may be
something to **state machine conformance** as opposed to item type conformance, at least for its
data. But maybe not: conformance may not be truly separable if there's any dependency, even one-way.

**Proposed: conformance is separable; compatibility is the joint.** Three relations:

1. **Item conformance:** an item's data against its type version.
2. **State machine conformance:** a state machine run (its position, and its own data if it has any) against
   its machine version: the position exists in that machine; state machine data meets its requirements.
3. **Compatibility:** a machine version against a type version, through the guards and bindings that
   read item data. Decided from definitions alone, not from any item's data; per run, only the part
   reachable from its position matters.

Each thing's conformance is judged on its own data against its own definition; the dependency lives
entirely in (3), between definitions. Moving an item up needs (1) for the new type version and (3) for
its state machines; moving a state machine to a new machine version needs (2) and (3).

**Agreed (user): the split doesn't remove the chicken-or-egg trap.** The item's data fits v2, but it
can't be promoted because a state machine it's in is incompatible with v2 (its state doesn't exist for the
new version, or exists but is mechanically incompatible).

**Proposed: the trap can't be dissolved, but it can be ruled out before apply.**

- The trap needs both: the item can't move ((3) fails for its current machine version) *and* the
  state machine can't move (no machine version compatible with v2 has its position, or offers a route).
- Both are facts about definitions plus which positions are occupied, so the draft can list every
  trap before apply: "Story v2 is incompatible with State machine v1 from IN REVIEW; 37 stories are there;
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
- **A state machine both reads and writes item data,** so it's exposed in both directions; that's why it
  traps more easily than a pure reader or writer.
- **Promotion never traps a state machine through its reads after a pure narrowing** (v2 items are valid v1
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
- **for each state machine position an item may be in:** stays as is (compatible), goes to a mapped
  position, or the guard is restated for v2;
- **when it's taken:** automatically when a write makes the item fit; by an explicit act; or by a
  transformer, only where the value is derivable from real data;
- **enforcement:** lenient or strict, scheduled.

What it pulls together: lenient/strict (§5–6), bridges and mappings (§8), visibility (§7), the
consistency rule against traps (§9: every occupied shape and position has a path), and variance (§10:
narrowings need values supplied; widenings need readers restated).

**Open:** whether the path is authored by admins or derived by the system (likely derived where
mechanical, authored where meaning is involved); how paths compose (an item on v1 when v3 exists).

## 12. Worst case: a composite state machine

**Example (real-world product pre-production tracking).** Product approval: Proposed → three parallel
approvals (cover art, editorial, illustration; each REQUESTED → REVIEWING → APPROVED / DENIED, DENIED →
REQUESTED) → Awaiting ISBN once all three are approved → Done. The three flows were semi-independent.

**Proposed:**

- Drawn as one machine, a position is a combination ("cover: APPROVED, editorial: REVIEWING,
  illustration: DENIED"), and mappings and paths have to cover every combination.
- **Composed instead:** each approval is its own extrinsic state machine with its own version; the outer
  state machine reads their states (its gate: all three APPROVED), like the Jira story and subtasks.
  Adding legal review to editorial is a new editorial version only; cover art, illustration and the
  products in them are untouched.
- By variance (§10), the outer state machine is a reader of the inner states: affected only by changes that
  widen or remove what it reads (dropping or renaming APPROVED), not by a stage added before it.
- Positions stay single per state machine, so mappings and paths stay about one state.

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

## 20. Versions, revisions and conformance (user, 2026-11-15/16)

### 20.0 Current position (consolidated 2026-11-30; supersedes anything conflicting elsewhere in these notes)

The rest of §20, and §22–§42, are the record of how we got here, including reversals. This replaces the
2026-11-27 consolidation.

**Since then (§33–§42):**

- **Transitions:** transitional settings open visible, measured transitions toward the latest; promotion
  to the newest revision met is revived.
- **Schema representations:** admin schema vs user read representation vs user write representation
  (create schema + per-item update descriptor).
- **Access, expressed in roles and categories:** creator, viewer and editor roles; roles are the unit of
  assignment; categories are applications of facts; enforcement (markers for reads) is unchanged
  underneath.

**Since then (§30–§32):** the incremental model (governing implementations, move-together groups, gap
data) was judged too complex and withdrawn. It's replaced by:

- **One item, one revision, per axis.**
- **Two new property usages.**
- **A separate relational axis.**

**The goal (user, 2026-11-27)**

- **Let the schema change over time,** with tools that make changes less painful (no downtime, no user
  blackouts), but never so far that the system becomes overly complicated.
- **Schema changes are relatively rare, and purposeful.** People think holistically: "item X used to
  contain that, and now it contains this".
- **Admins define what an item type "is now",** and users and admins have tools to bring all items into
  alignment with it.
- **Blast radius and conceptual complexity are the deciding criteria.** No "split-brain": an item is
  never seen through one revision for some things and another for others.
- **The system offers options and guardrails, and doesn't police usage.** Decision-makers get the tools
  to make an informed choice (the changeset → impact → sandbox → decide workflow).

**The foundation: concept, contract, shape (agreed)**

- **An item type is a concept** ("a Product is a Product"). Versions realize it over time.
- **Semantics (contract) vs mechanics (shape), kept apart.** Item types are treated like classes with
  interfaces:
  - **Shape** is private.
  - **The contract** is public:
    - **Accessors**, e.g. `IProduct.isEmbargoed()`.
    - **Methods:** internal only, mapped to setters. Their authorization belongs to whoever uses them.
  - **Links have contracts too:** `ILink<IProduct>` with `target()` and the link's own terms
    (`isActive()`).
  - **Traversal** goes through relationship terms in the source type's contract
    (`ICover.products(): List<ILink<IProduct>>`), created only for perspectives consumers need.
- **Nothing outside a type or link reaches into its shape.**
- **Contracts exist to ease schema evolution only.** They play no part in projections.
- **Granular and coarse contracts are both available.** Admins choose.
- **Contract signatures:**
  - Declared at the concept level, keyed by ID.
  - Adding one is free. Removing one needs every consumer to stop using it, in the same changeset.
  - Contract versions are for audit only.
  - Traits and supertypes can declare signatures, with default implementations, and may have no
    properties at all.
  - Consumers can use any term available on their type.
- **Implementations are pinned to versions and revisions** (the user isn't opposed; it helps admins
  reason). Changing one is a patch (version.revision.patch).

**Where an item is: two axes, one lens each**

- **Structural version (S), agreed (stipulated "for the moment"):**
  - The item's property definitions together make up its structural version.
  - Each item exists at exactly one S.
- **Relational version (R), agreed (stipulated "for the moment"):**
  - The item's link definitions (targets, cardinality, link properties) make up a relational version.
  - Every item also exists at one R.
  - **Agreed (user, 2026-11-27, "more or less... inevitable"):** R is tracked *per perspective*
    (Product.covers, Product.contributors each separately). A Product is then "current on covers,
    behind on contributors".
  - **Proposed:** record only the exceptions, i.e. perspectives where the item is behind.
- **The isolation the user wanted:** an item property change never touches relationships, and a link
  change never touches structure. Link property changes do belong to each side's relational makeup.
- **Link property values count toward that relationship's conformance** on both ends, under the same
  rules as item property values (agreed). A non-conforming link holds back only that one relationship.
  Fixing the link fixes both sides.
- **Within each axis:** a shape change makes a version, and a constraint change makes a revision.
- **Implementations line up with the axes** (proposed):
  - Property terms are implemented per S.
  - Relationship and link terms are implemented per R.
  - Composite terms are written only over other terms.
- **An item moves only when it fully conforms** (agreed):
  - automatically, by promotion after apply, or on the write that completes it
  - deliberately, by a targeted save that fully conforms. A partial one is refused, with the gap shown.
- **The target is always the latest** (agreed, §33). If 1.5 exists, a 1.3 item aims at 1.5, not 1.4.
- **Promotion goes to the newest revision the item fully meets** (agreed, revived §33), per axis and per
  perspective, so intermediate levels record progress. When no item remains at a revision, its pinned
  implementations are marked **retired**. Conformance never decreases.
- **Edits in place are lenient,** within the item's own revision. Writing what its revision doesn't have
  is a move, not an edit.
- **No partial progress, no "gap data", no stored staged moves** (agreed).

**Where each change lands**

| Change | Lands on |
|---|---|
| Item property: shape | that type's structural **version** (+ implementors/subtypes) |
| Item property: constraint (incl. required) | that type's structural **revision** |
| Cardinality | that side's relational revision (for that perspective) |
| Target widened | the owning side's relational version (for that perspective); types gaining or losing the far perspective likewise |
| Target narrowed or lateral | a **new link type** |
| Link property | both sides' relational revision or version (for that perspective) |
| Implementation | patch |
| Names | global and immediate, through the schema revision |

- **The revision test:** does the change make an already-valid request invalid?
- **The version test:** shape.
- **Controlled list compatibility** is a set relation (proposed, §27). A list value's identity is the
  value itself.

**Property usages (agreed 2026-11-27)**

| Usage | Create | Update | Existing items |
|---|---|---|---|
| optional | may omit | may omit or clear | — |
| required | must supply | must keep | missing → non-conforming |
| **required on create** | must supply | needn't supply; **can't clear once set** (a ratchet) | conform without it, and promote at once |
| **deprecated** | can't set | **frozen: can't change** | values stay readable until removal |

- **Removal makes the system act as if the property never existed.** It's the final step in retiring a
  property.
  - It doesn't require prior deprecation; admins decide.
  - Surplus non-conformance is gone as a concept.
  - The ledger keeps history (assumed).
  - Removal is blocked while implementations reference the property (proposed).
- **Example:** Product 1.3 → 1.4 adds a required-on-create property. Existing Products are **1.4**. The
  difference is only the create-time rule they faced. 1.4's implementations handle the property's
  absence.
- **Pattern:** a shape change can be done as "add a new property (required on create) + deprecate the
  old one". `isEmbargoed()` = `status` if present, otherwise the deprecated `embargoed`.
- **Tightened constraints have no ratchet** (agreed). They're handled by bulk migration where a rule
  can do it, and otherwise per item. Items with now-invalid values stay at their revision until fixed.
- **Links (agreed):** link properties may be required on create too. New links need them; old links
  conform.
- **Cardinality** (proposed): one range plus a mode:
  - **all items** (retroactive), or
  - **items created from now on.** Items created earlier may stay as they are: below the minimum, or
    over the maximum but only able to shrink.

  The real split is *created before the rule* vs *created under it*.
- **Retroactive rules are what make links hard** (user's insight). Going-forward forms mean nothing
  becomes non-conforming, so both sides promote automatically. The 3-legged race returns only if admins
  deliberately choose a retroactive rule.

**Migrations and guidance (agreed)**

- **A migration is a definition** ("here's the transformation"), **separate from execution** ("apply
  it"). It lives outside changesets.
- **Bulk execution** is admin-only, authorized in person or by request and approval. Composition is
  through the choice of target.
- **The definition also drives per-item recommendations.** When a user opens an item the migration
  couldn't fully move, its result is computed and prefilled, along with what only a person can supply.
  One full save moves the item. Nothing is stored on the side.
- **Single → list will almost always be bulk-migrated.** "Required now for everyone" usually can be too.
- **The gap advisory** (single-item reads only, bounded by grants) guides users toward the latest.
- **Impact analysis before applying a changeset** is useful whatever else is implemented (agreed). It
  covers:
  - discarded values
  - affected items
  - broken terms and their consumers
  - implementations needed
  - grants on removed or replaced properties
  - overlapping changesets
  - sandbox marker changes
  - suggestions (e.g. "make it required on create instead")

**Transitions (agreed, §33)**

- **Transitional settings are statements of intent, each opening a transition with an implied target:**

  | Setting | Target |
  |---|---|
  | required on create | required |
  | deprecated | removed |
  | cardinality "from now on" | all items |

- **Conformance vs completeness:** a 1.4 Product lacking a required-on-create value is conformant but
  incomplete. Completeness is derived (a query), never stored.
- **The consequence (perhaps the only one for now): a metric.** The count of items not yet at the
  target, over time. Stalled transitions are flagged (proposed: admin UI list with counts, trend, age;
  impact analysis says "this opens a transition"; ongoing upkeep listed).
- **Closing the loop:** at (or near) zero, the system suggests the final step as a changeset.
- **Users** see suggested backfill in the gap advisory, only on items they're already editing.

**Consumers (agreed)**

- **Marker decisions:**
  - Policy over contracts. "The decision is the decision."
  - One current version, from the source item's perspective.
- **Access markers** transcend item versions. They go stale only through policy change (the
  re-evaluation job: batched, admin-started).
- **State machines** use contracts only: guards read accessors, and actions call methods. Only the
  current version is in effect, and transition grants govern access.
- **Forms:** for creates, forms prompt for the latest shape's properties and links, as the role allows
  (§37.4). Whether methods are needed anywhere is open.
- **Grants** are bound to properties, by identity, and are derived from roles (if the mechanism stays,
  open).
- **Roles** are bound to their own type's latest definitions for writes, and read related types through
  contracts (below).

**Schema revision and the rules**

- **The schema revision** is a global UTC-millisecond identifier. Only an applied changeset with schema
  changes makes one. Every request is interpreted in one (its dialect for names).
- **Rules:**
  - **0.** Every request has a schema revision.
  - **1.** An item is read as the data it actually holds, at its revision(s). Nothing is fabricated or
    translated (restated, proposed). A removed property's values simply aren't there.
  - **2.** Round trip.
  - **3.** Names are global and immediate.
  - **4.** Creates target the latest. Updates are edits in place or full targeted moves.
- **Data valid when it was set isn't wrong.** Updates are lenient, and conformance must not decrease.

**Registry (proposed)**

- **Per item:** S, the per-perspective relational exceptions, and the base (history).
- **Per link:** nothing separate. Its values count toward the perspectives.
- **The ledger** records conformance history.

**Links (agreed unless marked)**

- **Items are their own thing.** Each end's item type owns its perspective.
- **A link write is held to the cardinality constraints of the definition version being written.**
  Contracts can't break definitions.
- **New links conform to the latest.**
- **Link mutators change link properties only.**
- **A relationship term may map to several link types,** with caution.
- **There's no depth limit.**
- **Markers are not a channel between items.**
- **A shared link with ends at different relational versions** (proposed): a link write is held to both
  ends' latest. It promotes an end that then fully conforms, or is refused. Going-forward forms make
  this rare.

**Schema representations (§34; agreed unless marked)**

- **The latest definition is (almost) the whole readable surface.** Removed means never existed;
  deprecated stays until removal; older items only *lack* things. The one exception is an **alternate
  shape in use** after an in-place shape change (proposed: allowed, annotated with a count, retired when
  the last item moves).
- **Three representations:**

  | | Type scope | Item scope |
  |---|---|---|
  | Admin | the admin schema: IDs, structural and relational histories, revisions in use/retired, open transitions, implementations | — |
  | User, read | the read representation: projectable surface, deprecated flag, alternate shapes | the item's data, as held |
  | User, write | the **create schema**: no transitional concepts at all (required on create *is* required, deprecated is absent) | the **update descriptor** |

- **The update descriptor** (derived on single-item reads, never stored): the create schema adjusted
  for this item and principal. It covers permissions, ratchets and freezes, cardinality allowances,
  conformance gaps, recommendations, held shapes, and whether the item is deletable. It's a snapshot;
  every write is revalidated (schema revision + item revision stamp).
- **No combined response.** Users never project and write at once; a write screen makes separate
  requests (a picker projection uses the read representation).
- **Projections:** requests unchanged; values returned as held; items annotated only where behind;
  perspectives always projected as lists; optional conformance filter (proposed). Contracts stay out.

**Access: expression vs enforcement (§35–§42)**

*Principles (agreed):*

- **The access model is a common frame of reference** for admins (configuration SMEs) and users
  (real-world access SMEs). It must be intuitive to a non-admin; people think in concrete examples,
  and admins translate them into rules.
- **Expression is separate from enforcement.** Admins and users discuss roles, categories and the
  sentences they read back as; the system compiles them into markers, grants and checks.
- **Express intent; the system derives the mechanics.** "Trade Cover Authors set covers for Trade
  Products" implies the item create, required properties, the link and its required link properties.
  Admins never grant those separately.
- **Each CRUD conversation has its own surface.** Cross-scope issues are consistency findings, never
  prerequisites.
- **Permission is a layer over the data model.** Required properties, cardinality and the like are never
  violated, by anyone, admins included. Roles only narrow.
- **Governance follows ownership, and people think of one thing through its relationship to another.**
  Conditions on related items are a central case.
- **Writing requires reading.** Writes carry more consequence (integrity, compounding) than reads
  (disclosure).

*Enforcement (agreed):*

- **Access markers stay exactly as they are for reads:** item filtering into the register, property
  filtering out. Marker decisions never read markers.
- Marker decisions are a closed, sealed predicate set; contract implementations will use a controlled
  vocabulary too, so the path data → contracts → markers stays analyzable (forward and backward).

*Categories (agreed unless marked):*

- **"Category" is the conceptual word, "marker" the mechanical one.** Admins design **category
  decisions**.
- **Definition vs application:** facts are *defined* once, as terms of their type (`isEmbargoed()`,
  `owner()`); categories are *applied* by decisions that reference those terms ("define once, apply
  anywhere"). A Cover reacts to Product *facts*, never to Product's applied categories.
- **Two conversations:** how a Product gets its categories, and how a Cover reacts to Product facts.
- **Vocabulary (proposed):** present terms as "facts a type provides"; avoid "contract" and "interface".
- **Reads are additive (proposed):** no deny rules. Negative statements ("only group admins ever see
  embargoed Covers") are obligation checks.

*Roles (agreed unless marked):*

- **Roles are the unit of assignment.** Users and groups are assigned roles, nothing else. Groups are
  org structure (a group holding a role is shorthand for its members). Admins author roles; grants, if
  kept, are derived.
- **System users and feeds** are ordinary principals holding roles.
- **One role per scenario by default;** reuse is through membership.
- **Three kinds:**

  | Kind | Question | Applies to | Conditions |
  |---|---|---|---|
  | **Creator** | may this new item exist? | the whole proposal, incl. links | allowed/pinned values, conditions on related items, must provide; pre-fills |
  | **Viewer** | what may I see? | existing items, by category | which properties and perspectives |
  | **Editor** | what may I change? | existing items, by category | which properties and perspectives, optional allowed values, delete (stated explicitly) |

- **Creator roles:**
  - Replace `item-type:create`. Holding any creator role for a type is the first gate.
  - A create is authorized by **one** role satisfying all its conditions; allowed values aren't merged
    across roles.
  - Optional properties are allowed implicitly (subject to allowed values); deprecated are excluded.
  - **Pre-fills live on the role** (no type-level defaults); a pre-fill is the user's value once
    submitted.
  - **Multi-item creates:** one role per item, atomic; related-item conditions see the proposal.
  - **Roles and versions:** a role writes its own type's latest structural and relational definitions,
    and reads related types through contracts. The far side's latest cardinality is the data-model
    floor.
  - **Imply no read.** Missing read is an admin warning, sharpest when creators couldn't see what they
    just made.
  - **Visibility of the result is computable in advance** (§43): at configuration time (always / never /
    depends on X), live in the form, and exactly at save. **The user is warned before creating an item
    they won't be able to see; the create isn't refused** (agreed).
- **Viewer roles:** a category (which items) plus parts (properties, property groups, perspectives).
  Additive.
- **Editor roles:**
  - **Imply read of what they edit** (same items, same parts). No duplicate viewer role. Effective read
    = viewer roles ∪ editor scopes. Reading *related* items isn't implied (an obligation).
  - **Hand-offs are allowed:** an edit may move the item out of the editor's own scope (Clubs user
    re-owning a Product to Trade). Allowed values are what limits hand-offs. Proposed: warn the user
    before saving.
  - **Link edits from either side:** a link add/remove is allowed when the user holds an editor role on
    either end's type that covers that link list, with its conditions. Nothing is editable unless a role
    grants it. Conditions on related items narrow it; the far item must be readable. (Proposed: an
    optional "governed from X" guardrail warning.)
  - **Delete:** an explicit capability of an editor role. Far-side minimums block it; the user resolves
    that in the same transaction (delete or relink the dependents), no cascade. Delete isn't offered when
    it's known not to work. Delete = a final "item deleted" ledger entry (timestamp, principal), then
    removal from the register. Proposed: removed links get their own ledger entries; commit-time check
    is authoritative, with a generic error on hidden blockers.
- **Roles evolve with the schema,** in the same consistency check; impact analysis reports role effects
  in intent terms. Roles live in changesets and sandboxes.
- **Obligations:** implied requirements between roles (e.g. a Cover author must read the Products they
  may link to) are tracked: outstanding before the other surface exists, findings after.

*Worked example (Products, §42):* stewards are product admins (create, edit, delete, all Products, all
properties); everyone else sees Active Products (general properties); each business unit's viewer role
sees its own fields on its own Products; embargo hides Covers, not fields.

*Code finding (§37.4):* today a non-admin can't create a Cover with its required Product link (a new
item has no markers, and link writes need grants under both endpoints' markers).

**Changesets and sandboxes (agreed, unchanged)**

- **Changeset:**
  - A draft set of any changes: durable, shared, revisioned.
  - Applied atomically. Every edit gathers into one.
  - The unit of compatibility.
- **Sandbox:**
  - An isolated overlay for evaluating a changeset.
  - Bound to at most one changeset. Alternatives are tried by forking the changeset.
  - Its API is `/api/sandbox/{id}`, and the UI calls it "sandbox mode".
- **Rebasing is changeset rebasing.**
- The grants and group drafts built so far should be separated into the two concepts.

**Open**

- **Cardinality as one range plus a mode, with the max ratchet** (versus the rejection of ratchets for
  item constraints).
- **Whether going-forward forms become the default** for link rules on existing types.
- **Target widening:** relational version or revision.
- **Notation:** S, R, schema revisions, changeset revisions.
- **State machine change:** items mid-flow.
- **The security-tightening re-evaluation window.**
- **Virtual properties.**
- **Processes.**
- **Strict and integrations (held).**
- **Future topic:** cross-environment promotion.
- **Access (§35–§42):**
  - grants under roles (§45): agreed they stay, stored, derived from roles (the source of truth);
    proposed: one grant shape with optional conditions and provenance
  - (agreed §45) roles, category decisions and user/group → role assignments are all authored in
    sandboxed changesets; assignments too, for now
  - whether roles spanning scenarios are disallowed or discouraged
  - whether methods are needed at all
  - categories as the only cross-type concept in expression, vs categories as applications plus facts
    (user leans to the latter)
  - named vs derived categories; same-type category composition and cycles
  - disclosure in explanations and refusals ("who can", hidden blockers)
  - relationship-based write rules (principal-relative, e.g. individual editors per item): only when a
    real case needs them
  - whether any link needs both-side consent
  - intake (creators deliberately giving up access)
  - the item constructor alternative (raised by the user, not favored)
- **State machines (§44):** agreed they're extrinsic to the item (workflow, not classification); the
  mechanism stays as-is until real-world feedback. Open: core vs processes, gating vs driving across
  items, workflow state as a fact, moves as a role kind, items mid-flow on definition change.
- **Deferred:** examples as living tests.

**Superseded or set aside**

- **2026-11-28 to 11-30:**
  - Marker-based create checks and "creates ignore property grants"; `item-type:create` as a grant.
  - "Escape through a default" for required link properties; type-level defaults.
  - Getter/setter coverage (relationship methods such as `setProduct`) for creates.
  - "Category decisions replace contracts."
  - "Roles are current-only like marker decisions" (corrected: bound to their own type's latest).
  - "Editor requires a viewer role" (now: editor implies read).
  - A per-side "editable" switch for link lists.
  - The value-to-group mapping for cohorts (set aside in favor of explicit roles).
  - "Cohort" (now "role"); "authoring cohort" = creator role.
  - A combined read+write schema response.

- **2026-11-27:**
  - Incremental progress across revisions.
  - Governing implementations per term or group, and move-together groups (the "split-brain").
  - "Items aren't at a version"; gaps-with-freshness as the registry core.
  - The overlay as a concept.
  - Stored staged data (pending moves).
  - The user's 2026-11-23 hypothesis "link changes revise item revisions", replaced by the relational
    axis.
  - "Removal requires prior deprecation" (my proposal).
  - Surplus non-conformance.
  - Option 1, sequencing revisions as the norm (the user doubts it).
- **2026-11-21 to 11-23:**
  - Option (d).
  - "Treat absent as new".
  - Cross-item groups.
  - Contracts in projections.
  - The link type owning targets and cardinality.
  - The lighter "perspectives at the concept level" alternative.
- **2026-11-20 (by contracts):**
  - Pipelines bound to item revisions (§24).
  - Association options (a)/(b).
  - Decisions bound to link revisions.
  - Demeter-style pipeline rules.
- **Earlier:**
  - "Optional addition is a revision"; names inside revisions.
  - "Strict = zero window".
  - The old major.minor.patch.
  - "Draft" as an environment.
  - "Reads at the latest revision".
  - "Open a crossing"; partial migrations.
  - Schema evolution notes: "narrowing creates a version"; "promotion recalculates markers";
    "simple changes commit immediately".

### 20.1 The record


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
  made, items partway through a state machine, running processes. That's when a version is needed.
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

**Two baseline rules (user, 2026-11-15):** (1) all items are read with a specific version/revision;
(2) any data read at a version/revision must also be writable at that version/revision.
(1) agreed. **Proposed qualifications to (2):** "writable" means *expressible as a write* (the
round-trip law, §18): what a read returns can be sent back unchanged through the same
`version.revision`. Whether the write is *accepted* still depends on (a) write grants (nothing
bypasses write rules) and (b) whether that version/revision is still open for writes (strict
closes V1 while it stays readable). It applies to strict reads; values a loose read adds with a
label (§16) aren't part of that revision and are visibly read-only there. System-managed values
(state machine state, ids) are read but changed only through their own mechanisms.

**Rule 2 restated (user):** data returned at a given version/revision must be expressible as a write
at that version/revision, with exactly the property names, property types, link names, property
values etc. that are valid *at that version and revision*. Agreed (user): write grants are the
ultimate baseline; closed versions refuse writes without breaking the rule. **No "loose read" as
such (user):** data pertaining to later versions will be segregated in the response from the item
data; not designed yet. (V1/V2 concerns set aside while the rules are established.) Open: state machine
state and ids, which are returned but changed only through their own mechanisms; perhaps also
outside the item data, like the segregated later-version data.

**Terminology (user):** "lifecycle" in an earlier screenshot was just a state machine's name, not a
concept; these notes now say "state machine" throughout. Don't get hung up on state machines yet:
they'll likely arrive at some of the same guidelines as items, once we get there.

**Rule 3 (user):** items at version X are always returned at revision Y at projection time, where Y
is the latest revision for version X.

**Proposed reading / questions:**
- An item is returned at *its own* version, never converted up or down; a query over mixed items
  returns each at its own version's latest revision. The response says which `X.Y` each item is at.
- Writes carry the `X.Y` they were built against, and an older revision of an open version stays
  writable: a read at 1.3, then 1.4 published (rename), then a write at 1.3 still succeeds. That's
  what keeps the `displayName` race (above) closed under rule 3.
- Held (user): an integration question, separate for now. Does rule 3 apply to every caller, or to
  the projection layer, with views translating to an
  integration's pinned revision (otherwise a 1.4 rename or optional addition reaches a Jackson
  consumer that expected 1.3)?

**The three rules are "pretty good" (user).** Next: types of incompatibility. Two come to mind
(user): **(1) structural** and **(2) value**.

**Proposed reading:**
- *Structural:* the data's shape can't be expressed at all: the property doesn't exist, its type
  differs, single vs multiple, a link type or perspective that doesn't exist. Violates rule 2's
  "expressible".
- *Value:* the shape fits but the value isn't valid: not in the controlled list, out of range, too
  long, more values than the max (5 values in a max-4 list). Expressible, but not accepted.
- Open: where "required but missing" falls (absence of a value, not a wrong shape: value side?).

**Why value incompatibility is hard (user example, Product).** `businessUnit`: single string, required,
backed by a controlled list. Product is at 1.0; 10,000 products; the list unchanged for years. Users
want cleanup: an admin removes some business units that no longer exist from the list. Not
structural (still a single string). A revision? Arguably not: what happens to products whose value
*is* one of the removed ones?

**Proposed:**
- Rule 2 answers it: a product at 1.1 holding a removed value would be returned with a value not
  valid at 1.1. So if any item holds a removed value, it isn't a revision. Removing list values is a
  narrowing (requirements tighten), and the affected products can't all be corrected at the switch.
- **The classification can depend on the data, not only the definition.** If no product holds the
  removed values, nothing is invalidated and a revision is enough. So ntrloc computes it against live
  data in the draft ("312 products use the removed values"), and re-checks at the switch, since a
  writer could set one in between.
- Controlled lists are shared, so the check covers every property backed by the list, across item
  types (cascade, as with links, §17).
- Two different intents behind "remove":
  - *Retire:* no new uses; existing values stand (the product really was in that unit). Rule 2 then
    needs a retired value to stay valid when written back unchanged, while refusing it as a new
    choice. That could stay a revision.
  - *Correct:* existing values must change (units merged). A version, filled in gradually or by an
    agreed mapping (old unit → new unit) attributed to the migration.

**Is one concept of conformance enough? (user)** Structural conformance and data conformance are
related but not the same. The user also flagged an assumption in my reply: I said the product "is
returned at 1.1", but the example never mentioned a revision.

**Assumptions that reply made (examined):**
1. That changing the controlled list changes Product's definition at all, so it must land as a
   Product revision or version. But the list is a separate, shared element; Product still says
   "single string, required, backed by that list", exactly as at 1.0.
2. That validity lives in one place: an item is valid iff it matches everything at its
   version/revision, so value validity (list membership) is part of the version.
3. That rule 2's "property values valid at that version and revision" covers value validity, not
   only the shape.

**Proposed alternative, following the user's split:**
- *Structural conformance* is bound to the version: can the item be expressed at its version (names,
  types, single vs multiple, link types)? This is what versions protect.
- *Data (value) conformance* is measured against current constraints (list membership, ranges,
  required values) and isn't versioned. An item can be structurally at 1.0 and still hold a value
  that's no longer valid.
- The list cleanup then creates no version and no revision of Product: 312 products are flagged with
  value issues and fixed gradually, by people, with an audit trail.
- A newly added required property would also be a data-conformance issue, not a structural one,
  which fits the user's earlier point that forcing new required fields needs no version.
- Open: rule 2 would then be about structure, plus "values as stored", with value validity separate.

**Minimal and maximal conformance (user, spitballing).** Not all the assumptions above are
unwarranted. Drawing: Item X (a circle) beside Item structure 1, which wholly contains Item
structure 2; "Where does the item fit?" Idea: separate conformance into *minimal* and *maximal*.

**Proposed reading:** one definition, two boundaries.
- *Minimal* (outer box): what an item must meet to be valid at all at its version: expressible, the
  right structure. Versions protect this boundary.
- *Maximal* (inner box): everything currently demanded, including value rules (today's list, required
  values, ranges). An item can be inside the outer box and outside the inner one, e.g. a product
  with a retired business unit.
- Possibly: a version is needed only when the *minimal* boundary moves; the maximal boundary can move
  within a version.
- Writes: values a write *sets* must meet maximal; values it leaves untouched need only meet minimal.
  That covers the helpdesk (fill in gradually) and "retire" (an unchanged retired value round-trips,
  a new choice must be current) with one rule, and keeps rule 2.
- Eventual full conformance = every item inside the inner box; the share inside is the metric.
- Open: what exactly the minimal boundary contains (structure only, or a value floor such as type
  validity?).

**Back to variance (user): "arriving at covariance again via a different path".**

**Proposed connection to §10:** the two boundaries are the two directions of variance.
- *Minimal = the reader's contract (covariant).* A reader can rely only on what every item at the
  version guarantees; any item inside the outer box is safe to return. Widening it breaks readers,
  so moving it outward needs a version.
- *Maximal = the writer's contract (contravariant).* What a write sets must meet the inner box.
  Narrowing it breaks only writers, who get a clear refusal; readers are unaffected, since they
  were promised only minimal. So it can tighten within a version.
- Always maximal ⊆ minimal.
- This may dissolve the 4 → many worry: if the reader's contract is "a list" (structure), the max
  count belongs to maximal, and raising it is no version. Single → multiple changes the outer box:
  a change of kind, as agreed.

**Agreed (user), back to the controlled list:** the products holding a removed business unit can't
be changed by us, and needn't be: the value was valid when it was set, and there's nothing wrong
with that. What *would* be wrong: hiding that data, or, worse, overwriting it later without anyone
knowing. This goes to the heart of heterogeneous data management in ntrloc.

**Two scenarios (user drawing, interpretation confirmed).** Top: Item X (square) beside structure 1
containing structure 2 (both squares); X fits 1 but not 2 (too big): value incompatibility.
Bottom: Item Y (square) beside structure 1 (square, fits) and a separate structure 2 (a triangle):
a change of shape, structural incompatibility.

**Agreed (user):** a change of shape is where versions are mandatory. Some items may happen to fit the
new structure, but some may not. **Leaning (user):** the controlled list cleanup should not need a
version: Product's shape didn't change, its values did. A *value narrowing*, not a structural one.

**Proposed:**
- Boundary: **a version is required iff the shape changes** (a change of kind; existing items might
  not be expressible). Representation changes are revisions. Value-rule changes (list membership,
  ranges, lengths, max count, required-ness) move only the inner box and need no version; possibly
  not even a revision of Product, since its definition didn't change (the list did).
- Adding a property extends the shape compatibly (every item still fits; it just lacks a value).
  Making it required is a value rule. So adding a *required* property would be: a revision plus a
  value narrowing, with no version.
- Consequence to check: the helpdesk case (§5) then needs no version either. Strict vs lenient
  becomes a write policy on the inner box (must every write bring the whole item inside, or only the
  values it sets?), not a version question. That reverses the earlier "forced = version with a
  zero window" proposal.
- Value narrowings can still break internal dependents (a pipeline branch or guard on a removed list
  value). Caught in the draft as a consistency check, not by a version.

**Agreed (user):** helpdesk without a version is fine, as long as the concept holds: nobody is
compelled to fill in missing new fields in order to fix old ones (lenient: a write only has to bring
the values it sets inside the inner box).

**Three levels? (user, "maybe"):** `<major>.<minor>.<patch>`: major = structural version (shape),
minor = data version (value rules, the inner box), patch = interpretive layer (property names,
perspective names, labels).

**Proposed observations:**
- Numbering the value rules earns its keep for audit: the ledger can record which minor was in effect
  when a value was set, which proves "it was valid when it was set" (the retired business unit).
- Callers select major and patch (shape and names they're built against; the rename race), but not
  minor: value rules are always the current ones on writes (nobody may write against an old list).
  So minor is a record, not a contract callers pin.
- Minor and patch look independent rather than nested: a list cleanup (minor) doesn't change names,
  and a rename (patch) doesn't change value rules. Semver resets patch on a minor bump, which would
  make a caller pinned to names see 1.3.2 become 1.4.0 with identical names. Possibly major plus two
  independent counters rather than a strict three-level hierarchy.

**Doubt (user):** it feels like gradually moving version stuff into revision stuff without improving
much; the middle tier still needs other elements kept consistent (marker decisions on removed list
values). Back to usability: the list cleanup should be the *easiest thing in the world*
operationally, not something that suddenly turns into an admin headache.

**Proposed: use the list cleanup as an acceptance test, and hold the numbering.**
- Target experience: in a draft, the admin removes the values. ntrloc says: "312 products use these;
  they keep them, flagged, and users can't pick them any more. 1 marker pipeline branch tests
  'Widgets'; fix it here." The admin fixes it and applies. No version, no numbers shown.
- What the discussion bought, whatever the numbering: a classification of cost. Shape changes are
  expensive (items may not fit; version). Value and representation changes are cheap (nothing has to
  move). The expensive mechanism is reserved for the rare case, which is what keeps the common case
  easy.
- The consistency check is needed under any scheme; it's a draft-time preview (drafts already do
  this), not a versioning problem.
- Whether cheap changes get counters (minor/patch) is internal bookkeeping; decide it later, by what
  audit and integrations need.

**Scenario (user):** Product at 1.0, 6 properties, 10,000 items. An admin adds 2 optional properties.
I said: 1.1 with 8, 1.0 unchanged with 6. **User's challenge:** the properties are optional, so
there's no need even for a revision; no practical advantage in creating one.

**Proposed: agreed, with the test sharpened.** The `displayName` race happened because a rename
changes the meaning of a request that was already valid. Adding optional properties changes the
meaning of nothing already expressible: every read and write built against the 6 properties means
exactly what it did. So Product stays at 1.0, now with 8 properties, and rules 1-3 still hold.
- **A revision is needed when the meaning of something already expressible changes** (a rename, a
  removal), not when something new becomes expressible.
- The one argument for a revision was strict readers (Jackson rejecting unknown fields). That's an
  integration concern, held for views; ntrloc's own UI and tolerant readers are unaffected.
- This reverses the earlier "optional addition is a revision".

**Scenario continued (user):** if the 2 new properties were *required*, that mandates a new revision
(1.1). All existing items remain 1.0-conformant and can't be made 1.1-conformant until the 2
properties are supplied.

**Proposed: agreed; it passes the sharpened test.** A create built against 1.0 (6 properties) was
valid and would now be refused, so the meaning of an already-valid request changed. Notes:
- Conformance is then tracked per *revision* ("1.0-conformant"), a shift from "items are at a version
  only". In effect the data-rules tier is back, under the name revision. Fine, if stated.
- Whether 1.0 stays writable is the strict/lenient write policy: lenient lets existing items be
  edited (and perhaps created?) at 1.0 without the new fields; strict refuses 1.0 writes.
- Consistency: by the same test the list cleanup is also a revision (a write setting a removed
  business unit was valid and now isn't), cascading from the list to every property it backs.
  Acceptable if revisions are invisible bookkeeping to the admin.

**Rule 4 (user):** item *creates* must always target the latest revision. Support for older
revisions applies to updates, specifically for the helpdesk problem. (Answers the open question
above: under lenient, nothing new is created at 1.0.)

**Proposed notes:**
- Every new item is born conformant to the latest revision, so the set of items behind can only
  shrink. That's what makes eventual conformance a real convergence.
- The race still exists for creates: a user fills in a create form at 1.3, 1.4 is published, the
  create is refused. Acceptable if the refusal is clear ("Product now also needs X and Y") and the
  UI keeps what the user entered.
- Integrations that create items have to follow the latest revision; held with the other
  integration questions (views).

**Rule 3 to be rewritten (user):** as written it appears to conflict with rule 1. When creating it,
the user was thinking of presentation (property names, display names etc.).

**Proposed rewrite:** *(3) An item is always presented in the latest revision's vocabulary (property
names, perspective names, display labels), whatever revision it conforms to. The response states
both: the revision it was presented in, and the revision the item conforms to.*
- Reconciles with rule 1: the "specific revision" a read happens at is the latest one at read time,
  and the response records it.
- Two distinct notions per item: the *conformance* revision (what its data meets: 1.0, missing the
  two new required values) and the *presentation* revision (whose names you're seeing: latest).
- `displayName`: a read before the rename presents `displayName` at 1.3; after it, a fresh read
  presents `commonName` at 1.4. A write carries the revision it was built against (1.3), so the
  in-flight edit is still understood: the race stays closed.

**Rule 3, the user's intent (supersedes the rewrite above):** when a presentational element changes
(property name, perspective name, even the item type's name), ntrloc must accept mutations that use
the older names, to avoid read/write races. But every read *after* the change uses the latest names,
so that aspect stops being a concern. Restated: *(3) reads always use the latest revision's names;
writes may use names from the older revision they were built against.* Conformance tracking stays
separate from rule 3.

**Proposed notes:**
- An old name can later be reused for something else (`displayName` renamed to `commonName`, then a
  new `displayName` added). A write's old names are only unambiguous because it carries the revision
  it was built against (rule 1).
- Rule 4 vs names: a create form in flight during a rename hits the same race. Perhaps rule 4 is about
  data rules (a create must meet the latest revision's requirements), while old names are accepted
  on creates as well.

**Concern (user, 2026-11-16): presentational changes can't produce revisions.** Agreed yesterday that
they did; not viable, it would throw off projections. Example: 1.1 adds 2 required properties *and*
renames Product to Book. An existing item is Product at 1.0; once the 2 properties are filled in,
does it "magically become" Book? How do you project across old and new items?

**Proposed: names are global, not part of any revision** (answers §21's "names" question).
- One current vocabulary for the whole system: every read, every projection, every item uses the
  latest names, whatever its conformance. Product → Book renames *every* Product item at once; a
  1.0-conformant item is a Book that's missing two values. Projections never see mixed names.
- Old names live on as *aliases*, accepted on writes so in-flight edits succeed (the `displayName`
  race). Rule: a former name can't be reused while it's still accepted as an alias; that removes the
  ambiguity without writes having to carry a revision for names.
- Revisions are then about data rules only (requirements, list values); versions about shape.
  Names sit outside both, with a history instead of a number.
- Rule 3 becomes: reads always use the current names; writes may use current names or aliases.

**User:** "a nightmare". The simplest approach: presentational names non-revisioned, changes
immediate and global. Keeps projections and the schema simple, but would be guaranteed to break the
read/write race.

**Proposed: global names don't break the race if old names stay accepted on writes (aliases).**
Read `displayName` → admin renames to `commonName` (immediately, globally) → submit with
`displayName`: ntrloc knows that name belonged to that property, and the write succeeds. No
revisioning; reads and projections see only `commonName`.
- What actually threatens it is *reuse*: a name later given to a different element, or a swap
  (a ↔ b). Simplest rule: a name, once used by an element, stays reserved to it (within its
  type); aliases then never need to expire. Releasing a name could be an explicit admin action with
  a warning.
- A payload using both an alias and the current name for the same property is a conflict error.
- Applies equally to item type names and perspective names.

**User:** reuse would be dangerous to support (agreed). But alias management is more for admins to
think about, which can't be ignored. Root of the problem: writes (and requests) use the names their
read gave them. From the rename on, schema requests and projections use the new name; that's fine.
The trouble is something holding an outdated schema representation without realizing it: placing
even *projection* requests with old names, or submitting an item returned before the change.

**Proposed:**
- **Admins never manage aliases.** ntrloc records each rename automatically (it's in the schema
  changelog anyway). The only visible rule: "this name was previously used by X" when someone tries
  to reuse one.
- **Stale representations become detectable, not guessed.** Every schema response and read carries a
  names stamp (a counter that moves on each rename). Requests, including projection requests, send
  back the stamp they were built from. Same stamp: nothing to do. Older stamp: ntrloc translates the
  old names via the recorded renames, or, if it can't do so unambiguously, refuses with a clear
  "names changed since your schema; reload" rather than misreading the request.
- **ntrloc's own UI can avoid the problem entirely** by sending ids on the wire and using names only
  for display. Renames then never affect its in-flight requests. Name-based callers are the
  integration case (held, views).

**Proposal (user): two revisions in a request.** Retrieving the schema returns its revision ("this
schema is at 1.0"). A projection or mutation request includes the schema revision: that's the
*representational dialect* it speaks. A mutation's item update also targets an item at a data
revision (e.g. 1.2, while newer items are at 1.3). The item revision tells us the *data revision*
targeted for that item; the request's schema revision tells us how to interpret the *names* (item
types, properties, perspectives).

**Proposed: yes, it works; notes:**
- Names are resolved to ids at the request's schema revision first; then the item update is checked
  against the item's data revision (lenient), creates against the latest (rule 4).
- **It dissolves the reuse problem:** a name means what it meant at the stated schema revision, so a
  later reuse or swap can't be confused. No reserved names, no aliases for admins to think about.
  Renames stay immediate and global for everyone reading.
- The two are different counters: the schema revision is global (whole schema, any change), the data
  revision is per item type. Distinct names/notation needed to avoid confusing "1.0" with "1.2".
- Requires ntrloc to keep the schema's history (the changelog already does).
- Open: which dialect a *response* uses. The request's (the client understands it) or the current
  one (rule 3), with the current schema revision returned so the client knows it's stale.

**Agreed (user):** a projection response includes the schema revision it's expressed in, matching the
request's. Add a HATEOAS-style *hint* when the response uses an older schema revision than current.
Schema revision format: a timestamp, `YYYYMMDDHHMMSS`, in the spirit of XML version identifiers.

**Proposed notes on the timestamp:**
- UTC, and assigned in one place (the database, in the transaction that applies the change), not by
  a node's clock: the cluster has several nodes and clocks drift.
- Must be unique and increasing: two changes in the same second need a rule (bump the later one, or
  use finer precision).
- A draft switch applies many changes at once; one switch = one schema revision. That makes the switch
  the natural unit.
- A request that names no schema revision: resolved to the current one and stated in the response
  (no unversioned interactions, agreed earlier).

**Agreed (user):** one clock; uniqueness needs milliseconds; no schema revision → current. One draft
switch, one revision, agreed, but the user wants to talk about what drafts mean (an opportunity
for adjustment). Asked: how does all this affect the stated rules?

**Proposed restatement of the rules (2026-11-16):**
- **Rule 0 (new): every request is interpreted in a schema revision.** Stated by the caller, or the
  current one if absent. The response is expressed in the same schema revision, says which, and
  hints when it's older than current.
- **Rule 1: every item is returned with what it conforms to** (version and data revision, e.g.
  Product 1.2), expressed in the request's schema revision.
- **Rule 2: round trip.** Anything read in schema revision S can be sent back unchanged in S and is
  understood. Values as stored are accepted back unchanged, even if no longer valid as a new choice
  (the retired business unit).
- **Rule 3 (replaces "reads use the latest names"): names are global and immediate.** A rename takes
  effect for every request in the current schema revision. A request in an older schema revision
  is interpreted, and answered, in that revision's names.
- **Rule 4: creates target the item type's latest version and data revision; updates may target the
  item's own data revision** (the helpdesk). Names on creates follow rule 3, so a create form open
  during a rename still succeeds.

**Open:** an update at data revision 1.2 when 1.3 is current. Lenient covers *presence* (it needn't
supply 1.3's new required values). But are the values it *sets* judged by 1.2's rules or by the
latest? If by 1.2's, a writer could keep choosing a business unit removed in 1.3 indefinitely.
Suggest: presence by the targeted revision, values set by the latest rules.

**Terminology (user):** "rules" is ambiguous; avoid it. (Use what a revision *requires*, or its
*constraints*.)

**Controlled list revisions (user):** removing values yields a new revision of the list *and* of every
item type using it. `businessUnit` list at revision 1; Product 1.2 uses list revision 1. After the
cleanup: list revision 2; Product 1.3 uses list revision 2. Needed to keep products still at 1.2
editable. User checks the concern: this opens the door to 1.2 products never being cleaned up to
1.3?

**Proposed: the concern is narrower than "never cleaned up".** Two different acts on a 1.2 product:
- *Keeping* its existing value (round trip, editing other properties): needed for editability, and
  harmless. It's reality.
- *Newly choosing* a value list revision 2 removed: the concern. The 1.2 population wouldn't just
  persist, it could *grow* new uses of retired business units, indefinitely.

Editability needs only the first. So: a 1.2 product stays editable, its retired value round-trips,
but a *change* to `businessUnit` must choose from list revision 2. List revision 1 is what 1.2
products are read and kept against; it isn't a menu for new choices.
- "Never cleaned up" is a separate, milder issue: existing values left alone. Handled by visibility
  (how many 1.2 products remain) and, if the admins want, a close date for 1.2 updates.

**User:** the flip side of wanting conformance to increase: ensuring it doesn't *decrease*.

**Proposed: a ratchet.** No write may move an item further from the latest revision. Values a write
sets must meet the latest; values it leaves alone stay as they are. The same family as §6's "an item
never downgrades", one level finer: per value instead of per item.
- Test case: 1.3 requires `weight`; a 1.2 product already has a weight; a 1.2 update clears it. 1.2
  allows that, but it moves the item away from 1.3, so the ratchet refuses it.
- Together with lenient updates: nobody is forced forward, and nobody can move backward. The
  population of non-conforming values only shrinks.

**Question (user):** items more than one revision behind. A Product at 1.1 doesn't yet conform to
1.2, and there's already a 1.3. What then?

**Proposed: there's no chain to walk; only the gap to the latest matters.**
- An item's conformance is the newest revision it fully meets. It needn't pass through 1.2: an edit
  that brings it to meet 1.3 takes it straight there. If an edit makes it meet 1.2 but not yet 1.3,
  that's recorded too (partial progress counts in the metrics).
- What the item "needs" is computed from its data against 1.3 alone ("needs weight and a current
  business unit"), not 1.1 → 1.2 → 1.3. Data revisions have no path, unlike changes of shape
  (versions).
- The write checks stay the same however far behind: values set must meet the latest (the ratchet);
  after the write the item must still meet at least the revision it was at (never downgrade).
- Consequence to check: with those two checks, an update may not need to name a data revision at all;
  the item's recorded revision and the latest are enough. Only creates must meet the latest fully.

**Agreed (user):** if updates don't need to name a data revision, don't require it. The user sees value
in the client being specific, though.

**Proposed:** make it an optional *assertion*, like `If-Match`: a client that sends "this item is at
1.2" gets told if that's no longer true (someone moved it), and the response states the revision the
write left the item at. Clients that don't send it lose nothing.

**Question (user):** an item *can* skip revisions, but *must* it, when more than one behind? Hoped not.

**Proposed: no.** Nothing forces an item forward; it moves exactly as far as its data takes it. Edits
that bring a 1.1 item to meet 1.2 but not 1.3 leave it at 1.2, one step at a time if that's how
people fill it in. Two side effects of "the newest revision it fully meets":
- The ratchet still applies on the way: a value set while reaching 1.2 must meet the latest (choose
  from list revision 2, not 1).
- An item can move *without any edit*: if 1.3 drops a requirement 1.2 added, a 1.1 item that lacked
  only that value now meets 1.3. Its recorded revision is recomputed when a revision is published.

**Question (user): divergent revisions, "stuck" data?** 1.1 has businessUnit `TRADE`; 1.2 removes it;
it was wrong, so 1.3 adds it back. Plus other changes: properties required as of 1.2, more added at
1.3. Can a 1.1 item be unable to reach 1.2 because of one property, and unable to reach 1.3 because of
another?

**Proposed:**
- **Not stuck, because the only target is the latest.** The 1.1 item keeps `TRADE` (valid again at
  1.3) and gets 1.2's and 1.3's required values. It can never meet 1.2 without giving up `TRADE`, but
  1.2 is superseded; meeting it isn't a goal. Under the ratchet the latest is always reachable by
  edits (any value can be set to one valid at the latest; any required value can be supplied). The
  exceptions are shape changes (versions) and permission traps (nobody can write a required
  property), caught as a consistency check.
- **What the example breaks: data revisions don't nest.** 1.3 isn't inside 1.2. The inner box can move
  sideways, not only shrink. So:
  - "The newest revision it fully meets" is a poor measure: after adding 1.2's required value, the
    item is closer to 1.3 but still meets neither 1.2 nor 1.3, so it still reads "1.1".
  - "Never downgrade" breaks: choosing a business unit added in 1.3 makes the item fail 1.1, so it
    would meet no revision at all.
- **Replacement: measure the gap to the latest.** An item's conformance is what it's missing against
  the latest revision ("needs weight; businessUnit retired"). A write's values must meet the latest
  (the ratchet), and the gap must not grow. Progress is the gap shrinking. The item's own past
  revision matters little beyond reporting.

**User:** that sounds like *property* conformance level.

**Proposed: yes; conformance is per property (and per link perspective), against the latest.** Each
one is in one state:
- *conforms*;
- *missing*: required at the latest, no value;
- *no longer valid*: has a value the latest doesn't allow (retired business unit, too long);
- (*incompatible*: a change of shape; versions, not this mechanism.)

Item conformance is the aggregate ("2 of 8 properties need attention"); "fully conformant" = every
property conforms. The ratchet is per property: a write may fix a non-conforming property or leave
it alone, but never make a conforming one non-conforming, and values it sets must conform.
- Matches element-level granularity from §6.
- Admins get per-property numbers ("businessUnit: 312 retired values; weight: 4,000 missing"); users
  see the exact fields to fix.
- Item-level data revision becomes derived, not state. Revisions remain the record of what each
  property required, and when (audit: "valid when it was set").

**User:** open to property-level conformance, not yet fully on board. Property constraints will be
needed sooner or later, so conformance behavior must keep them in mind: integers must be positive,
strings must match a pattern, decimals limited to 2 places, etc.

**Proposed:**
- Constraints are value-level (the inner box): type is shape, "positive integer" is a constraint on
  an integer. Adding or tightening one is a tightening (revision); relaxing one is free. Required,
  list membership, length, range, pattern, scale are all constraints.
- Single-property constraints fit property-level conformance directly: each value is checked alone
  (per element for multi-valued properties).
- **Cross-property constraints don't** (end date ≥ start date; "required when status = X"). A write
  that changes only the start date can break the pair. So the unit of conformance may be the
  *constraint*, with per-property as the common case where a constraint reads one property.
  Ratchet, restated: a write may not make a satisfied constraint unsatisfied, and any constraint whose
  inputs it changes must be satisfied afterwards; violated constraints it doesn't touch stay as they
  are.
- Tightening scale (3 → 2 decimal places) must not round existing values silently (that would be
  fabrication); they're flagged, and any rounding is an agreed migration, attributed.
- Every constraint change is previewed against live data in the draft ("1,204 SKUs don't match the
  new pattern").

**Agreed (user):** controlled lists are data conformance, not shape conformance, and simply one type
of constraint.

**Proposed consequences:**
- Nothing built for lists should be list-specific: everything said about removed list values applies
  to any tightened constraint (flagged, not hidden, never silently rewritten; the ratchet; preview).
- What makes lists distinctive is only that they're *shared*: defined once, used by many properties
  across item types. That's a property of how a constraint is defined, not of lists. A pattern
  ("SKU format") could be shared the same way.
- So the list rule generalizes: changing a shared constraint revises it and every item type that uses
  it (the cascade, §17).

## 21. Still to discuss

In the order suggested on 2026-11-27:

1. **Test the two-axis model** against the running examples (Cover/Product, Person/Vehicle,
   Agency/Photographer):
   - cardinality modes
   - target widening
2. **State machine change:** items mid-flow when the current state machine changes (§8, §9).
3. **Notation** for S, per-perspective R, schema revisions and changeset revisions.

Also:

- **Processes:** contract-only.
- **Strict** (§15).
- **Integrations (held):**
  - strict readers
  - how far back schema revisions are honored
  - views
  - outside consumers
- **Changes where previewing a migration isn't feasible.**
- **Future topic:** cross-environment changeset promotion (§22).

**State machines (2026-11-30):** discussed (§44), left as-is pending real-world feedback.

**Resolved** (see §20.0):

- transitions and promotion to the newest revision met (§33)
- schema representations (§34)
- access expression: roles, categories, CRUD (§35–§42)

- the goal
- contracts (§26–§29)
- one item, one revision, per axis (§31)
- property usages: required on create, deprecated, removal
- migrations as definitions that drive recommendations
- impact analysis
- tightened constraints
- link values counting toward relationships (§32)
- changesets and sandboxes
- names

## 22. Changesets, and what a draft means (user, 2026-11-17)

**Agreed (user):** an admin can **hold a schema changeset**, even in live, before applying it. The
changeset is assembled incrementally, then evaluated and verified as a whole, and applied atomically to an
environment: live especially, but a draft too.

**Agreed (user):** revisit the term "draft" and what it's meant to mean.

**Observation:** "draft" covers two things today (system model notes §6–§8):

1. **A set of pending changes.** Grant overrides, group changes, the uncommitted schema change set.
2. **An environment.** Live with those changes overlaid, where a preview is read, participants work, and
   processes and marker decisions run, writing only draft data.

A changeset separates (1) from (2). Holding changes no longer requires an environment.

**Proposed:**

- **A changeset is inert until applied.** Nothing reads it except its own evaluation. Live never
  consults it, which keeps the live-isolation rule (system model notes).
- **A changeset records its base**: the schema revision it was assembled against. Evaluation runs
  against the target's current state, so the verdict is always current as the changeset grows. Apply
  re-evaluates, because the target may have moved since. Apply is all or nothing.
- **One applied changeset = one schema revision** (refining §20.0's "one draft switch = one
  revision").
- **A draft holds its changes as a changeset.** Edits made in a draft go into the draft's open
  changeset. Taking a draft to live means applying that changeset to live. So there's one route to
  live, and one evaluation for both direct and drafted changes.
- **The draft consistency checks** (§20.0) belong to the changeset's evaluation, so they also run for a
  changeset held in live.
- **A changeset may span partitions** (a schema change and the grants it needs), extending system
  model notes §6.
- **On the word "draft":** it fits a held set of changes better than an environment. Whether the
  environment keeps the name or gets another is the user's call (open).

**Open:**

- Can a changeset be applied to a draft and later to live, or are drafts and live distinct targets?
- Several held changesets in live at once? Apply order, and how one's verdict changes when another is
  applied.
- ~~Whether held changesets are visible and editable by several admins.~~ Visible to all admins
  (agreed below); concurrent editing settled below.

**Agreed (user, 2026-11-17): two orthogonal concepts.**

- **Changeset:** a draft set of changes. ("Draft" now names this, not an environment.)
- **Sandbox:** an isolated, virtual environment that overlays live, for testing.

Neither needs the other. An admin may have a sandbox with no changeset, a changeset with no sandbox
(held, unapplied), both, or neither. That flexibility is the point.

**Agreed (user):** the grants and group-membership drafts built so far (drafts plan Phases 1–2.5) blur
the two, and should be separated.

| | No changeset | Changeset |
|---|---|---|
| **No sandbox** | ordinary live work | held in live; evaluated, then applied to live |
| **Sandbox** | trying processes, marker decisions, edits against live data, with nothing changed | the changeset applied in the sandbox and exercised there |

**Agreed (user, 2026-11-17): sandbox data is fully isolated, for now.** Whatever a sandbox writes
(items, process results, marker decisions) lives and dies with the sandbox. None of it is promoted to
live or turned into a changeset. Relaxing this later stays open.

**The user's examples (2026-11-17):**

1. **Hold my work.** An admin partway through configuration changes (markers, item types, grants) hits
   a question and has to wait for users who are busy all day. No sandbox, and none needed. The system
   just keeps the unapplied changes, independent of browser or session, to resume later.
2. **Split the team.** Example 1, in the dev environment, with scripts that depend on the current
   configuration. A production bug comes up. Create a sandbox and apply the changeset *there*. Half the
   team carries on with the new changes in the sandbox; the other half fixes the bug in live, with the
   existing configuration and scripts. The value shows long before production deployment.

**What the examples settle (proposed reading):**

- A changeset is durable and server-side, not bound to a session or a sandbox (1).
- A changeset can exist before any sandbox and be applied to one later (2). This answers the earlier open
  question: apply to a sandbox now, and to live later.
- Applying a changeset in a sandbox doesn't use it up. It stays a changeset, and the sandbox team's
  further configuration work goes into it (2).
- Live keeps moving under the sandbox (the bug fix), and the sandbox overlays live, so the sandbox sees
  those fixes. The changeset is re-evaluated against them; a conflict surfaces there, not at the end
  (2).
- "Live" here means the dev environment's live. Moving changes between environments (dev to prod) is a
  separate question.

**Open:**

- How changesets are addressed in the API, now that they're separate from sandboxes.

**Agreed (user, 2026-11-17): edits always gather into a changeset**, a far better design than changes
on the spot. Configuration changes reach live only by applying a changeset. This revises system model
notes §6 "drafts are strictly opt-in": what stays optional is the sandbox, not the changeset.

**Agreed (user, 2026-11-17): the APIs get sandbox-qualified endpoints.** This continues system model
notes §9.1 (`/api/drafts/{draftId}/...`, in the path, never a header, because a request that loses a
header silently becomes live). With the split, that prefix is the sandbox's, e.g.
`/api/sandbox/{sandboxId}/...` (user; plural vs singular to match the other collections is a detail).

**Agreed (user, 2026-11-17): the admin UI insists on a changeset.** When an admin starts editing
anything and no changeset is selected, the UI offers the existing changesets or a new one. So example 1
needs no foresight: the changeset exists from the first edit.

**Agreed (user, 2026-11-17): the rebasing built so far is changeset rebasing.** Bases recorded per
change, conflicts per element, reconcile, notices (system model notes §7.2.1, plan R.4–R.9): all of it
is about a set of changes against what it was based on.

**Proposed:** so rebasing belongs only to changesets. A sandbox has no base of its own. It floats on
live (live, plus any changeset applied in it, plus its own data). When live moves, the changeset applied
in a sandbox rebases, and the sandbox simply shows the result. The sandbox's own data can fall behind
the schema, like any data that's behind (§20.0).

**Agreed (user, 2026-11-17):**

- **The selection isn't persisted yet.** Remembering it across sessions is a future option.
- **The changeset indicator shows if and only if there are unapplied changesets.** None outstanding,
  no indicator. ("Unapplied", not "uncommitted": apply, not commit, per system model notes §8.4.)
- **Changesets are shared, not owned.** Every admin sees every changeset; the indicator counts all
  unapplied ones.
- **In the UI, "draft mode" becomes "sandbox mode".**

**Agreed (user, 2026-11-17): changesets carry a revision.** Each save records a changeset revision (a
last-modified marker). A caller notes it on loading the changeset and sends it back when saving. If the
changeset has moved on since, the server refuses and tells the caller to rebase. (This is the
If-Match-style assertion of §20.0, applied to changesets.)

**Agreed (user, 2026-11-17): conflicts between changesets use the conflict resolution already built.**
When one changeset is applied, the others rebase against live.

**User (tentative): each environment knows which changeset version it is using.**

**Proposed reading:**

- **Live:** applied changesets are immutable. ~~Each made one schema revision, so live's "changeset
  version" is its schema revision.~~ Corrected by the user below: only a changeset with schema changes
  makes a schema revision.
- **A sandbox:** the changeset applied in it is still unapplied to live and still editable (example 2).
  The sandbox records which changeset revision it shows. By default it follows the latest revision,
  since it's an overlay like everything else in a sandbox. The recorded revision lets the sandbox tell
  its users the changeset changed under them, using the same rebase response as above.
- **Two kinds of rebase:**
  - an edit against a newer changeset revision (another admin saved first)
  - a changeset against a newer live (another changeset was applied)

  They're different comparisons, possibly the same machinery.

**Open:** whether a sandbox can have more than one changeset applied, and whether a sandbox may pin a
changeset revision rather than follow the latest.

**Agreed (user, 2026-11-17): a changeset makes a schema revision only if it changes the schema.** A
changeset of grant changes alone makes none. So §20.0's "one switch = one schema revision" reads: one
applied changeset *with schema changes* = one schema revision. Live's position is its latest applied
changeset, not its schema revision.

**Agreed (user, 2026-11-17): every environment has one changeset in effect.** For live that's
obviously the case. A sandbox is bound to at most one changeset. "Let's not go overboard."

**Agreed (user, 2026-11-17): a sandbox's core purpose is to evaluate a changeset before it's applied
to live.**

**Proposed (keeping it small):**

- ~~**A sandbox with no changeset** is the degenerate case.~~ Corrected by the user below: it's the
  common case.
- **To test two lines of work together, combine them into one changeset**, not two in one sandbox.
  Combining happens at the changeset level, so "one changeset in effect" holds everywhere.
- **Bind once.** A sandbox's data was made under its changeset. Swapping in a different one would leave
  that data's meaning unclear, so a different changeset means a new sandbox.
- **When the bound changeset is applied to live,** the sandbox has served its purpose. What's left is
  live plus disposable data, so offer to discard it.

**Open:** whether one changeset can be bound to several sandboxes (e.g. two teams evaluating the
same change with different test data).

**Agreed (user, 2026-11-17): a sandbox with no changeset is common.** It's how work usually starts.
Create the sandbox, on live's current position, and *then* make changes. The other order is what's new:
start the changeset in live, then create a sandbox on top of that changeset instead of live's current
position.

**Proposed:** so the two orders meet at the same point. In a fresh sandbox, the first edit asks for a
changeset (the same UI rule as in live) and binds it. "Bind once" then holds in both orders.

**User (tentative): several sandboxes, one changeset.** In theory, yes. The value is at a decision
point: five changes made, two competing options for change #6. Create a second sandbox alongside the
first, try both alternatives, keep one and discard the other.

**Proposed:** as stated, the two options would both go into the one shared changeset and collide. What
the example needs is to **fork the changeset**: copy it at its current revision (the five changes), with
the same base, into a second changeset bound to the second sandbox. Each sandbox still has one changeset.
Decide, apply or keep the winner, discard the loser and its sandbox. Both forks stay based on live, so no
stacking of changesets on changesets is needed. Several sandboxes on one *unforked* changeset (same
changes, separate test data) still works, but adds nothing.

**Agreed (user, 2026-11-17): fork the changeset, not share one.** A decision point is handled by
forking: copy the changeset at its current revision, with the same base, and bind the copy to a second
sandbox. Each sandbox has exactly one changeset.

**Agreed (user, 2026-11-17, working assumptions):**

1. **A changeset holds anything that can be changed:** schema, grants, markers, processes, everything.
2. **Evaluating a changeset is largely the internal consistency check** discussed before (§20.0: draft
   consistency checks for pipelines, guards, permission traps).
3. **Moving a changeset between environments may be the most compelling argument for changesets so
   far.** Export a whole changeset from one environment and import it into the next as an atomic unit,
   e.g. tested in dev, looks good, bring it into QA. "A game-changer."

**Deferred (user, 2026-11-17): cross-environment changeset promotion is a future topic.** It's a
marquee feature that deserves real focus of its own. The notes below are kept as a starting point, not
discussed further here.

**Proposed (for moving changesets between environments):**

- **The target treats an import as an ordinary unapplied changeset.** It's evaluated against the target,
  optionally bound to a sandbox there, then applied. There's no new route to live.
- **The bases travel with the changes.** Each change records what it was based on in the source. On
  import, the target compares those bases with its own current state, which is the conflict resolution
  already built. "QA differs from what dev assumed" shows up per element.

**Questions this raises:**

- **Identity across environments.** Changes refer to item types, properties, groups, markers and
  processes by id. Do environments share ids, so an import keeps them (as a group created in a draft
  keeps its id on apply today), or are elements matched some other way?
- **What doesn't travel.** Some things are specific to an environment: users, possibly groups and
  their grants, identity-provider configuration, secrets. They can be changed, but may not belong in an
  export, or may need mapping.
- **Order and lineage.** Dev applies A, then B, then C. Must QA import them in that order? Should the
  target record which changesets it has imported, to refuse a double import and spot a gap?
- **Export after apply.** Can an already-applied changeset be exported from the source's history, as
  well as an unapplied one? ("Tested in dev, looks good" suggests yes.)

## 23. Removing a property (2026-11-17)

**User proposal:** removing a property from an item type makes a new revision of that type. Removing
it from a trait makes a new revision of every type that implements the trait.

**Observations:**

- **Consistent with the version test.** A request that set the property was valid and now isn't, so a
  revision is warranted (§20.0: does the change alter the meaning or validity of an already-valid
  request?). Adding an optional property invalidates nothing, so it needs no revision. The asymmetry is
  principled.
- **The trait cascade** matches the rule for shared constraints (a controlled list revises every type
  using it, §20.0).
- **Name reuse is safe.** A later property with the same name is a different property. The schema
  revision dialect (§20.0) means an older request's name still means the old one. The old values never
  become the new property's values.
- **Uses of the property:** marker conditions, guards, projections and pipelines that refer to it are
  caught by the changeset's consistency check (§22), before apply.

**Questions:**

1. **The stored values.** Data valid when set isn't wrong, and is never hidden or silently overwritten
   (§20.0). So the values stay. How does a read at the latest revision show them? Segregated, as for
   later-version data, e.g. "no longer in the schema"?
2. **Surplus and conformance.** Does an item holding a removed property's value conform to the latest
   revision, or is surplus data a gap (alongside "missing" and "no longer valid")?
3. **Writes.** At the latest revision the property doesn't exist, so it can't be set. Can its value be
   cleared, deliberately?
4. **Re-adding it** (cf. TRADE, §20): is it the same property, so its old values reappear, or always a
   new one?

**Correction (user, 2026-11-17): a 1.4 item is read as a 1.4 item** (rule 1). There's no "read at the
latest revision" that translates an item into a revision it doesn't conform to. Question 1 assumed one.

**Proposed reading:** say the removal makes 1.5.

- An item holding a value for the removed property is read at 1.4, where the property exists. Its value
  is an ordinary value: nothing is segregated, nothing hidden.
- An item with no value for it conforms to 1.5 and is read at 1.5.
- So question 1 dissolves into question 2. It's a clean picture if surplus data means the item doesn't
  conform to 1.5. (This withdraws the earlier suggestion that surplus isn't a gap.)
- Clearing the value (question 3) is then the deliberate, explicit move from 1.4 to 1.5. Keeping it is
  equally legitimate: the item stays at 1.4, and is never hidden or overwritten.

**Agreed (user, 2026-11-17): surplus means non-conformance.** If 1.5 doesn't include the property and a
1.4 item holds a value for it, the item doesn't conform to 1.5 and can't be treated as such.

**Agreed (user):** realistically, admins ask for, and are granted, permission to run a migration that
removes the property from those items, promoting them to 1.5.

**Observations:**

- A migration is the explicit form of "never overwrite without anyone knowing": deliberate, authorized
  and visible. It's a clear-only write, which the ratchet allows.
- The ledger is append-only, so the cleared values stay in the items' history. A migration removes them
  from the current state, not from the record.
- Previewing the migration before it runs is a sandbox job (system change preview).

**Open:** does the migration travel inside the changeset, applied atomically with the removal, or run
afterwards as a separate, authorized step? Afterwards lets the type revision go live without waiting
on a bulk update. Inside lets "remove it everywhere" be one unit, evaluated together.

**Agreed (user, 2026-11-17): a migration exists outside a changeset**, with one important caveat:
**automatable promotions** (the user will explain).

**Agreed (user, 2026-11-17): automatable promotions**, an affordance for the admins' sanity. When an
applied changeset makes new revisions (perhaps not new versions; the user isn't sure yet), the system
works out which existing items already comply with the new revision and immediately marks them
conformant.

**Observations:**

- This is the §20.0 proposal "conformance recomputed when a revision is published (an item can move
  with no edit)", now with a purpose.
- A promotion changes no item data. It only reclassifies what's already there. That's why it can
  happen at apply, unlike a migration.
- Examples:
  - removing a property: items with no value for it move to 1.5 at once
  - narrowing a controlled list: items not using a removed value move
  - adding a required property: nothing moves, unless a value is already there
- The changeset's evaluation can report it in advance: "on apply, N items move to 1.5, M stay at 1.4".
  That's what the admin needs to decide whether a migration is wanted at all.

**Questions:**

1. **Versions.** A shape change isn't only a check. Moving an item means representing its data
   differently. Some changes have a lossless mapping (single → multiple: one value becomes a list of
   one); others don't (multiple → single). Is "automatable" for versions exactly the lossless cases?
2. **Marked, or derived?** "Mark them as conformant" suggests stored state, updated at apply. If
   conformance were derived instead (the §20.0 gap-to-latest proposal), promotion would be automatic
   by definition, with nothing to mark. Stored is cheaper to read; derived can't drift.
3. **Scale.** With millions of items, is promotion part of the apply, or does it follow just after?

**Answers (user, 2026-11-17):**

1. **Versions too.** Existing items can conform automatically to an entirely new version. An optional
   property changed from single to a list mandates a new version, but items with no value for it
   conform to that version automatically (absent any other conflict).
2. **Marked.** The user favours a conformance registry; liked, not yet committed to.
3. **Immediate but separate.** Applying a changeset is its own thing, in its own transaction, so a
   random error during auto-promotion can't affect it.

**Observations:**

- **Promotion is a check, never a mapping.** For versions as for revisions, an item is promoted when its
  data *as it stands* already conforms. Absence is the common case, because an absent value conforms
  to any shape. Items that hold a value needing re-representation (a single value to become a list of
  one) need a migration, however lossless the mapping. So promotion still changes no item data, and the
  line between promotion and migration stays sharp.
- **Earlier design to reconcile** (schema evolution notes §5.6–5.7, which predate the review):
  - a **conformance ledger**: an entry each time an item conforms to something new, recorded rather
    than recomputed, for audit
  - the item's current conformance in the register
  - promotion progress visible to admins (checked, promoted, remaining)
  - "promotion is the impact preview, committed"

  The registry the user mentions matches the register-plus-ledger shape. That design also said promotion
  recalculates markers with the new version's pipeline. That's one more reason to keep it out of the
  apply transaction.
- **Separate transaction, consequences:**
  - Between the apply and the promotion, unpromoted items are read at their older revision. That's
    correct, because they *are* conformant there; promotion only adds a newer fact.
  - Promotion must be re-runnable after a failure. It's a pure check, so running it twice is harmless.
  - A write during promotion settles that item's conformance itself. Promotion must not overwrite a
    newer conclusion.

**Agreed (user, 2026-11-17): marker re-evaluation is an operational concern.** It needs batched
processing, low priority and operational observability. More precisely: prepare the jobs, and let the
admins decide when to start them.

## 24. Reconciling schema evolution notes §5.4–5.7 (2026-11-17)

> **Pipeline parts superseded (2026-11-20)** by contracts. Decisions are version-independent policy
> over contracts; see §20.0.

Those sections predate the review. Against §20.0, §22 and §23:

**Still holds:**

- **Promotion is automatic** when items already conform (§5.6), with the item's conformance updated,
  never its data. This is §23's automatable promotion.
- **Commit, then promote, never the reverse; promotion runs in batches in the background** (§5.6).
  This is the user's "immediate but separate".
- **Promotion progress visible to admins** (checked, promoted, remaining, left behind), and
  **"promotion is the impact preview, committed"** (§5.6). This is the evaluation's "N move, M stay".
- **A constraint change makes its revision whatever the data** (§5.6: "a narrowing always creates a
  version, even when every item already conforms"). The reasons still hold for revisions: the ledger can
  replay revisions from schema changes alone, the same change behaves the same at any data size, and an
  empty revision costs nothing.
- **"All data conforms" doesn't make a change free** (§5.6). A process creating items without a newly
  required value starts failing. That's the changeset's consistency check (§22).
- **Every schema change is recorded, versioned or not** (§5.5), now including revisions.
- **The conformance ledger** (§5.7): recorded, not recomputed; current conformance in the register.
  ~~Items only~~: superseded 2026-11-19, links record their own (§26). This is the user's
  "conformance registry".
- **Retiring a version** (§5.6), later, when first needed.

**Needs restating:**

- **"Narrowing creates a version"** (§5.1, §5.5, §5.6). Narrowing (required, list values, ranges) now
  makes a **revision**. Versions are for shape (§20.0). The worked example (`cover` 0–1 → 1–1) is now a
  revision.
- **"Cardinality changes touch no item rows"** (§5.6). A shape change now promotes too: items with no
  value conform to the new version (§23).
- **A conformance ledger entry** (§5.7) holds the type version id. It now needs the version and
  revision.
- **"Simple changes commit immediately, without a changeset"** (§5.4). Superseded: edits always gather
  into a changeset (§22).
- **"A draft holds a change set"; "one draft at a time"** (§5.4). Now changesets (shared, revisioned,
  several at once) and sandboxes, separately (§22).
- **"Promotion recalculates markers"** (§5.6, §5.6 window). Decoupled: promotion moves conformance
  only; marker re-evaluation is a prepared job the admins start (above). The window in which an item's
  markers reflect an older pipeline is no longer bounded by promotion. It lasts until the admins run the
  job, and the progress view shows it.

**Open, newly exposed:**

- **Where pipelines sit among the change kinds.** §5.6 has a pipeline per version ("items staying on an
  old version keep its pipeline"). §20.0's table (shape, data constraints, names) doesn't place pipeline
  edits at all. This is the version-test question already open in §20.0 ("anything that can't move at
  the switch, e.g. a pipeline whose past decisions would stop making sense").
- **Which pipeline decides markers for a promoted item before re-evaluation runs.** Its markers stay as
  they were until then. Is a write to that item in the meantime decided by the new pipeline?

**Pipelines (user, 2026-11-17):** "it really depends."

- **Agreed:** pipelines have versions, or revisions, or both, of their own. A pipeline always refers
  to a single item type in the abstract.
- **Agreed:** an item type revision may mandate a new pipeline revision. Example: Product 1.3 has
  `originalOwner`, and its pipeline uses it. Product 1.4 removes it. Changesets demand consistency
  across all elements, so applying the changeset required a new pipeline revision, 1.2. So Product 1.3
  is associated with pipeline 1.1, and Product 1.4 with pipeline 1.2.

**Proposed reading:**

- **Each item type revision is associated with one pipeline revision.** The two lineages are separate,
  linked by that association. This is the old §5.6 "items on a version keep its pipeline", now per
  revision.
- **This answers the earlier question 2.** An item is decided by the pipeline of the revision it
  conforms to. A 1.3 item stays with pipeline 1.1. When promotion moves an item to 1.4, it's governed by
  1.2 from then on: its stored markers wait for the re-evaluation job, but any write to it in the
  meantime is decided by 1.2.

**Questions:**

1. **A pipeline edit on its own**, with the item type unchanged: pipeline 1.3 while Product stays at
   1.4. Either it re-associates the latest item type revision (1.4 → pipeline 1.3, with older revisions
   keeping theirs), or a pipeline revision always makes a new item type revision (1.5) so each
   association is fixed once made. In the second case, every 1.4 item promotes trivially to 1.5.
2. **Version vs revision for a pipeline:** what would a pipeline's "shape" change be? (Open; "or both".)

**Pipeline versions vs revisions (user, 2026-11-17):**

- **Agreed:** the `originalOwner` example warrants a new pipeline **version**, not a revision. The
  original pipeline is structurally incompatible with the new item type revision. The item type change
  itself is no change in kind relative to its prior revision, but the pipeline's is.
- **Agreed:** a small change, like adding another marker under existing conditions, is a pipeline
  **revision**.
- So pipeline 1.1 → **2.0**, and Product 1.4 is associated with pipeline 2.0.

**Proposed reading:**

- ~~**A pipeline's shape is what it reads.**~~ *Superseded by the user's definitions below.* A version boundary falls where the pipeline's structure must
  change because the elements it reads did: a property removed, a single value became a list. A
  revision changes what it concludes within the same structure: markers added or removed, values in
  conditions changed.
- **A pipeline version is a compatibility class.** Each pipeline version is consistent with a range of
  item type revisions. Pipeline 1.x reads `originalOwner`, so it's compatible with Product up to 1.3.
  Pipeline 2.x is compatible from 1.4.
- **That answers question 1 (a pipeline edit on its own).** Say Product 1.4 items are decided by
  pipeline 2.0, and an admin adds a marker under existing conditions. That makes pipeline 2.1. From then
  on, Product 1.4 items are decided by 2.1, and Product stays at 1.4; no Product 1.5 is needed. A
  pipeline *revision* can take over for the item type revisions its version already serves.
- **A new pipeline version can't do that.** Say pipeline 3.0 tests a property Product 1.4 doesn't have.
  It can't be associated with Product 1.4, so the changeset that creates it must also contain the
  Product change that adds the property. The consistency check refuses the changeset otherwise.

**Open:** ~~could a revision of an older pipeline version be associated with older item type
revisions still in use?~~ Settled below: allowed.

**Agreed (user, 2026-11-17), definitions:**

1. **A pipeline gets a new version** when a change to its item type breaks the prior pipeline's
   structural compatibility with the item type's structure.
2. **A pipeline gets a new revision** when a change is made to the pipeline itself, within the
   structural constraints of its item type.
3. **A pipeline can never be structurally incompatible with its associated item type version or
   revision.** That's part of the changeset consistency check (the `exportCountry` example is correct).

**Consequence:** a pipeline version is driven by the item type, never by an edit to the pipeline. Any
edit an admin makes to a pipeline, even one that starts reading a property it didn't read before, is a
revision as long as the item type allows it. The edit is checked for compatibility; it isn't versioned
by what it touches.

**Agreed (user, 2026-11-17):** a new pipeline version is required by one thing only: an item type change
(version or revision) that breaks compatibility with the existing pipeline. If the change doesn't
affect the pipeline (`originalOwner` removed but never read), the same pipeline revision (1.2) serves
both Product 1.3 and 1.4. One pipeline revision can serve several item type revisions.

**The question, as framed by the user:**
- Product 1.3 uses pipeline 1.2, and pipeline 1.2 reads `originalOwner`.
- Product 1.4 removes `originalOwner`, which forces pipeline 2.0.
- Should we allow creating pipeline 1.3, a revision of the old pipeline version, associated with
  Product 1.3 *but not* 1.4, so that markers can change on the old data?

**Agreed (user, 2026-11-17): allow it** (proposal accepted; reasoning below).

- **The strong case is access control.** Markers govern who sees what. Suppose a rule changes ("all
  Chemicals are now Restricted"). Without this, Product 1.3 items that can't or won't be migrated keep
  outdated markers. The only alternatives are to migrate them (clearing `originalOwner`) or to retire the
  version.
- **The old prohibition** (schema evolution notes §5.6: "nothing in the old version is edited, so
  nothing can drift") was about *editing*. Pipeline 1.3 is a new, appended revision. Pipeline 1.2's
  past decisions keep their attribution.
- **The real risk is forgetting the older line.** When pipeline 2.1 changes something, the changeset
  evaluation can say: "pipeline 1.x still decides 400 Product 1.3 items; apply the same change there?"
- **Scope:** only for item type revisions that still hold items.

## 25. Migrations, including "transition paths" (2026-11-17)

§11's "transition path" is the migration needed by a structural change (a version).

**Agreed (user, 2026-11-17):** the system gives admins a way to **design, test and execute** a data
migration. A migration's design includes:

- the **source**: item type, version and revision migrated from
- the **target**: version and revision migrated to
- **what the migration is**: take the first list value; turn a single value into a list; check
  conditions and do x in one case, y otherwise

**User (tentative):** migrations between versions don't differ in kind from migrations between
revisions, only in scale. "But I might be wrong."

**Proposed reading:**

- **Same concept for both.** A migration maps an item conforming to the source into one conforming to
  the target, or reports that it can't. Its outcomes per item are: migrated; not applicable; needs a
  person. Items it can't migrate stay where they are, as any item behind does.
- **Testing is a sandbox job.** A sandbox overlays live, so running a migration there shows the migrated
  items without touching live (system change preview's "transformed data").
- **Executing is operational,** like marker re-evaluation: authorized, batched, observable, started by
  the admins. Each change is recorded in the item ledger, attributed to the migration, and the target
  revision's constraints apply to what it writes.
- **A migration is its own artifact** (design → test → execute), outside changesets (§23).
- **One possible difference in kind: who can cross.** Within a version, an ordinary edit can bring an
  item up to the latest revision, because the shape is the same. Across a version, an edit made at the
  old version can't produce the new shape. Is a migration then the *only* way across, or can an
  ordinary update supply the item in the new shape (a one-item migration by hand)?

**Agreed (user, 2026-11-17): composition is the admin's choice, through the target.** A migration
may go from 1.x to 2.x, or straight from 1.x to 3.x.

**Paused (user):** links come first. Not handling them carefully "could be setting ourselves up for
real trouble". The open "who can cross a version" question waits until after links.

## 26. Links: the "3-legged race problem" (user, 2026-11-17)

**The problem (user):** Product 1.1 and Cover 1.3 are linked by a link with one property,
`assignedDate` (required date). Later a required link property, `assignedReason`, is added. The earlier
position was that a change to a shared link makes Product 1.2 *and* Cover 1.4, because a link's
conformance belongs to the items at its ends (schema evolution notes §5.7). No existing link has
`assignedReason`. So every Product and every Cover with an existing link is pinned at 1.1 and 1.3. The
user expects severe issues from this.

**Observations:**

- **The coupling is the cause.** If item conformance includes link conformance, one non-conforming link
  holds back both its ends. A Product with 50 covers is held back by any one of them. Its own data might
  be entirely up to date.
- **It also tangles everything downstream.** Promotion, migrations and pipelines for Product would all
  wait on Cover data, and vice versa.

**Proposed: links have their own conformance.**

- A link type has its own revisions (and versions, for shape). Adding `assignedReason` makes a new
  **link type** revision. Existing links stay at the old link revision. Product and Cover don't change
  at all.
- Each link conforms on its own, with its own conformance entries. Rule 1 applies to links: a link is
  read with what it conforms to. The helpdesk case and the ratchet apply to link writes as to item
  writes.
- **Two kinds of link constraint, kept apart:**
  - About the **link**: its properties (required, ranges, lists). These belong to the link type.
  - About the **item**: whether a link must exist, and how many ("a Product requires a cover"). These
    stay with the item type, because they constrain the item.
- A pipeline that reads link properties is checked against the link type's revision too.

**Questions:**

1. **Link cardinality per end** ("a Cover belongs to at most one Product"): a constraint on the item
   at that end, or the link type's shape?
2. **Endpoints:** is changing which item types a link connects a new link type version, or a different
   link type?
3. **The old A.3 position** (each side of a link belongs to the type at that end): does a link type
   become a first-class element owned by neither end?

**Answers (user, 2026-11-17):**

1. **Cardinality:** "a Cover belongs to at most one Product" is Cover → Product with a maximum
   cardinality of 1.
2. **Endpoints:** a link *type* change may have to result in an entirely new link type, certainly if
   it's a lateral or narrowing change.
3. **Ownership:** each item type owns its *perspective* on the link, but that's inextricably bound to
   the link type.

**What the model already has** (baseline migration): `schema_link` is the link type, a first-class
element holding the link's properties. `schema_entity_link_perspective` is one end's view of it, owned
by an item type or trait, with a name and min/max cardinality.

**Proposed reading:**

- **The split already exists, and it resolves the 3-legged race:**
  - **The link type** owns the link's properties and their constraints. It's shared, owned by
    neither end, and has its own revisions. Links conform to it individually.
  - **A perspective** owns its end's name and cardinality. It's part of its item type, so changing it
    revises *that* item type only.
- So no change can pin both ends at once:
  - Adding `assignedReason` revises the link type; Product and Cover are untouched.
  - Tightening Cover → Product to at most 1 revises Cover alone. Covers with two Product links stay
    behind; Products don't.
- **Cardinality is an item constraint.** It depends on how many links an item has, not on what they
  hold.
- **The link type is first-class.** The answer to question 3 is "both": the ends own their
  perspectives, and the link type they share is owned by neither.
- **Endpoints:** a lateral or narrowing endpoint change means a new link type. A widening (say, from
  Product to a trait that Product implements) might stay in place. Open.

**User (2026-11-17): "I wish it were all that simple."** The user sees no way for an item type version
or revision *not* to be bound to its link versions or revisions. Links carry the same weight as items in
ntrloc: they're used in projections and they factor into marker decisions. If item types and link
definitions can drift independently, the system as a whole won't work in obvious ways. "I hope I'm
wrong."

**Proposed: separate two kinds of binding.**

1. **Definitions are bound (agreeing with the user).** Every item type revision is bound, through its
   perspectives, to specific link type revisions, as it is to its pipeline revision. The changeset
   consistency check keeps them compatible, and a schema revision is one consistent whole. There's no
   definition-level drift.
2. **Instances, within a version, aren't bound.** Revisions change constraints, not shape. A link missing
   `assignedReason` reads exactly like a link that has it, minus one value. A projection across Product,
   link and Cover already meets Products and Covers at mixed revisions (heterogeneous data is the
   point, §19). Links at mixed revisions are more of the same, not a new kind of problem. So a
   non-conforming link holds back neither end.
3. **Instances, across a version, are where the user is right.** Say a link property changes shape
   (single → list, link type v2), and Product's pipeline reads it. A Product decided by the pipeline
   written for link v2 can't read a link still at v1 consistently. That is real coupling, but only for
   **shape changes that something actually reads**. (Endpoint changes don't arise: they make a new link
   type, §26 answer 2.)

**For case 3, two options:**

- **(a) Gate the item.** An item can't move to the revision bound to link v2 until its links are at v2.
  That's the 3-legged race, but confined to this narrow case.
- **(b) Migrate together.** A migration triggered by a link type's shape change takes a link *and*
  the items at its ends as one unit, so they cross together. Suggested, since link shape changes are
  rare and the migration is designed anyway (§25).

**The user's challenge (2026-11-17):** a Cover *must* be linked to a Product (min cardinality 1), and
the link gains a new required property. For older data, can we *truly* say the link exists if it's
missing that property? If it doesn't, that's a cardinality violation.

**Proposed: yes, the link exists. Existence isn't conformance.**

- It's the same as for items. A Product missing a newly required property is still a Product, at 1.1.
  A link missing `assignedReason` is still a link, at its older link revision. "Data valid when it was
  set isn't wrong" (§20.0) applies to links as much as items.
- **Cardinality counts links that exist, not links that conform to the latest.** Otherwise one change to
  the link type would push every Cover into a cardinality violation at once. That's the 3-legged race
  again, arriving through cardinality.
- **So there are two separate facts, reported separately:** the Cover conforms (it has its link), and
  the link doesn't (it's missing a reason). The helpdesk fixes the link without touching the Cover.
- **Writes still hold the line.** A new link must meet the latest link revision (creates target the
  latest). A write that removes a Cover's only Product link breaks a satisfied constraint, which the
  ratchet refuses.
- If admins really want "linked by a *conforming* link", that's a different, stronger constraint. It
  would have to be stated deliberately, not inferred from cardinality.

**User (2026-11-17), open:** still challenging whether "existence isn't conformance" holds for links;
maybe it's the only practical solution, unsure. **User's idea (tentative):** link versions are there
for writes more than reads. Reads need to be forgiving, writes stricter. "Maybe."

**Observations on the user's idea:**

- **It's §10's variance and §20.0's minimal/maximal conformance, applied to links.** Writers get the
  maximal contract: everything the latest revision requires. Readers get the minimal one: what every
  revision in the version guarantees.
- **It's also what makes "existence isn't conformance" workable,** not an alternative to it. Existence is
  the read-side fact. Conformance is what writes must reach.
- **The cost is honest:** "required" becomes a write guarantee, not a read guarantee. A pipeline or
  projection that reads a link can't assume `assignedReason` is present just because the latest revision
  requires it. That's already true for items behind the latest.
- **What readers can rely on is precise:** the minimal contract of the version. `assignedDate` has been
  required in every revision, so it's guaranteed. `assignedReason` isn't.
- **It could be made visible:** the consistency check could flag a reader that depends on a value the
  minimal contract doesn't guarantee. For example: "this pipeline tests `assignedReason`; 3,000 links
  don't have one".

**Still open (user's challenge):** the strict alternative, where a link that doesn't conform doesn't
count. Not chosen; kept.

**Agreed (user, 2026-11-19): a change to link properties can't be allowed to adversely affect the
linked item versions.** The cost of making item versions harder to manage outweighs any other
argument. So:

- A link that doesn't conform still exists. It counts toward cardinality and holds back neither end.
- Link property changes revise the link type only.
- Reads are forgiving (the minimal contract); writes are strict (the latest).

The strict alternative (a non-conforming link doesn't count) is set aside on these grounds.

**Still open in §26:**

- Case 3: a link type's *shape* change that something reads. Options are gating the item, or migrating
  the link with its ends (suggested).
- Endpoint widening.
- Flagging readers that rely on more than the minimal contract (proposed).

**Agreed (user, 2026-11-19):**

- A change to link properties, depending on the change, results in at least a new **link revision**.
- Links carry a version/revision "to some extent".
- **Newly created links must conform to the latest definition.**

**Proposed (the same rules as for item types, applied to link types):**

- **No revision:** adding an optional link property.
- **Revision:** adding a required property, narrowing a constraint, removing a property.
- **Version:** a shape change to a link property (single ↔ multiple, type).
- **New link type:** an endpoint change (§26 answer 2).
- **Each link records the link type version and revision it conforms to,** in the conformance registry
  alongside items. This supersedes schema evolution notes §5.7 "items only".
- **Updates to existing links are lenient** (the helpdesk case), and the ratchet applies.
- **Automatable promotion covers links:** links that already conform move up on apply.
- **Rules 1 and 2 apply:** a link is read with what it conforms to and round-trips.

**Retargeting a perspective (user, 2026-11-19).** Person and Car are item types; Vehicle is a trait,
and Car implements Vehicle. Person has a perspective `vehicles` targeting Car. The change: retarget
`vehicles` from Car to Vehicle, and add Bicycle, which also implements Vehicle. The user's view: this
inevitably requires some change (a revision or a version) to Person, and probably some change to Car
and/or Vehicle.

**Proposed analysis:**

- **This is endpoint widening** (open since §26 answer 2). Every existing Person → Car link stays valid,
  because a Car is a Vehicle. So it can stay the same link type.
- **The other end moves.** If Car has the counter-perspective (e.g. `owner` → Person), it has to move up
  to Vehicle, so that Bicycle gets it too.
  - **Vehicle** gets a revision, because it gains the perspective. The trait cascade revises Car, and
    Bicycle starts at 1.0.
  - **Car**'s effective definition may not change (same name, same cardinality, now inherited). It
    still gets a revision through the cascade. Promotion then moves every Car at once, since none of
    its data changes.
- **Person is where readers are affected.** No write becomes invalid, but `vehicles` can now hold
  things that aren't Cars. The pipeline rule covers internal readers: a Person pipeline reading a
  Car-only property through `vehicles` (say `licensePlate`) is no longer compatible, so it needs a new
  pipeline version or a restatement. The consistency check enforces that. Outside readers in an older
  schema revision dialect get Bicycle links segregated, as later data is (§20). Nothing is hidden.
- **Revision or version for Person?**
  - **Revision:** existing data all conforms, and the reader impact is caught by the consistency check
    and the dialect.
  - **Version:** a perspective's target is like a property's type, and a type change is shape (§20.0).
    For readers this is a change in kind.

  Open; the user's call.

**Practical points:**

- **Perspective identity must survive the move.** Existing links refer to Car's perspective by id. If
  "move to Vehicle" were a delete plus an add, those links would be orphaned. It needs to be a move
  that keeps the perspective's identity.
- ~~**Per-type cardinality.**~~ Settled by the user below: not applicable.

**Agreed (user, 2026-11-19):**

- **Per-type cardinality doesn't apply here.** The perspective moved to Vehicle precisely so it would
  be one definition. If different cardinalities were needed, a trait-level perspective was the wrong
  choice in the first place. Use perspectives on each type instead.
- **A supertype works like a trait here.** The target could have been changed to an item's supertype
  instead of a trait, with similar consequences.

**Proposed, for supertypes:**

- **A supertype change revises its subtypes,** as a trait change revises its implementers.
- **One difference: a concrete supertype can have items of its own.** Retargeting to a concrete Vehicle
  item type also admits links to plain Vehicle items, not just to its subtypes. For readers it's the
  same widening, one more kind of target.

**Agreed (user, 2026-11-19, leaning; "maybe I'm wrong"): a link target change is a change in shape and
demands a new version.** Cardinality changes are revisions: they aren't changes in kind, and they affect
only the item type in question (or its subtypes and implementors). A target change affects both sides
of the link, and is arguably a change in shape even when it widens (Car → Vehicle). The aim is to be as
intuitive as possible while keeping the internal logic as consistent as possible. Link changes like this
are hugely consequential and not to be taken lightly.

**Observations, in support:**

- **It's consistent.** A perspective's target is its type, and a type change is shape (§20.0). "Changing
  what a link points to changes its type" is also easy to explain.
- **It costs the data almost nothing in the widening case.** Every existing Person conforms to the new
  version (a Car is a Vehicle), so automatable promotion (§23) moves them all on apply. The version marks
  the boundary for readers, pipelines and integrations without leaving any data behind.
- **It makes the change prominent,** as its consequences warrant. The changeset's evaluation shows a
  new version, the pipelines it forces, and who reads the perspective.

**Proposed, putting the endpoint rules together:**

- **Widening a target:** a new version of the item type owning the perspective (Person 2.0). It stays
  the same link type, and every existing item is promoted.
- **Narrowing or lateral:** a new link type (§26 answer 2), because existing links may not fit.
- ~~**The far side:** revised only; its shape doesn't change.~~ Corrected by the user below.

**Agreed (user, 2026-11-19): it's not just Person.** Vehicle needs a new version too, and so does Car,
because it implements Vehicle.

**Proposed reading:**

- **A link's endpoints are a pair**: (Person, Car) becomes (Person, Vehicle). Changing the pair is a
  change in shape for the link as a whole, so for **both** ends:
  - **Person:** its perspective's target changed.
  - **Vehicle:** it now owns the far end, gaining a perspective.
- **Car gets a version by the cascade.** A trait version means a new version for every implementor,
  as revisions cascade (§20.0). Car's effective shape may be unchanged (`owner` is now inherited, not
  its own), but the simple rule is worth more than the exception.
- **It's still nearly free.** Every Person, Vehicle implementor and Car already conforms, so automatable
  promotion moves them all on apply. The versions mark the boundary for readers, pipelines and
  integrations on every side.
- **Bicycle** is new, at 1.0.
- **The general rule:** every element whose definition takes part in an endpoint change gets a version,
  with the usual cascade to implementors and subtypes.

## 27. Controlled lists: value identity and compatibility (user, 2026-11-19)

**Found in the code:** each list's value table has `id UUID PRIMARY KEY`, `value`, `label`,
`sort_order`.

- Items store the literal value, compared by canonical text.
- Editing a list deletes and re-inserts every value, so the UUIDs change on each edit.
- Nothing in `src/main/java` refers to a value's id.

**Agreed (user):** a value's identity is the value itself, a stable code. The label is its name: global
and immediate, like other names (§20.0). The unused value UUIDs can go.

**Agreed (user):** add **"controlled list compatibility"** to the plan. (The user's example follows.)

**The user's example (2026-11-19):**

- A list `businessUnits` is used by a type's `owner` property, and perhaps by properties on other
  types too.
- Later, it turns out not all business units serve the same function. Some are internal-facing, others
  deal with external entities.
- For one type, `owner` should use a smaller list, `publicBusinessUnits`, possibly a strict subset.
  Most items already hold a value that's in it.
- The wish: **clone the original list into a new one, reassign `owner` to the new list, and bump
  that type's revision.**

**Proposed: list compatibility is a set relation, computed from the values.** It works because values
are their own identity. Cloned values with fresh UUIDs would have looked unrelated.

| New list vs old (same value type) | Classification |
|---|---|
| same values | no change to the type (a different list, same constraint) |
| superset | widening: no revision (no valid request becomes invalid) |
| subset | narrowing: **revision** (as removing list values, §20.0) |
| overlapping or disjoint | revision (it narrows) |
| different value type | shape: **version** |

**Consequences:**

- **Nothing else is affected.** The old list is unchanged, so other types using `businessUnits` are
  untouched. No cascade.
- **Promotion is automatic:** items whose value is in `publicBusinessUnits` move to the new revision on
  apply. The rest stay behind with values that are "no longer valid": readable, round-trippable, not
  newly choosable (ratchet). A migration can move them if wanted.
- The evaluation reports it in advance: "on apply, 9,400 move; 600 hold values outside
  `publicBusinessUnits`", broken down by value.
- **Cloning** copies values and labels. After that, the two lists are separate lineages with their own
  revisions and labels.

**Incremental promotion (user, 2026-11-19), resuming §25:** ideally, offer a more incremental way to
promote items, to later revisions or to new versions. One way: when a single item is retrieved (as a
user does before editing it), include **advisory information** saying which changes would bring that
item into conformance with a later version or revision.

**Proposed reading:**

- **The advisory is the per-constraint gap (§20.0), put to use.** For example: "to reach 1.5, clear
  `originalOwner`; to reach 2.0, give `region` as a list." It's a hint in the response, like the schema
  revision hint.
- **Targets:** the latest revision of the item's own version, and the latest version, when they differ.
- **It answers "who can cross a version": an ordinary update can,** by supplying the item in the target
  version's shape. That's a one-item migration by hand, which the advisory makes discoverable.
  - Within a version, updates stay lenient: partial progress is fine (§15), and the item stays at the
    revision it meets.
  - Across a version, the item can't be half in the new shape. A crossing write has to conform to the
    target version's *shape*. Within that version, the usual revision rules then apply.
- **Where a designed migration exists for the item** (§25), the advisory can offer its result
  prefilled. What needs a person is marked as such.
- **It only advises what the caller can do.** Changes they have no grant to make are left out, or shown
  as needing someone else.
- **Cost:** single-item reads only. Perhaps on request for integrations.
- **Agreed (user, 2026-11-19): never on collection projections.**

**User (2026-11-19):** intrigued that a migration could be *designed* without being executed.

**Proposed: a designed migration has uses short of bulk execution.**

- **Lazy, item by item.** When someone opens an item the migration covers, the advisory offers the
  migration's result as a prefilled edit. They confirm it, adjust it, or leave it. Items move forward as
  people touch them, which is the incremental promotion asked for. Nothing is written without someone
  seeing it, so this isn't overwriting without anyone knowing.
- **Preview,** in a sandbox (§25).
- **Bulk execution later,** for whatever's left, if the admins choose. The same design serves all three.

**So the lifecycle is: design → test → offer (lazy) and/or execute (bulk).**

**Questions:**

- ~~Does offering a migration need the same authorization as executing it?~~ Settled below.
- When several designed migrations cover an item (to 1.5, to 2.0), the advisory offers each target's.
- ~~May an ordinary update cross a version by supplying the new shape?~~ Settled below: no.

**Agreed (user, 2026-11-19), authorization:**

- **Offering:** a migration is never offered for what the user can't change. The user's own write
  grants bound the prefill.
- **Bulk execution:** run by admins only. The authorization is either handled purely in person, or
  done through an in-system request and approval, for audit.

**Proposed:** the in-system approval could be an ordinary ntrloc process (BPMN), with the approval
recorded against the migration's execution.

**~~Agreed~~ (user, 2026-11-19; withdrawn the same day, below): an ordinary update can't cross a version; admins set up the migrations.**

- Data changes, especially shape changes, aren't a responsibility the system takes on itself.
  Admins and users make proactive decisions.
- The system can help: show admins which migrations are missing, and help set them up.
- Some migrations can't really be designed. A list reducing to a single value will most likely be
  done ad hoc, per item, by a user.

**Proposed, reconciling the last point with "no":** a migration can leave the decision to a person.
The admin still designs it: source, target, and for `regions` → `region`, "a user chooses one of the
item's values". Users then carry it out item by item, through the advisory. So crossing a version
always goes through a migration an admin set up. That's the proactive decision about *whether* and
*how* items may cross. The per-item choice, where it can't be mechanical, is the user's.

- So "needs a person" is part of a migration's design, not a gap in it.
- **Missing migrations, shown to admins:** "Product 2.0 has 950 items at 1.x with no migration".
  Shown in the changeset evaluation, and on an ongoing view.
- Promotion is unaffected: it changes no data, so it isn't the system taking on a data change.

**User (2026-11-19), stepping back:**

- **Agreed:** a migration is a tool specifying a transformation from one shape to another. Separate
  the definition from its execution: a bulk update is the execution of a definition.
- **If** migrations also serve as advisories, a migration may be complete (all transformations
  needed to reach the target; required for bulk) or partial (some). "Maybe all of this is overkill."
- **Agreed value proposition:** an item needs a migration only when a change is so substantial the
  system can't handle it automatically (a list property becoming a string, a link change needing a
  user's decision). Some things won't be handled by a migration at all, even one an admin designs.
- In the end a migration is either (1) a change to all items, agreed by admins and users, carrying
  risk because of its scale, or (2) a change item by item, done by a user. At best the migration then
  serves as a hint. "Maybe there's not enough value there to even worry about it."

**Proposed: drop partial migrations; keep two simpler things.**

1. **Complete migrations: definition and execution.** Bulk needs a complete definition anyway, to test
   in a sandbox, approve and execute. No partial form.
2. **The gap advisory, from the schema alone.** "To reach 2.0: give `region` as a list" is computed from
   the item and the target version. It doesn't need a migration. It tells the user *what* is needed,
   which is most of the help. A migration would only add a *proposed value*, and only where the
   transformation is mechanical. Mechanical cases are exactly the ones bulk execution handles.
   So a hint from a partial migration adds little.

**That reopens one point:** with partial migrations gone, what lets a user carry an item across a
version item by item (the `regions` → `region` case), given that admins must decide proactively?

- **Proposed:** a lighter admin decision. The admins **open a crossing**: "items at 1.x may be brought
  to 2.0 by hand." The user edits through the gap advisory, and the write must conform to 2.0's shape.
  This is §11's "transition path" in its minimal form: a permitted route with no transformation
  attached.

**Agreed (user, 2026-11-19), replacing the above:** the user withdraws "admins make deliberate choices"
for user-driven migrations. If the system can work out the advice that brings an item into conformance
with a newer version, admins needn't be involved. There's no "crossing" to open. A user editing an item
can either:

- **edit it in place**, at its current version and revision, or
- **choose a version or revision to target.** The system and UI give the information and guardrails
  that ensure a valid decision.

**So:**

- **An ordinary update may target a newer version or revision.** This extends rule 4: updates may target
  the item's own version/revision (the helpdesk case) or a newer one. Creates still target the latest.
- **Migrations are for bulk only:** complete definitions, executed by admins with authorization.
  Partial migrations are dropped.
- **The gap advisory is the guardrail:** computed from the schema, on single-item reads, bounded by the
  user's grants.
- The "open a crossing" proposal is withdrawn.

**Agreed (user, 2026-11-19, by deferring the alternative):** a save that targets a newer version or revision must conform to that target in full.
Otherwise it's refused, with the remaining gap shown. A partial attempt stays an edit in place, never a
half-move.

**User (2026-11-19), open:** should partial progress toward a newer conformance be prohibited until an
item fully conforms? The user can see a case for allowing it, but can't visualize how it would look or
act.

**Proposed picture:**

- **Within a version, partial progress already exists.** Product 1.1, with 1.3 requiring two new
  values: the user edits in place and supplies one. The value is kept. The item stays at the revision it
  meets, and conformance hasn't decreased. The per-constraint gap shrinks from two to one, and the next
  read's advisory says so. Nothing new is needed.
- **Across a version, the item itself can't be half in the new shape.** The real case for partial
  progress is a move that **one person can't finish**: 2.0 needs `region` as a list *and* a new
  `exportCode`, and the user has no grant to write `exportCode`. Or they simply run out of time.
  Refusing the save throws their work away.
- **What it could look like: a pending move, held with the item.** The user saves their partial 2.0
  form as pending. Everyone else still reads the item at 1.x; it hasn't moved. Editors see "a move to
  2.0 is in progress: `exportCode` still needed", and someone with the grant completes it. On
  completion, the item moves to 2.0 in one write. It's like a changeset, for one item's data.
- **Agreed (user, 2026-11-19): defer it; rare use cases.** The full-conformance rule ("a targeted save must meet its target")
  stands for now. A pending move can be added later without changing it, because it only holds what the
  rule would otherwise refuse.

**Open:** whether this is needed at all, and its relation to item edits in flight (system model notes
§7: ledger entries carry `state` and `commit_id`).

**User (2026-11-19), still concerned:** the user still struggles to imagine how not gating item upgrades
behind link upgrades is achievable, or whether it even makes sense. "It certainly doesn't make sense to
me, intuitively." The earlier decision stands, but is under question.

**Proposed reframe, for intuition:**

- **Links are peers of items** ("links carry the same weight as items"). Peers don't gate each other. A
  Product doesn't wait on its Covers' conformance, and by the same token a link, as a peer, doesn't make
  its ends wait.
- **What each owns:**
  - **The item's version and revision** cover its properties and its perspectives (names, targets,
    cardinality).
  - **The link's** cover the link's properties.
  - **Definitions** are bound across both (one consistent schema revision).
- **Readers aren't left guessing.** Rule 1 applies per element: a projection returns each item *and*
  each link with what it conforms to. A Product page showing two Cover links, one with `assignedReason`
  (link r2) and one without (link r1), shows each as what it is.
- **The alternative, stated plainly:** links are *part of* the items at their ends. Gating then
  follows, along with the 3-legged race. It's a coherent model with a known cost, not an error.

**Open:** which model matches the user's intuition. A concrete case where the peer model feels wrong
would show it.

**User (2026-11-19), the underlying worry:**

- "Links carry the same weight as items" means links have never been second-class citizens in ntrloc.
  They're critical to how data is modeled and leveraged: link properties in projections, marker
  decisions based on link information as well as item information.
- That power has an inevitable cost: real complexity when changing the data model. The system can
  tell consistent from inconsistent, but when does keeping things consistent make a change
  unmanageable?
- In solving one problem (item conformance upgrades), are we creating another (link conformance
  upgrades, or at least reasoning about them)?

**Proposed response:**

- **The link problem exists whatever we choose.** Once link properties can be added as required later,
  links can fall behind. The choice is only whether that shows up on its own or entangled with items.
- **Gating doesn't remove link reasoning; it adds it to item reasoning.** For `assignedReason`:
  - **Peer model:** "link type revised; 3,000 links lack `assignedReason`; Products and Covers
    unaffected; pipeline X reads it, check it handles absence."
  - **Gated:** "3,000 links lack it, so 2,800 Products and 3,000 Covers can't reach their latest,
    which also blocks their own, unrelated revisions."
- **Uniformity is what keeps it manageable.** Link conformance isn't a second system. It's the same
  one applied to another kind of element:
  - the same states (conforms, behind, gap)
  - the same rules (ratchet, helpdesk, creates at the latest)
  - the same tools (promotion, bulk migration, the advisory on edit)

  That *is* "links aren't second-class": they get exactly the treatment items get.
- **Where the real cost shows: readers that combine item and link data** (projections, pipelines). That's
  where admins need help, and the consistency check and evaluation give it: who reads what, and how
  many elements lack it. The UX acceptance test applies: the admin sees "3,000 links lack a reason",
  never version numbers.

**User (2026-11-19): two aspects to weigh.**

1. **Mechanical:** how the information is stored.
2. **Conceptual:** how hard links are to reason about and use.

An item can have many links to many items. With items and links versioned independently, you get a
combinatorial nightmare of intersecting versions: Product 2.1 with a 1.3 link to a 1.6 Cover, a 2.4 link
to a 1.2 Contributor, a 1.0 link to a 1.3 Collection. "It's pretty scary."

**Proposed response:**

- **Readers only see versions; revisions don't change shape.** Every revision of a version has the same
  shape, and differs only in which constraints are met, which matters to writers. So for anything
  *reading*, that neighborhood is "Product v2; links v2, v1, v1; Cover, Contributor, Collection v1".
  The revision digits are a writer's concern, surfaced through the advisory on edit.
- **Versions are rare.** They need shape changes. (Corrected: only *narrowing or lateral* endpoint
  changes make new link types; widening one versions both ends, §26.) A
  typical neighborhood is nearly all v1, with one element at v2 after a deliberate shape change.
- **Gating wouldn't shrink the combinations.** Product and Cover vary independently under any model,
  because they're separate items. Gating removes only the link's own number, and pays for it with
  coupling.
- **Nobody reasons about the combination.** Behaviour never depends on it:
  - **Pipelines and projections** are checked against definitions, which are bound in one schema
    revision.
  - **At run time,** each hop reads the element in front of it, with its own version.
- **Mechanically it's linear, not combinatorial.** Each item and each link records its own current
  conformance (version and revision ids). No combination is ever stored. It should be a column on
  `register_item` and `register_link`, not a join, because live projection performance is a hard
  constraint (system model notes). History goes to the conformance ledger.
- **The UI needn't show numbers at all** (the UX acceptance test). "This link has no reason" is
  enough.

**Agreed (user, 2026-11-19): items are their own thing.** A link is a relationship between items.
Relating items, and being related to them, isn't intrinsic to the items themselves.

**The user's worry, sharpened: markers through links.** One of the most powerful aspects of marker
decisions is that they use link information to govern access to items. So item X's security is partly
governed by its links to Y, and Y's links to Z. If Y's link to Z changes in certain ways, that affects X.

**Proposed response:**

- **Gating wouldn't change this.** X's pipeline reads the Y–Z link as it is, whatever X's version is.
  Holding X back doesn't add a value to an old link. The security reasoning is the same under either
  model. What matters is that the pipeline's handling of old links is **explicit**.
- **So, a guardrail for marker pipelines specifically:** a pipeline reading anything beyond the minimal
  contract (a link property some links lack) must state what absence means. Default: fail closed,
  meaning less access. The consistency check refuses a pipeline that leaves it unstated. This promotes
  the earlier proposal to flag such readers into a requirement, for security-relevant readers.
- **The reach is computable.** The pipeline's reads, through links, form a dependency path (Product →
  Cover → Supplier link `embargoed`). The changeset evaluation can say: "pipeline for Product reads
  Cover → Supplier `embargoed`; 12,000 Products may change markers on re-evaluation."

**A tension this exposes:** marker re-evaluation is a prepared job the admins start (§23). If a
changeset *restricts* access, stored markers keep the old, wider access until the job runs.

**Open:** must security-tightening re-evaluation run on apply, or at least be offered then? Or is
the admin's choice of timing, with that window shown explicitly in the evaluation, enough?

**User (2026-11-19):** perhaps part of the example's complexity comes from its being a violation of the
Law of Demeter.

**Found in the code:** pipeline contexts chain without limit. `StepToItem` and `StepToLink` each carry
a `next` (`access/Context.java`), so a condition on X can read the Y–Z link, or further. There's no
predicate that reads another item's *markers*.

**Proposed: a Demeter-style rule for pipelines.**

- **One hop.** A pipeline reads its own item, its own links (their properties), and the items directly
  at the other end of those links (their properties, and their markers).
- **Further reach goes through markers.** Y's pipeline reads the Y–Z link and decides a marker on Y
  (e.g. *Supplier embargoed*). X's pipeline reads "Y has *Supplier embargoed*", not the Y–Z link
  itself. Y's marker vocabulary becomes the contract its neighbours depend on.
- **What it buys for versioning:**
  - A change to the Y–Z link type affects only pipelines one hop away from it, here Y's. The consistency
    check and the pipeline versions stay local.
  - X is affected only if Y's *markers* change meaning.
  - Each hop's reasoning about old links (the absence guardrail above) is done once, by the pipeline
    nearest to the link.
- **Costs:**
  - Expressiveness: a deep condition must be built as a chain of markers, each designed for it.
  - A new predicate: reading a linked item's markers.
  - Re-evaluation becomes a cascade. Y's markers change, so X is re-evaluated, which needs ordering, and
    a cycle check (X and Y deciding markers from each other).
- **Softer alternatives:** keep multi-hop reads, but have the consistency check and the evaluation
  surface any path deeper than one hop ("this pipeline depends on the Cover → Supplier link
  structure"). Or limit depth to two.

**Open:** the user's choice among these.

**Agreed (user, 2026-11-19): markers aren't a channel between items.** Security markers should be
theoretically invisible between items, not something items know about each other. So the one-hop rule
that routes further reach through markers is rejected. **Deferred (user):** some level of indirection
may have value; virtual properties come to mind. The user will come back to it.

**The user's canonical example:**

- Product is at 1.2 and Cover at 2.3, and a Product can be linked to a Cover.
- A marker decision on Cover applies access markers based on its Product's embargoed status. This is
  *the* canonical use of links in marker decisions.
- A new link property, `active`, is added, and the marker should be set if the Product is embargoed
  *and* the link is active.
- Some Cover → Product links don't have `active`. So the decision has to account for v1 links (without
  it) and v2 links (with it).
- "Only 2 items and 1 link, and it's already getting a little iffy."

**Proposed response:**

- **The iffiness is absence, not versioning.** Adding `active` to Cover itself would give exactly the
  same problem: old Covers lack it. Under gating, old links would still lack it too. No model of
  versions removes it. Absence comes from adding to a model that already has data.
- **The pipeline never branches on versions.** Conditions are written on values, and "absent" is one
  state a value can be in. Nothing says "if link v1".
- **What an old link's `active` should be is a business decision**, and the system should force it to
  be made once, not guess. Two ways:
  1. **Backfill: a complete, mechanical bulk migration** ("set `active` = true on all existing links").
     After it runs, every link has a value, and the pipeline only ever sees present values. It's
     recorded and attributed, so nothing is invented silently. Here it's probably the natural move,
     because "add `active` to existing relationships" usually means "they're all active until we say
     otherwise".
  2. **State what absence means** in the condition (the absence guardrail above; default fail closed).
- **The changeset evaluation can prompt for it:** "`active` is new on Cover → Product; 4,000 existing
  links have no value; pipeline *Cover access* reads it. Backfill, or say what absence means?"

**The converse (user, 2026-11-19):** the link used to have a property and the marker decision uses it.
Removing the property surely requires a decision change.

**Proposed: yes, and the changeset forces it.**

- Removing the link property makes a **link type revision** (§23, applied to links). Old links holding a
  value stay at the older link revision (surplus = non-conformance), still readable.
- Cover's pipeline reads a property that no longer exists, so it's structurally incompatible. The
  consistency check refuses the changeset until the decision is restated, which forces a **new pipeline
  version**.
- **This extends the pipeline rule.** "A new pipeline version is required by one thing only: an item
  type change that breaks compatibility" (§24) becomes: **a change to anything the pipeline reads**,
  meaning its own item type, the link types it steps through, or the item types at their ends.

**The question this raises: association.** Pipeline revisions are associated with item type revisions
(§24). Here Cover's own definition hasn't changed, but its pipeline must cross a version. Either:

- **(a)** the new pipeline version is associated with Cover's existing revision, replacing the old one
  for all Cover 2.3 items, or
- **(b)** Cover gets a revision (2.4) whose only change is the new pipeline association, so each
  association stays fixed once made. Every Cover promotes trivially.

(a) is lighter. (b) keeps "item type revision ↔ pipeline revision" a fixed pair, which helps audit
("which rules governed this item at 2.3?"), though marker changes are attributed to their pipeline
revision anyway.

**Agreed (user, 2026-11-19): marker decisions are bound to item revisions *and* (possibly) link
versions and revisions, not simply to item revisions.**

**Proposed: two kinds of binding, kept apart (as for items and links, above).**

- **Definitions: a pipeline revision is bound to everything it reads.** That's its item type revision,
  the link type revisions it steps through, and the item type revisions at their far ends. The
  consistency check verifies the pipeline against all of them. Since a schema revision is one consistent
  snapshot of every definition, that's the same as saying a pipeline revision is checked against, and in
  effect from, a schema revision.
- **Instances: which pipeline decides an item is chosen by the item's own revision only.** A link's
  revision doesn't select a pipeline. Otherwise dispatch would be combinatorial (the "nightmare" above).
  The selected pipeline reads each link as it is, handling absent values by its stated rule.
- **Link *versions*:** a pipeline must be compatible with every version of a link type it reads that
  still has links, until those links are migrated (case 3, migrate the links). The consistency check
  knows which versions still have links.


### 26.x Agency and Photographer: link property changes and projections (user, 2026-11-19)

**The example (user):** a link between Agency and Photographer, `agency` from the Photographer side and
`employees` from the Agency side, with a required link property `hireDate`. Queries run from either
side: agencies that hired a photographer in the past month, photographers hired on a given date.

**The change (user):** `hireDate` becomes optional, and a required boolean `isFullTime` is added.

**Proposed reading:** the link type goes r1 → r2. Agency and Photographer are unchanged. Existing links
stay at r1, and none promote, since none has `isFullTime`. New links must carry `isFullTime`.

**Open (user's concern, 2026-11-19): projections.** "You can't simply project photographers that have a
link with `isFullTime` true, or false. You literally have no idea what link properties are projectable,
because the link properties are on the link, which is independent of the photographer."

**Proposed response:**

- **What's projectable is known from definitions.** A projection is interpreted in a schema revision. The
  perspective names the link type, and its latest revision lists `isFullTime`. Instances drift
  independently; definitions don't.
- **What's unknown is per-link presence.** The result is three-valued: true, false, or absent (like
  SQL `NULL`). Old links match neither true nor false, and "`isFullTime` is absent" can be asked
  directly.
- **The same holds for items.** A required `licenseNumber` added to Photographer leaves older
  Photographers absent in the same way.
- **Guardrails:** the changeset evaluation warns of the absent count when the property is added, and a
  backfill removes the third state.

Asked of the user: is it the three-valued result that's troubling, or a different sense of "no idea
what's projectable"? Awaiting the user's answer (screenshots to follow).

### 26.y The source of the tension: lack of encapsulation (user, 2026-11-20)

**The example (user, diagrams):**

- Cover v1 (`name`, `colorspace`).
- Product v1 (`name`, `embargoed` optional boolean).
- Product v2 (`name`, `status` required string list); `embargoed` is gone.
- Cover's marker decision: if `product.embargoed = true`, set markers X, Y, Z.
- Cover `ab1f4` is linked to Product `bc4a89` (v1, `embargoed: true`).

**Agreed (user, 2026-11-20): the tension between item types, and between item types and links, as they
change over time comes mostly (perhaps entirely) from a lack of encapsulation.** Cover's decision reaches
into Product's internal shape, so a private change to Product breaks Cover.

**Proposed: each item type publishes a contract, separate from its shape.**

- **Shape vs contract:**
  - **Shape** is what the type stores: `embargoed` in v1, `status` in v2. It's private.
  - **Contract** is what the type promises its readers. Product publishes `isEmbargoed`.
- **Product owns the mapping per version:**
  - v1: `isEmbargoed = embargoed`
  - v2: `isEmbargoed = "embargoed" in status`
- **Cross-boundary readers see only contracts.** Another type's pipeline, a far-side projection and an
  integration read the contract, never another type's shape.
- **A shape change that keeps the contract is invisible to others.** Product v1 → v2 never touches
  Cover. Only a contract change has outside consequences, and it's deliberate and rarer.
- **Links fit the same pattern.** A perspective exposes the link's contract (`isFullTime`, with Agency's
  stated meaning for absence), not the link's raw revisioned properties.
- **Relationship to earlier topics:**
  - **Virtual properties:** a contract is a derived, published property.
  - **The Demeter concern:** a reader depends only on its neighbour's contract.
  - **Absence:** the owner states what an absent value means, once, in the mapping.
  - **The combinatorial worry:** readers see one contract per type rather than shape × revision.
- **Costs:**
  - Authors declare contracts.
  - Every shape version needs a mapping to the current contract, or the contract must version.
  - The mapping is the owner's code, and it must be readable and efficient enough to query on.

**Open:**

- Whether same-type readers (the type's own pipeline and UI) also go through the contract.
- How a contract versions.
- Whether contract values are computed on read or materialized.

**Agreed (user, 2026-11-20):**

1. **Item types should be treated like classes.** If item types were classes, no decision would be
   allowed to "reach into" another class's members.
2. **Semantics and mechanics should be clearly separated.** Contracts (if that's the name) are
   semantic: what a type *means* to others. Shape is mechanics: how it stores that meaning.

**Proposed, following from the class analogy:**

- **Members and accessors:**
  - **Shape properties are private members.**
  - **Contract terms are public accessors.**
- **A type's own pipeline and UI are its "methods":**
  - They may read its shape directly.
  - They're already bound to its revision, so they cost nothing extra.
  - This tentatively answers the first open question above.
- **Everything outside the type speaks semantics only.** That covers other types' decisions, far-side
  projections, integrations and grants.
- **Versioning follows the same split:**
  - **Mechanics** (shape) version as now.
  - **Semantics** (contract) changes are the only ones with outside consequences.

**The example with accessors (user's diagram, 2026-11-20):**

- **Product v1:** `isEmbargoed()` means `embargoed` exists and is true.
- **Product v2:** `isEmbargoed()` means `status` exists and contains "EMBARGOED".

**Observations:**

- **The contract is the shared name and meaning.** Each version supplies its own implementation.
- **Absence is decided inside the accessor**, once, by the owner. In v1, absent means not embargoed.
- **"Status exists" in v2 is defensive.** `status` is required, so it only matters for items that don't
  conform.
- **Cover's decision still reads `product.embargoed`.** Under the rule it becomes
  `product.isEmbargoed()`, and then survives Product v1 → v2 unchanged.

**Agreed (user, 2026-11-20): concepts persist while the data model changes.** To most users and admins,
a product has the *concept* of being embargoed whatever "embargoed" is made of. A Product evolves,
gaining and losing properties and changing links, but some broad conceptual aspects don't change: "a
Product is a Product is a Product."

**Proposed reading:**

- **What an item type is:**
  - **The item type is a concept.** Its identity and meaning persist across versions.
  - **Versions are the concept's mechanical realizations over time.**
- **The contract is the concept's vocabulary.** "Embargoed" is a word people use about Products, and
  it's stable because the concept is stable.
- **People think, search, grant and decide in the vocabulary.** "Embargoed products" is how they
  think; `status contains EMBARGOED` is not.
- **Much of the vocabulary is trivial.** `name` is both a term and a property (a pass-through), so
  the split costs little where nothing has changed.
- **The system's job is to hold concepts steady while the mechanics evolve.**

**Agreed (user, 2026-11-20): confront the 3-legged race with OOP 101.** Don't let marker decisions reach
into items. Decisions work with contracts, and as long as the contracts remain stable, the specific item
versions become less and less relevant. Item types (and, if possible, links) should evolve independently.

**Proposed consequences (to fold into §20.0 once settled):**

- **The legs are tied only through contracts.** The legs are Product, Cover and the link. Each leg's
  shape evolves alone, and coordination is needed only when a contract changes.
- **Pipeline binding narrows.** This revises the 2026-11-19 positions in §26:
  - **Before:** a pipeline revision was bound to everything it reads, and a new pipeline version was
    needed when anything it reads changes.
  - **After:** it's bound to its own type's revision (its "methods" may read its own shape), plus the
    contracts of the other types and links it reads.
  - **A new pipeline version** is needed only when its own type's shape changes, or a contract it reads
    changes.
- **Association options (a)/(b) mostly disappear.** Product v1 → v2 forces no Cover pipeline change.
- **Links get contracts too.** A perspective exposes the link's terms. Link revisions become the link's
  private business.
- **What remains hard is contract change**: adding, deprecating, removing or redefining a term.

**Agreed (user, 2026-11-20; generalizing): marker decisions are expected to apply consistently across
item versions.** Everyone expects there to be "a decision" that restricts Cover access when the Product
is embargoed. Nobody cares what version or revision either item is at. For a 1.3 Cover (latest 1.5)
linked to a 2.7 Product (latest 2.9), *none of that matters*. What matters is that Cover access is
restricted when the Product is embargoed.

**Proposed consequences:**

- **A marker decision is policy, which is semantic.** It's written once, per concept, and applies to
  every item of that concept at any version.
- **Decisions read contracts only, including their own type's.** This revises the "methods may read
  their own shape" reading above, at least for decisions. If Cover's decision read Cover's shape, it
  would again vary by Cover version.
- **Pipeline *versions* tied to item versions become unnecessary.**
  - A decision has one history of revisions (policy changes).
  - Each revision is checked against the contracts it reads.
  - Item versions no longer select a pipeline.
  - This revises §24 and the 2026-11-19 positions: Product 1.3 ↔ pipeline 1.1 no longer applies, and
    "instance pipeline selection by item revision" goes too.
- **The price moves to the owner.** Every type must implement its contract for every version that still
  holds items. A version that can't answer a term the policy reads is a consistency-check failure.
- **Security benefits.** A policy that silently varies by item version is both a surprise and a hole.
  One policy over contracts closes it.

**Agreed (user, 2026-11-20): a third kind of conformance, *semantic conformance*.**

- Data conformance led to **revisions**.
- Structural conformance led to **versions**.
- What's being discussed now is **semantic conformance**.

**Proposed reading:**

| Conformance | Question | Marked by | Who cares |
|---|---|---|---|
| Structural | Does it have this shape? | version | the type, writers, integrations at the mechanical level |
| Data | Do its values meet the constraints? | revision | writers |
| Semantic | Can it answer the concept's vocabulary? | contract (the term set) | everyone else: policy, cross-type readers, users |

- **An item is semantically conformant** when its version implements every contract term.
- **Semantic conformance is per version, not per item.** A version either implements the term or it
  doesn't. Absence within an item is handled inside the accessor.
- **An item can be structurally and data-wise behind yet semantically conformant.** For policy and
  readers outside the type, that's all that matters. This is why a 1.3 Cover linked to a 2.7 Product
  "doesn't matter".
- **Semantic non-conformance arises only from contract change.** A new or redefined term leaves older
  versions without an implementation until the owner supplies one or migrates the items.

**Open:** how contracts themselves are identified and changed (versioned? only added to and
deprecated?).

**Clarified (user, 2026-11-20):** a decision transcends item versions and revisions ("the decision is the
decision"). Its own specifics can change over time, but it's never bound to an item version.

**Agreed (user, 2026-11-20): access markers also transcend item versions and revisions.**

**Proposed notes:**

- **A marker is a semantic label** ("embargo-restricted"). It's the output of a decision, which is also
  semantic, so nothing in it refers to shape.
- **An item's markers survive promotion and migration unchanged.** Moving a Cover from 1.3 to 1.5
  neither adds nor drops markers.
- **A migration must preserve the contract's answers,** or a later re-evaluation will change the
  markers. If a migration flips `isEmbargoed()`, that's a security-relevant change, and the migration's
  evaluation should say so.
- **Stale markers come from policy change, not item change.** This is the existing re-evaluation job.
- ~~**Open:** grants that name properties tie access to shape. Should they name contract terms
  instead?~~ Answered by the user below.

**Agreed (user, 2026-11-20): grants are bound to properties.** A grant can't be meaningfully separated
from the properties it grants access to.

**Proposed notes:**

- **Grants are bound to a property's identity, not to a version.**
  - Since names are global and identity persists, a grant follows its property across every version
    that has it.
  - It still applies to older items holding a removed property, and it's inert where the property
    doesn't exist.
- **When shape is replaced, grants don't carry over.** In Product v1 → v2, `embargoed` becomes `status`,
  and a grant on `embargoed` doesn't carry to `status`. The changeset evaluation should list the grants
  on removed or replaced properties, so admins can add the matching grants.
- **The split:**
  - **Grants** (access to data) are mechanical, bound to shape.
  - **Decisions and markers** (policy) are semantic, bound to contracts.

**Agreed (user, 2026-11-20): links are hidden behind the contract too, at least for marker decisions and
the like.**

**Proposed:**

- **A contract can include relationship terms.** Cover exposes `product` (→ the Product concept), and
  each Cover version maps it to whatever link type realizes it.
- **The decision reads `cover.product.isEmbargoed()`.** That's contract to contract, never a raw link
  type or link property.
- **If the link is replaced** (narrowing or lateral → a new link type), Cover remaps `product`, and the
  decision is untouched.
- **Link properties are reached as terms of the relationship**, mapped by the owning perspective.
- **Demeter:** chaining through relationship terms is allowed. A type may also offer a direct term
  (`isProductEmbargoed()`) where that reads better. Open: whether chain depth should be limited.

**Raised (user, 2026-11-20): state machines and processes** are also tied to items and links, and also
subject to the 3-legged race.

**Proposed reading:**

- **Their reads** (guards, conditions) are like decisions: they read contracts.
- **Their writes** (actions that set properties or create links) are the hard part, because writing
  needs shape.

**Proposal (user, 2026-11-20, tentative: "may, maybe"): item types may support *methods*.** Methods are
contracts too, but take parameters. Each version or revision maps them to concrete property, link and
link property setters.

**Proposed reading:**

- **Accessors and methods:**
  - **Accessors are queries.**
  - **Methods are commands.**
- **An example:** `Product.embargo(reason)`.
  - v1 sets `embargoed = true`.
  - v2 adds `EMBARGOED` to `status`.
  - A process calls `embargo` whatever the Product's version.
- **Methods can cover links:** `Product.assignCover(cover)`, `Cover.detach()`.
- **State machines would read accessors in guards and call methods in transitions,** never touching
  shape.

**Open:**

1. ~~**Authorization.**~~ Settled by the user below. Does invoking a method need grants on the underlying properties? Those vary by
   version, which is surprising. Or does it need a grant on the method itself, like a public method
   over private fields? Either way, it has to be reconciled with "grants are bound to properties".
2. **Version on write.** Does a method on a 1.3 item use 1.3's mapping and keep it at 1.3, or require
   the target version?
3. **Expressiveness.** A declarative mapping (checkable, previewable) vs arbitrary logic.
4. **Result conformance.** Each mapping must leave the item conforming to its version.

**Proposal (user, 2026-11-20): state machines interact with items only through the item contract
(readers and writers).** A state machine is then bound to the contract and insulated from item type
version and revision details. The concern that led to methods was the same as for marker decisions:
direct binding to item properties and links. Already agreed: state machines aren't constrained by
property grants; transition grants govern user access.

**Proposed reading (supports the proposal):**

- **A state machine is behaviour over a concept,** like a decision is policy over one. It has one
  definition, applied to every item of the concept at any version, with its own edit history.
- **Its pieces map onto the contract:**
  - **Guards** read accessors.
  - **Transition actions** call methods.
  - **Processes** started by a transition do the same.
- **Authorization for state machines is largely settled already.**
  - The transition grant authorizes the step, and the methods run under it, like a public method over
    private fields.
  - The general method-authorization question (open, above) remains for callers outside state
    machines.
- **The consistency check:**
  - Every version still holding items must implement each accessor and method the state machine uses.
  - A gap blocks the change that would cause it, or it's flagged as the owner's work.
- **§8 (work in progress when an item moves to a newer version) largely dissolves.** An item mid-flow
  can move from 1.3 to 1.5 without the state machine noticing, since the contract answers the same.
- **Open:**
  - **User tasks with forms** that edit item data. A form over properties is shape. A form could
    instead collect a method's parameters.

**Agreed (user, 2026-11-20): forms prompt for method parameters, not properties.**

**Observation (user): "we're turning item types into classes with interfaces."**

**Proposed notes:**

- **Keep it authorable by admins.** Mappings should be declarative (term → property or expression,
  method → setters), not code.
- **Default contracts keep simple types free.**
  - Generate a pass-through accessor and setter for each property, and a relationship term for each
    perspective.
  - Admins only write a mapping when the shape moves under a term.
- **Open:**
  - **How traits relate to contracts.** Traits are shared shape today. A contract is closer to what
    an interface means, so traits might *be* the place a shared contract is declared (e.g. a
    `Restrictable` trait offering `isEmbargoed()`).

**Agreed (user, 2026-11-20): methods are purely internal.** They aren't directly invocable by users, so
they have no grants of their own. Authorization is left to whatever uses them: state machines
(transition grants) and, later, processes. Processes aren't designed yet.

### 26.z How contracts change (2026-11-20)

**Agreed (user, 2026-11-20):**

1. **Identity.** Contract terms are identified like properties: stable identity, global name.
2. **Kinds of change:**
   - Adding a term is free.
   - Changing an implementation is private.
   - Removing a term requires a new version or revision.
3. **Contracts version and revise.** Contract compatibility is checked across all relevant types as part
   of a changeset.
4. **A shared contract can be declared on a trait or a supertype.**

**Proposed:**

- **Removal is a version,** not a revision. It breaks readers, which is the version test's concern.
  Open: does the user mean version, revision, or a distinction by case?
- **Redefinition** (same name, new meaning) is undetectable by the system. Treat it as removing the old
  term and adding a new one, so the readers are surfaced.
- **The changeset is the unit of compatibility.** Removing a term that a decision or state machine still
  reads fails evaluation, unless the same changeset also updates those readers.
- **Trait and supertype contracts cascade.** A term removed from a trait versions every implementor, as
  for shape.

**Agreed (user, 2026-11-20, "at least I think so"): signatures exist outside implementations.**

- `isEmbargoed()` is *declared* at Product's item type (concept) level.
- Its concrete *implementation* belongs to a specific revision, or to the version if a new version is
  being created.

**Proposed reading:**

- **The contract has its own axis, beside shape:**

  | Level | Holds | Changes |
  |---|---|---|
  | Item type (concept) | signatures | adding is free; removing (or redefining) is a **contract version** |
  | Version | shape (+ implementations, when created) | shape change |
  | Revision | data constraints + implementations | constraint change; implementation change |

- **This answers removal.** Removing a signature changes the concept's contract, so it's a contract
  version. It isn't an item version, because shape may not change at all.
- **Fixing or supplying an implementation for an older version** (e.g. Product 1.3, which still holds
  items) is a new revision of that version. This matches the pattern for pipelines on older versions.
- **The semantic conformance check is a matrix:** every signature in the current contract × every
  version or revision still holding items has an implementation.
- **Readers** (decisions, state machines) bind to contract versions only.

**Agreed (user, 2026-11-20): contract versions are for audit only.** If a contract definition exists,
all revisions and versions of the item type must implement it, and every consumer (marker decisions,
state machines, etc.) can use it, whatever the consumer's own version or revision.

**This revises the above:** consumers don't bind to contract versions. There's only the current
contract.

**Proposed consequences:**

- **Removing a signature** requires every consumer of it to stop using it in the same changeset.
  Otherwise evaluation fails.
- **Adding a signature is free for consumers but not for the owner.** Every version or revision still
  holding items needs an implementation, in the same changeset. Open: whether adding a signature for
  older versions is a new revision of each, or just part of the contract change.
- **The system can propose implementations.** It can suggest a pass-through where a matching property
  exists in a version, leaving only the real gaps for the admin.

**Agreed (user, 2026-11-20):**

- **Consumers have only a current version in effect.** Marker decisions (definitely) and state machines
  (hopefully) can be changed, but only the current version is in effect.
- **Adding an implementation to an older version may be a *patch*,** e.g. 1.3.1.

**Proposed reading of a patch (version.revision.patch):**

- **What it changes:** implementations only, never shape or data constraints.
- **Items aren't affected:**
  - No item's conformance changes, so a patch needs no promotion.
  - Every 1.3 item is implicitly at the latest 1.3.x.
  - Item records keep version.revision. The patch is for audit ("which mapping answered
    `isEmbargoed()` on date D?").
- **Implementation changes in general become patches.** That includes fixing a mapping for the latest
  version too, not just adding one to an older version. This refines "implementations belong to
  revisions" above.
- **Open:**
  - **State machines with only a current version:** items mid-flow when a state machine changes,
    e.g. their current state is removed. This is §8 territory, now about state machine change rather
    than item change.

## 28. Traits and supertypes as contracts (2026-11-20)

Starting point (agreed): a shared contract can be declared on a trait or supertype.

**Proposed:**

- **Declaring and implementing:**
  - **A trait or supertype declares signatures,** as an item type does.
  - **Every implementor or subtype must implement them,** for every version still holding items (the
    semantic matrix extends through the hierarchy).
- **Default implementations:**
  - **A trait may supply a default,** written against the trait's own shared properties. For example,
    `Restrictable` contributes `embargoed`, and its default is `isEmbargoed() = embargoed is true`.
  - **An implementor inherits the default or overrides it.** Product v2, whose `status` replaces
    `embargoed`, overrides it.
  - **A supertype's implementations are inherited by subtypes the same way.**
- **Polymorphic consumers:**
  - A decision or state machine written against `Restrictable` applies to every implementor: one
    decision for Product, Cover, and anything added later.
  - A relationship term targeting a trait (Person `vehicles` → Vehicle) reads Vehicle's contract.
- **Cascades:**
  - **Adding a signature to a trait:** every implementor needs an implementation in the same changeset.
    A default satisfies them all at once.
  - **Removing one:** every consumer must stop using it, including those reading it through an
    implementor.
  - **Changing a default implementation:** a patch for every implementor that inherits it. Overriding
    implementors are untouched.
  - **The trait's *shape* still cascades versions** as before. Contract changes don't, since signatures
    live at the concept level.
- **Contract-only traits (pure interfaces):** a trait with signatures and no properties. It lets
  unrelated types share a vocabulary without sharing shape.

**Open:**

1. **Default implementations and overriding:** yes or no.
2. **Contract-only traits:** allowed?
3. **Name collisions:** two traits declaring the same term name on one type (names are global per type).
   Is this forbidden, or resolved explicitly?
4. **Whether consumers may target a trait's contract directly,** rather than each type's.

**Agreed (user, 2026-11-20):**

- **Trait- and supertype-based contracts are equally usable** by state machines and decisions. This is
  the most natural reading.
1. **Default implementations make sense.** Proposed: implementors may override them.
2. **Traits with no properties are allowed.**
3. **Two traits on one type may declare terms with the same name** (e.g. `isOrdered`). Terms are keyed
   by ID, so there's no collision. The UI disambiguates (`SomeTrait.isOrdered()` vs
   `ParentType.isOrdered()`).
4. **Decisions and state machines can target any contract term available on their associated item
   type,** including those declared by any implemented trait or supertype.

**Proposed notes:**

- **Each term needs its own implementation.** Two same-named terms from different traits are
  implemented separately: the same answer if the type wants, different ones if not.
- **Removing a trait from a type** removes its terms from that type's contract. Consumers of those terms
  on that type must change in the same changeset.
- **This refines "names are global".** A term's name is global *for its declaring element*, not unique
  across a type's whole contract.

## 29. Link contracts (2026-11-20)

> **Partly superseded (2026-11-27):** governing implementations, move-together groups and incremental
> progress are withdrawn. Link contracts themselves stand. See §20.0.

Starting point (agreed): links are behind the contract too, at least for decisions and the like.

**Proposed:**

- **A link type is a concept with its own contract.**
  - Its properties (`hireDate`, `isFullTime`) are private shape.
  - Its accessors (`isFullTime()`, `hiredWithin(period)`) are public.
  - Each link version or revision implements them, with patches as for items.
  - Both perspectives share the one link contract.
- **Relationship terms are on the item types.**
  - Photographer's contract has `agency`, Agency's has `employees`, and each item version maps its
    term to a perspective.
  - Traversing a relationship term yields the far item *and* its link. Consumers read both through
    their contracts. For example, `photographer.agency` gives you `agency.isPublic()` and
    `link.isFullTime()`.
- **Absence is settled in the link accessor.**
  - For r1 links with no `isFullTime`, the link type's owner states the answer once (e.g. false, or an
    explicit "unknown").
  - This bears on the user's projection concern (§26.x). Queries on contract terms get the owner's
    answer, not a raw three-valued property.
- **A relationship term may map to more than one link type.**
  - After a narrowing or lateral change (a new link type), Cover's `product` can map to old and new
    link types together until the old links are migrated.
  - Consumers never see the replacement.
- **The cardinality of a relationship term** (one vs many) is part of the contract. Changing it is a
  contract change, separate from the perspective's cardinality constraint, which is shape or data.
- **Methods cover links.** `Agency.hire(photographer, hireDate, isFullTime)` maps to "create link with
  properties". Link-property parameters come from the link contract.
- **Chaining:**
  - `cover.product.isEmbargoed()` chains contract to contract.
  - There's no artificial depth limit.
  - The evaluation shows each consumer's dependency chain, so far-reaching dependencies are visible.

**Open:**

1. **Link types have their own contract,** shared by both perspectives?
2. **A relationship term may map to several link types** (bridging a link type replacement)?
3. **Projections and queries on contract terms.** If users query semantically ("embargoed products"),
   the query engine must evaluate accessors efficiently. This ties into "computed on read vs stored".
4. **Chain depth:** unlimited but visible, or limited?

**The user's example, "How interfaces ease data changes" (diagram, 2026-11-21).** "Even with contracts in
place, links can get tricky without careful consideration."

| | Shape | Perspective |
|---|---|---|
| Cover v1 | `name`, `colorspace` | `product` [Product, 1–1] |
| Cover v2 | `name`, `colorspace` | `products` [Product, 1–any] |
| Product v1 | `name`, `embargoed` | `cover` [Cover, 0–1] |
| Product v2 | `name`, `status` | `covers` [Cover, 0–any] |

- IProduct declares `isEmbargoed(): boolean`, implemented by v1 and v2.
- ICover is empty.
- The link goes from one-to-one to many-to-many (single → multiple on both ends: shape, so versions).

**Observations (proposed):**

1. **A relationship term leaks cardinality.** If ICover exposed `product`, v2 couldn't implement it: one
   product became many. A decision written as `cover.product.isEmbargoed()` must become a quantified
   `any(cover.products).isEmbargoed()`. That's a contract change, and every consumer changes with it.
2. **A semantic term hides it.** If ICover declares `hasEmbargoedProduct(): boolean`, then:
   - v1 implements it as `product.isEmbargoed()`.
   - v2 implements it as `any of products isEmbargoed()`.
   - The decision never changes.

   **Proposed lesson:** contracts should prefer *meaning* over *navigation*. Raw relationship terms are
   to contracts what public fields are to classes.
3. **Cardinality across versions at instance level.** One link has two ends, each item at its own
   version with its own cardinality.
   - Say a Cover v2 item adds a link to a Product still at v1 that already has a cover. Product v1's
     max of 1 is violated.
   - The Product can't simply be promoted, since v1 doesn't conform to v2 (`status` is required).
   - Proposed: a link write must satisfy *both* ends' constraints at their current versions, so it's
     refused, with the reason shown.
   - Old items on one side thereby constrain new writes from the other. The 3-legged race survives at
     the instance level, for cardinality only.

**Clarified (user, 2026-11-21):** the v1 frame shows one link type between Cover and Product, with two
perspectives (Cover's `product` [1–1], Product's `cover` [0–1]). When the original versions were
created, the link had no properties.

**The v2 frame (user's diagram, 2026-11-21):** Cover v2 `products` [Product, 1–any] ↔ Product v2
`covers` [Cover, 0–any]. The link now has a property, `isPrimary: boolean`, renamed by the user to `isActive` (the meaning of
"primary" wasn't the point).

**Observations (proposed):**

1. **Old links have no `isPrimary`, but their meaning is clear.** In the one-to-one era, every link was
   the only one, so in effect primary. The link contract absorbs this: `isPrimary()` for links that
   predate the property answers true, and for later links it reads the property. The absence is
   settled semantically, once, by the owner, with no backfill needed.
2. **`isPrimary` is ambiguous on a many-to-many link.** Is it the Cover's primary Product, or the
   Product's primary Cover? These are different facts. It may need to be two properties, one per
   perspective (`isPrimaryProduct`, `isPrimaryCover`), or be stated as belonging to one perspective.
3. **"At most one primary"** is a constraint across a set of links, not on one link. Like cardinality,
   it belongs to the perspective (the item type at that end) that it constrains, e.g. "a Cover has
   at most one primary product".

**The point (user, 2026-11-21):** establish a scenario where item type definitions *and* a link
definition both change, and see how interfaces help marker decisions, state machines, etc. deal with it.

**The scenario:**

- Cover v1 → v2 (`product` 1–1 → `products` 1–any).
- Product v1 → v2 (`embargoed` → `status`, `cover` 0–1 → `covers` 0–any).
- The link v1 → v2: no properties → `isActive`.

**Proposed worked answer.** The policy: restrict a Cover if any active linked Product is embargoed.

| Element | Contract term | Implementations |
|---|---|---|
| IProduct | `isEmbargoed()` | v1: `embargoed` is true; v2: `status` contains EMBARGOED |
| Link contract | `isActive()` | v1 links: true (they predate the property; owner's choice); v2: reads `isActive` |
| ICover | `hasEmbargoedProduct()` | v1: its one product's link `isActive()` and product `isEmbargoed()`; v2: any of its products' links `isActive()` and product `isEmbargoed()` |

- **The decision:** `if cover.hasEmbargoedProduct(), set X, Y, Z`. It never changes.
- **Every mix of instances works:** Cover v1 or v2, link v1 or v2, Product v1 or v2. Each element
  answers only its own contract, and Cover's implementation reads the link and the Product through
  *their* contracts, so it never cares which version is on the far side.
- **The cost is linear, not combinatorial.** That's 2 + 2 + 2 implementations for 2 × 2 × 2 combinations.
  This answers the "combinatorial nightmare" (product 2.1 with a 1.3 link to a 1.6 cover…).
- **Composition belongs to the element that owns the question.** "Does this Cover have an embargoed
  product?" is a question about Covers, so ICover answers it. That's Demeter, resolved.
- **State machines work the same way.** A guard reads `cover.hasEmbargoedProduct()`, and an action calls
  e.g. `cover.deactivateProduct(p)`.
  - **Open:** on a v1 link, which can't hold `isActive = false`, does the method write the property
    and promote the link to v2 (a trivial promotion), or is it refused?
- **What contracts don't solve:** cardinality across ends at different versions when writing links
  (above).

**Open (user, 2026-11-21): how the traversal from Cover to Product happens.** Product's interface
(`isEmbargoed()`) handles changes to Product's properties. What hasn't been decided is how a consumer
gets from a Cover to its Product(s). That involves links, which is why the scenario was set up.

**Proposed options:**

- **(a) Raw navigation** through the perspective (`cover.product`). This is shape: it breaks on a rename,
  on a cardinality change (`product` → `products`), or on a link type replacement.
- **(b) A relationship term in Cover's contract.**
  - For example `ICover.products()`. It targets the *concept* (IProduct), not a version, and yields each
    far item with its link, both through their contracts.
  - **Always collection-valued** (zero or more), so a cardinality change isn't a contract change. A v1
    Cover just yields a collection of one.
  - Each Cover version maps the term to its perspective(s), possibly more than one link type.
- **(c) A semantic term in Cover's contract** (`hasEmbargoedProduct()`). The consumer doesn't traverse at
  all: the traversal is inside Cover's implementation, built on (b).

**Recommendation:** (b) as the only traversal mechanism, and (c) built on (b) wherever a question is
reused or deserves a name. (a) is never allowed outside the type.

**Open:** may a decision or state machine traverse through (b) itself, e.g.
`any(cover.products(), p -> p.link.isActive() and p.item.isEmbargoed())`? Or must it ask its own type a
semantic question (c)?

**User's approach toward (b) (diagram, 2026-11-21):**

- `ICover.product(): ILink<IProduct>`
- `ILink<IProduct>.target(): IProduct`
- `IProduct.isEmbargoed(): boolean`

Traversal is Cover → link → Product, each step through an interface. The link is a first-class step
with a generic interface parameterized by its target's interface.

**Observations (proposed):**

- **The link stays visible as an object,** so link-contract terms can sit on it (`isActive()`).
- **`ILink<IProduct>` is generic over the target only.** Link-specific terms need a specific link
  interface, e.g. `ICoverProductLink extends ILink<IProduct>` with `isActive()`.
- **Each perspective sees the same link typed toward its far end:** `ILink<IProduct>` from Cover,
  `ILink<ICover>` from Product.
- **`product()` is single-valued here.** Cover v2 has many. Either collection-valued
  (`products(): Collection<ILink<IProduct>>`), or cardinality becomes part of the contract (see above).

**Agreed (user, 2026-11-21):** all three observations above. Also, **link interfaces are created only
for the perspectives consumers need.** If nothing (no decision or state machine on Product) needs
Product → Cover, there's no `ILink<ICover>` on IProduct. Nothing is created preemptively.

**Proposed notes:**

- **This fits "adding a signature is free".** The Product → Cover term can be added later, when a
  consumer first needs it.
- **The perspective still exists in shape.** Only the contract term is absent, so Product's own UI and
  writers still see `covers`. It's only consumers outside Product that can't traverse it.
- **Fewer terms means fewer implementations to maintain** across versions holding items.

**Agreed (user, 2026-11-21): if item types need contracts to hide their structural details, links do
too.** This settles open question 1 above (link types have their own contract).

**Proposed notes:**

- **A link's shape:** its properties, their constraints, and its versions and revisions.
- **A link's contract:** `target()` (the far concept's interface) plus its own terms (`isActive()`).
- **Implementations are per link version or revision:**
  - v1 (no properties): `isActive()` is true.
  - v2: `isActive()` reads the property.
  - Changes to implementations are patches, as for items.
- **The link type declares its terms once.** Each perspective's view types `target()` toward its far
  end, e.g. `ICoverProductLink` from Cover.

**The user's design comparison (diagram, 2026-11-21):**

| Design | ICover | ILink<IProduct> | IProduct |
|---|---|---|---|
| Original | `product(): ILink<IProduct>` | `target()` | `isEmbargoed()` |
| New 1 (granular) | `products(): List<ILink<IProduct>>` | `target()`, `isActive()` | `isEmbargoed()` |
| New 2 (coarse) | `hasEmbargoedProduct(): boolean` | `target()`, `isActive()` | `isEmbargoed()` |

**Observations (proposed):**

- **Both new designs break the original contract.** `product()` is single-valued and can't survive
  many-to-many, so either way it's a removal, and its consumers change in the changeset. Had the
  original been collection-valued, the granular design would only have *added* `isActive()`, and nothing
  would have broken. So relationship terms should be collection-valued from the start.
- **Granular:**
  - **For:** flexible. Consumers compose any question, and Cover's contract stays small and generic.
  - **Against:** policy logic sits in each consumer. Every consumer must remember to filter on
    `isActive()`, and one that forgets behaves differently. Consistency depends on discipline.
- **Coarse:**
  - **For:** the question is answered once, by Cover. The decision depends on one term, and changes to
    the link or to Product never reach it.
  - **Against:** Cover's contract grows with each consumer's question, and Cover names a Product notion
    ("embargoed").
- **In the coarse design, the decision doesn't see ILink at all.** Only Cover's implementation uses it.
  So ILink exists in both designs; the difference is who may use it.
- **Whether inactive links count is itself semantic.** That suggests a third shape: the relationship
  term carries the meaning, e.g. `activeProducts()`, so consumers can't forget.

**Recommendation:**

- Granular as the base, always collection-valued.
- Named coarse terms where a question is shared or security-relevant.
- Meaning-bearing filters (`activeProducts()`) where "which links count" is a rule rather than a choice.

**Open:** the user's choice.

**Agreed (user, 2026-11-21):**

- **It's not either-or.** Granular and coarse are both available. A use case may demand granularity
  ("at least 2 active products", "at least 1 embargoed product"). "We're not here to police how the
  system can be used; we offer options and let the users/admins decide." The user would personally
  recommend against coarse, but won't stop anyone using it.
- **Contract breaks can't be avoided, and shouldn't be.** A cardinality change that breaks `product()`
  is real, and the system's job is to surface it.
- **The expected workflow, a feature:**
  1. Users request the cardinality change.
  2. Admins make it in a changeset.
  3. The system says the change requires a contract change.
  4. Admins: "oh, I didn't think about that."
  5. Admins tell the users, who ask "what would the impact be?"
  6. Admins create a sandbox from the changeset and explore the implications with the users to reach a
     decision.

  The system provides the guardrails and gives decision-makers the tools to make an informed choice.

**Proposed: what step 3 should show** (changeset evaluation):

- the contract terms broken (`ICover.product()`)
- every consumer using them (decisions, state machines, forms), with where in each
- the implementations needed across versions still holding items
- in a sandbox, the concrete effect: e.g. which Covers' markers would change under the revised decision

**Agreed (user, 2026-11-21), on the remaining link questions:**

1. **A relationship term may map to several link types,** but with great caution.
2. **A link write is always held to the cardinality constraints of the item definition version being
   written.** Contracts can't break the underlying constraints of item type or link type definitions.
3. **Link mutators change link properties only, full stop.** Links don't expose methods like
   `deactivateProduct()`. Acting on the far item goes through the far item's own contract
   (`link.product.deactivate()` is fine).
4. **The system doesn't limit traversal depth.**
5. **Contracts don't factor into projections at all.** Contracts are there to ease the work of managing
   schema evolution, nothing more. This withdraws the "projections and queries on contract terms"
   question, and "computed on read vs stored" no longer bears on querying.

**Open (to confirm):**

- **For 2:** when a Cover v2 links to a Product still at v1 that already has a cover, does Product v1's
  max of 1 also hold, or only the constraints of the side whose write it is?
- **For 3:** a link mutator setting `isActive` on a v1 link (which has no such property): promote the
  link to v2, or refuse?
- **The projection concern (§26.x):** with contracts out of projections, it stays as before. Raw link
  properties are three-valued (true / false / absent), as for item properties.

**Question (user, 2026-11-21): does an item's structural conformance to a version or revision have
anything to do with its link conformance?** "Items are items and links are links" has emerged from the
discussion. How far does it extend? Product 1.1 vs 2.4 exists because of changes to the data a Product
itself stores. Thinking as a user, what does that have to do with how many covers a product can be
linked to? "Just because I changed a product's status property from a single value to a list, I can't
link multiple covers to it? That wouldn't make sense to me."

**Proposed: no. Everything about a relationship, including cardinality on both ends, belongs to the
link type, not the item types.**

- **Item versions and revisions cover only what the item itself stores:** properties and their
  constraints.
- **Link versions and revisions cover the relationship:**
  - endpoints (targets)
  - cardinality on both ends
  - link properties and their constraints
- **Perspectives are each end's *view* of the link.** Their names stay global and immediate. Their
  cardinality is a link type constraint, evaluated per item at that end.
- **In the user's scenario:**
  - The link type goes to a version allowing 0–any on Product's end.
  - Every Product, at v1 or v2, can then take many covers.
  - Product v1 → v2 is purely `embargoed` → `status`.
- **Link writes are held to the current link type definition,** consistent with "new links conform to
  the latest".
- **Relationship conformance is a constraint over a *set* of links around one item.** Tightening it
  (any → max 1) leaves some items over the limit. That non-conformance belongs to the link type
  (per item, per end), not to the item's version.
- **Endpoint widening** (Car → Vehicle) becomes a link type version only. Person, Vehicle and Car don't
  version.

**This would revise (2026-11-19 agreements):**

- "Cardinality is an item constraint" (§26).
- "A link target change versions every element in the endpoint pair, with the cascade" (§26: Person,
  Vehicle, Car). The user leaned "maybe I'm wrong" at the time.
- "Perspective owned by the item type holds name, target and cardinality." Ownership of the name may
  stay, but target and cardinality move to the link type.

**Open:**

- Minimum cardinality (a Cover must have at least 1 product). Creating a Cover then needs a link in the
  same write. The constraint is the link type's, but it gates an item create.

**User pushback (2026-11-21): link versions and revisions shouldn't be tied to perspectives.** That
"would put us on pretty shaky ground". So the proposal above that the link type owns targets and
cardinality is **set aside** for the user's alternative below.

**User (thinking out loud, "maybe?"): *relational conformance*.** A given item might have:

- a **structural conformance** level: the data it contains, and
- a **relational conformance** level: its link perspectives, their target types, their cardinality.

The two evolve independently.

**Proposed reading (supports it):**

- **Three things evolve independently:**

  | Axis | Owner | Covers |
  |---|---|---|
  | Item structural (+ data) | item type | its properties: shape → version, constraints → revision |
  | Item relational | item type | its perspectives: names, targets, cardinality |
  | Link structural (+ data) | link type | link properties only |

- **Perspectives stay owned by each end's item type,** as agreed on 2026-11-19, but version on their own
  line, separate from the item's data.
- **The parallel holds within the relational axis:**
  - A target change (shape of the relationship) is a relational *version*.
  - A cardinality change (a constraint) is a relational *revision*.
- **In the scenario:**
  - Product's relational definition moves to "`covers` 0–any".
  - A Product at data v1 can be relationally current.
  - `embargoed` → `status` is purely structural.
  - Neither waits for the other.
- **Relational conformance is per item, over its set of links:** do its links satisfy its perspectives'
  targets and cardinality?
  - Tightening (any → max 1) leaves some items relationally behind, with their data conformance
    untouched.
  - Automatable promotion applies on this axis too.
- **Link writes** are held to each end's *latest* relational definition (writes strict), whatever the
  items' data versions.
- **Endpoint widening** (Car → Vehicle) becomes relational only:
  - Person and Vehicle (gaining a perspective) get relational versions.
  - Car (inheriting it) gets one by the cascade.
  - Nobody's data version moves.
  - This lightens the 2026-11-19 position, which versioned Person, Vehicle and Car outright.
- **Contracts are unaffected.** Relationship terms map to perspectives. Implementations are per data
  *and* relational version where they read both (e.g. `hasEmbargoedProduct()`).

**Open:**

- How an item's two levels are shown and numbered (computed, rarely seen).
- Whether minimum cardinality gates an item create.
- Whether implementations are keyed by data version, relational version, or both.

**User caution (2026-11-21): only worth pursuing if its value outweighs its complexity.** It aligns more
closely, in the abstract, with how people think, but needs extreme care.

- Users always push for simplicity and flexibility, and don't like being told they can't do "the
  thing". The temptation is to give it to them.
- But it can be taken too far, and users are the first to complain when the system becomes a mess,
  even though it's the flexibility they asked for.
- Guardrails are needed, without performance or complexity suffering.
- **The worry:** separate relational conformance may add (maybe) admin mental load, significant code
  complexity, and significant complexity in stored data.

**Proposed assessment of the full relational axis:**

- **Stored data:** one more conformance entry per item. That's small.
- **Code:**
  - a second promotion axis
  - consistency checks per axis
  - contract implementations keyed by data version × relational version, which is the real risk
    (combinatorial again)
- **Admin load:** low if computed. But two levels per item is one more thing to understand.

**Proposed lighter alternative: perspectives at the concept level, without a stored relational axis.**

- **The user's pain case is a *widening*.** Cover 0–1 → 0–any loses no valid link, so by the revision
  test ("does it make an already-valid request invalid?") it needs no revision.
- **One current definition per item type.** Perspectives (targets, cardinality) are defined at the item
  type (concept) level, like contract signatures, not per version. Every Product, v1 or v2, has the
  same perspectives. `embargoed` → `status` never touches them.
- **Widening applies immediately to all items.** That covers cardinality widening and target widening
  (Car → Vehicle). There are no versions anywhere, which replaces the 2026-11-19 cascade.
- **Tightening is lenient, like data that's behind:**
  - Existing link sets over a new limit stay. They're read and round-tripped normally, and nothing is
    deleted.
  - New link writes are held to the current definition, so an over-limit item can lose links but not
    gain them (the ratchet).
  - The changeset evaluation reports the over-limit count in advance.
  - It's a diagnostic computed by count, not stored conformance.
- **Target narrowing or lateral change** stays a new link type (agreed 2026-11-19).
- **Contracts stay simple:** relationship terms map to the one current perspective set. Implementations
  stay keyed by data version only.
- **What's given up:**
  - "This item is at relational r3" can't be stated.
  - Over-limit items are found by query, not by a recorded level.

**Recommendation:** the lighter alternative. It gives the user's intuition (changing `status` doesn't
affect covers) with no second stored axis and no combinatorial implementations.

**Open:** the user's choice between full relational conformance, the lighter alternative, and the
current position.

**User (2026-11-23): not convinced relational conformance deserves to be its own thing.** The
3-legged race only exists *if and only if* the system doesn't support incremental changes that lead
toward conformance to a new version or revision without yet fully reaching it.

So full relational conformance and the lighter alternative are both **set aside** for this reframing,
pending the user's further thoughts.

**Proposed reading:**

- **The race is about all-or-nothing moves.** Cover v2 needs a Product that accepts many covers. A
  Product can only accept many covers by being fully v2, which needs `status`. So one leg can't move
  until the others are ready.
- **If a Product at v1 could take a step toward v2** (accept a second cover) without yet having
  `status`, each leg moves at its own pace, and the race disappears without a second axis.
- **This reopens the deferred question.** "A targeted save must conform to its target in full; partial
  pending moves deferred as rare" (2026-11-19). The user's position makes partial progress central,
  not rare.

**What it needs, if pursued:**

1. **What's recorded.** An in-between item is "base 1.x, moving toward 2.0", plus which of the target's
   constraints it meets. This revives the per-constraint gap (proposed earlier; the user was open to it
   but not fully on board).
2. **The write rule.** Writes ratchet: each step must meet the target's constraints for what it touches,
   and may not lose conformance already gained. An in-between item can't go backwards.
3. **Reading (rule 1).** An in-between item conforms fully to neither its base nor its target. Is it
   read as its base, with the extra data shown, or as the target, with gaps?
4. **Contracts.** Which implementation answers `isEmbargoed()` for an in-between Product? Probably the
   target's, written defensively ("status exists and…", as in the user's diagram), falling back to the
   base's where the target's inputs are missing. Or the implementation is chosen per term, by which
   inputs are present.
5. **Arrival.** When the last gap closes, the item is promoted to the target automatically.

**User's working hypothesis (2026-11-23): link conformance *is* part of item conformance.** Link changes
make new item revisions, depending on the change:

- **A cardinality change** affects only the type on the side where the cardinality changed.
- **A link property change** creates revisions on both sides of the link.

**Note:** this revises "a link property change can't adversely affect linked item versions; link
property changes revise the link type only" (agreed 2026-11-19). With partial progress, a revision on
both sides no longer blocks either side, which was the reason for that position.

**User (2026-11-23), on (3), reading:** the most natural way for a user is to see the item's **base data,
with any newly conforming data (properties and links) overlaid on top.**

- Users will never really understand or appreciate what revisions and versions *are*.
- The best hope is that the system guides them to update data in ways that bring it closer and closer
  to conformance, without making them think about revisions.
- Users have a concept of "this is what a Cover *is*", which may change over time. Openly acknowledged
  or not, what they're really thinking of is "this is what a Cover is *now*".

**Proposed reading:**

- **Users see "a Cover now", filled in from what the item has.** Base data and newly conforming data
  form one picture. The gaps to *now* are shown as guidance (the gap advisory), not as versions.
- **Where base and now differ in shape** (a single `status` in base, a list now), the base value is shown
  as-is until it's moved. The overlay can't show both at once in one field.
- **Is this the UI only, or the API too?**
  - Rule 1 ("a 1.4 item is read as a 1.4 item") was written for exact representation, and integrations
    need it.
  - The overlay could be the *user* presentation, built on exact data plus the gap.
  - **Open:** does the overlay replace rule 1, or sit above it?

**User (2026-11-23), "not sure yet" whether the overlay replaces rule 1. But:**

- **Agreed: the ultimate goal is conformance with the latest version and revision.** If the latest Cover
  is 1.8, users are guided toward 1.8 for *any* Cover, whatever its current version or revision.
- **Intermediate conformance is incidental.** An incremental change may bring a 1.2 Cover into
  conformance with 1.6, but the goal hasn't been achieved.
- **Questioning rule 1:** "I'm not so sure 1.4 should be presented as 1.4." A Cover at 1.4 has property
  X, which was removed in 1.6. Why show it any longer? How is it relevant?

**Proposed response:**

- **Agreed: X shouldn't appear as a field.** For users, a Cover is presented as a 1.8 Cover. X isn't
  part of what a Cover is now.
- **But X may still be relevant in three ways:**
  1. **As input to the move.** X's value may be what the user needs to fill a new property (e.g. X
     was split into Y and Z in 1.7). Hiding it entirely loses what they need to reach 1.8.
  2. **To semantics.** Cover 1.4's contract implementation may read X (as Product v1's
     `isEmbargoed()` reads `embargoed`). If X drives markers but is invisible, users see an effect
     with no visible cause.
  3. **To reaching 1.8.** Surplus is non-conformance, so X must be cleared before the item conforms.
- **Proposed presentation:**
  - X is shown only as *guidance*, in a de-emphasized "no longer part of a Cover" area, present only
    when non-empty.
  - Its value is visible for reference, with the action that resolves it (clear it, or move it into
    Y/Z).
  - Saving at the latest clears it, with the user knowing; the ledger keeps the history.
- **This refines "data valid when it was set is never hidden"** (agreed earlier). The data isn't hidden
  from the system, the ledger or the person resolving it. It's just not presented as part of the item's
  current shape.
- **Rule 1 would become an API and integration rule** (exact representation), with users always seeing
  the latest plus guidance. **Open** (the user isn't sure yet).

**User (2026-11-23): incrementalism may challenge marker decisions.** Decisions are bound to interfaces,
with implementations per revision or version. An item "at" 1.3 has a property set that's 1.8-compliant.
Which is in effect, 1.3 or 1.8?

**Proposed framing:** there's only one decision (current-only, agreed). The question is which contract
*implementation* answers `isEmbargoed()` for an in-between item. That's the earlier open item (4).

**Options:**

- **(a) The base's implementation (1.3) until the item fully reaches 1.8.** This is dangerous.
  - The user sets `status` to include EMBARGOED, and markers don't change.
  - Worse, following the guidance, they clear the removed `embargoed` (surplus), and the embargo is
    silently lost.
- **(b) The latest implementation (1.8).** This is also dangerous. An in-between item without 1.8's
  inputs reads as absent, so "not embargoed", unless it fails closed.
- **(c) Chosen per term, by which inputs are present.** Use the newest implementation whose inputs the
  item has. This is automatic, since declarative mappings declare their inputs. But it's ambiguous when
  old and new inputs conflict (`embargoed: true`, `status` without EMBARGOED).
- **(d) One current implementation per term, which must answer for every state an item can be in.** That
  includes any base and any partial progress. For example:
  `isEmbargoed() = status contains EMBARGOED, or (status absent and embargoed is true)`.
  - The owner states the transitional logic, including conflicts, explicitly.
  - The changeset evaluation checks the implementation against the inputs that occur in items still
    behind.
  - Patches keep the history.

**Recommendation: (d).**

- **It fits "what a Cover is now".** There's one implementation of what "embargoed" means now, which
  also knows how to read older data.
- **Per-version implementations stop making sense** once items aren't cleanly at a version.
- **It keeps the decision independent of where any item is.**
- **For security-relevant terms,** the evaluation should flag states the implementation leaves
  undetermined, and those should fail closed.

**Note:** this would revise "implementations per version or revision" (2026-11-20). The patch level
then versions the one current implementation over time.

**User's middle ground (2026-11-23), for decisions hinging on properties or links that changed:**

- Cover 1.3's decision relies only on a property valid as of 1.3, so there's no problem.
- As of Cover 1.7, the interface implementation uses both an item property *and* a link, each changed
  somewhere between 1.3 and 1.7. Those must be brought into 1.7 conformance *together*.
- Other changes can still happen individually, but that contract implementation mandates that the
  property and link change MUST go together.

So option (d) is **set aside** for this middle ground, pending the user's agreement.

**Proposed reading: implementations define *move-together groups*.**

- **Derived, not declared.** The changed inputs that an implementation reads form a group. The system
  computes it from the declarative mapping, so admins declare nothing extra.
- **The write rule:**
  - Everything else moves incrementally.
  - A write touching any member of a group must bring the whole group to the target in the same write,
    or leave it alone.
  - Clearing a removed input counts as touching the group. This also closes the danger in (a): you can't
    clear `embargoed` without setting `status` with it.
- **Choosing the implementation becomes unambiguous.**
  - For each term, the item's group is either entirely old (the base implementation answers) or
    entirely new (the newer implementation answers).
  - Mixed states can't occur, by construction.
  - This is option (c) without its conflict problem.
- **Overlapping groups merge.** Two terms reading a shared input join into one group. The evaluation
  shows group sizes, so an over-large group is visible.
- **Cross-item groups.**
  - A group that includes a link touches both ends. If the far end's implementation also reads that
    link, its group joins in, and a single write must span both items.
  - This is the 3-legged race in miniature.
  - Proposed: the evaluation flags cross-item groups, and the write API allows one atomic write across
    the items involved.

**Open:**

- Agreement on the middle ground.
- Whether a cross-item group is acceptable, warned about, or refused at changeset evaluation.

**User (2026-11-23): this doesn't resurrect the 3-legged race.** Decisions use interfaces only, and
only from the source item's perspective. Upgrading the Cover forces its property and link to update
together, but its decision only "sees" two things:

1. the 1.7 implementation of the property accessor
2. the 1.7 implementation of the Cover → Product perspective accessor

Product's implementation of its own interface is immaterial. "At least I think so, no?"

**Proposed: agreed, and it generalizes. Move-together groups never cross an element boundary.**

- **Other elements are seen only through their contracts.** Product's implementation, and the link's
  own properties, are behind those contracts.
- **So a group can only contain the writing element's own shape:** Cover's property plus Cover's
  perspective.
- **A link property change** (`isActive`) is absorbed by the *link's* contract implementation (v1 links
  answer true). It joins no item's group.
- **A Product implementation that reads the same link** reads it through the link contract too, so its
  group is unaffected.
- **What still crosses the boundary are *constraints*, not groups.** Creating Cover's links is still
  validated against Product's cardinality. That's a check on the write, not a requirement to move
  Product.
- **This withdraws** "cross-item groups: the 3-legged race in miniature" and its open question above.
  Contracts are the seams that keep groups local.

**Agreed (user, 2026-11-23), unless there's a compelling reason not to: the middle ground.**

- Changes can be made incrementally and independently, but only up to a point: where they relate to
  interface implementations.
- That's the one place where independence has to be sacrificed, and it's for a very good reason.

**Proposed (my view): no compelling reason against.** Compared with (d), the system enforces coherence
rather than admins writing transitional logic. The cost is bounded: groups are local, derived, and only
as large as the implementations make them.

**Two things to pin down:**

1. **Absent inputs.** If an item has *none* of a group's inputs (neither `embargoed` nor `status`), it's
   neither "old" nor "new". Proposed: treat it as new, so the latest implementation answers, with its
   stated absence rule.
2. **Group state: derived or recorded?** Mostly it's derivable from which inputs are present. But a
   recorded per-item, per-group state is unambiguous and cheap, and fits the conformance registry.
   Proposed: record it.

**Observations:**

- **The further behind an item is, the larger its group.** An item at 1.3 must bring every input that
  changed between 1.3 and the latest into line together, for that term. Consistent with "the goal is
  the latest", intermediate implementations matter only to items still sitting in them.
- **The UX is guidance, not refusal.** Editing one input of a group shows the others needed in the same
  save.

**Clarified (user, 2026-11-23): not "old" vs "new", but *which implementation governs*.**

- A Product at 1.3 has `embargoed`, and Product 1.3's implementation uses it.
- To set `status`, someone must do two things together: clear `embargoed` and set `status`.
- That brings the Product into *enough* conformance with 1.7 for 1.7's implementation to govern. Full
  1.7 conformance may need more, but those two changes satisfy the implementation.
- So the group boundary defines both the changes that were needed and which implementation is now in
  use for that Product. It has moved from the 1.3 implementation to the 1.7 implementation.

**Proposed: agreed, and it dissolves the absent-inputs question (1) above.**

- **Per item, per term, the system records the governing implementation.**
- **It starts as the item's base version's implementation,** and changes only when a write crosses a
  group boundary.
- **A Product at 1.3 with no `embargoed`** is governed by 1.3 until someone crosses into 1.7 by setting
  `status`.
- **Nothing is inferred from which inputs happen to be present,** so there's no ambiguity. This also
  answers (2): the state is recorded.
- **Crossing can skip.** If 1.5 also redefined the term, an item at 1.3 crosses straight to the latest
  implementation (the goal is the latest). Intermediate implementations govern only items that are
  already in them.
- **This withdraws** "treat absent as new" (proposed above).

## 30. Rule 1 and the overlay (2026-11-23)

> **Largely superseded (2026-11-27)** by "one item, one revision" (§31). See §20.0.

**User (2026-11-23), "truly not sure":** after clearing a Product's old `embargoed` and setting `status`,
the Product is at least partly 1.7-conformant. Retrieving it again, the user expects to see `status` and
*not* `embargoed`. Is that an overlay? "I'm not sure, and I'm not sure how much it really matters." It had
`embargoed` and now doesn't; it didn't have `status` and now does. "As a user, what do I care what the
old property was? I removed it."

**Proposed: it isn't an overlay. It's just the item's data, and that dissolves most of the question.**

- **What the item holds:** `status`, no `embargoed`, plus its other properties. Reading it shows exactly
  that. Nothing is translated, layered or hidden; the write itself replaced the old value.
- **Rule 1's real purpose was "nothing translates an item into a version or revision it doesn't conform
  to".** That still holds. What no longer fits is "read *as* 1.4": with incremental progress, items
  aren't cleanly at a version.
- **Proposed restatement of rule 1:**
  - An item is read as the data it actually holds, with its conformance described: its base version,
    its governing implementations, and its gap to the latest.
  - No data is fabricated or translated.
- **Each property is interpreted by its own definition,** identified by ID. So `status` (from 1.7) and
  `name` (from 1.3) sit side by side without conflict. That holds for users and integrations alike.
- **The only remaining presentation question is data the latest doesn't define,** e.g. a removed
  property X that nobody has cleared. The earlier proposal stands: show it as guidance, not as a field.
  In the user's example the question doesn't arise, because the user removed it.
- **So the overlay doesn't need to exist as a concept.** Users and the API see the same thing: the
  actual data, plus conformance.

**User (2026-11-23): with incrementalism, what does "being at a version" even mean?** Say revision 1.7
made three changes, one of them `embargoed` → `status`. The user clears `embargoed` and sets `status`.
The Product isn't really at 1.3 any more, and it isn't completely at 1.7. So what version is it "at"?

**Proposed: it isn't at any version, and with incrementalism it no longer needs to be.**

- **It conforms to no version exactly.** It's not 1.3, because `status` is surplus there. It's not 1.7,
  because two of 1.7's changes are still missing.
- **Everything that used "the item's version" has a replacement:**

  | Used for | Now |
  |---|---|
  | which contract implementation answers | the recorded governing implementation per term |
  | how to read and interpret its data | each property's own definition, by ID |
  | what a write must satisfy | the latest, with the ratchet and move-together groups |
  | what the user is guided toward | the latest, via the gap |

- **An item's conformance becomes its distance from the latest:**
  - **Current:** it fully conforms to the latest.
  - **Behind:** it has a list of gaps (missing, no longer valid, surplus), each tied to the change that
    caused it.
- **Versions and revisions remain, but as schema history.** They describe how definitions changed and
  which implementations exist (with patches). They're not a place an item sits.
- **When a new latest is published,** each item's gap is recomputed against it. That's what automatable
  promotion becomes: an operational job, with items whose gap is empty marked current.
- **This makes the per-constraint gap central.** The user was "open to it, not fully on board" before.
- **Costs and open questions:**
  - Recomputing gaps across all items on each schema change: batched, as marker re-evaluation is.
  - Strict integration readers that want an item "at 1.4" (held topic).
  - Whether an item's base version is still worth recording for audit (proposed: yes, as history, not
    as state).

**User reframing (2026-11-23):** an item isn't so much "at" a version. Version X is used as a frame of
reference, compared with later versions (or maybe just the latest), to provide the "delta guidance" the
user needs to improve an item's conformance.

**Proposed refinement:**

- **The comparison is the item's *actual data* against the latest.** It isn't version X against the
  latest. After partial progress, a comparison from X would list changes the user has already made.
- **The frame of reference is the latest** ("maybe just the latest": yes).
- **Version history is the explanation, not the comparison.** The changes between where the item
  started and the latest tell the user *why* each gap exists ("`status` replaced `embargoed` in 1.7").
- **So version X (the base) serves as:**
  - the starting point for explanations, and for the governing implementations not yet crossed
  - audit history

**User (2026-11-23): has the conformance registry now been abandoned?**

**Proposed: no. Its purpose stays, and its contents change.**

| Recorded per item | Before | Now |
|---|---|---|
| Conformance | the version/revision it conforms to | **current or behind**, with the gap to the latest (missing / no longer valid / surplus, each tied to its cause) |
| Governing implementations | (none; implied by version) | **per term:** which implementation governs. This *can't* be derived, so it must be stored. |
| Base version | its state | **history:** where it started, for explanations and audit |
| Links | each link's own conformance | the same, folded into item conformance under the user's hypothesis |

- **Why it's still stored, not recomputed:**
  - It's the only home for governing implementations.
  - It makes counts fast ("how many Products are behind?", "which still use 1.3's `isEmbargoed()`?").
  - It feeds changeset evaluation, the re-evaluation job and the gap advisory.
- **The ledger side is unchanged:** conformance changes are recorded as history (schema evolution
  notes §5.7).
- **Updated:**
  - by writes (the ratchet, and group crossings)
  - by the batched recompute when a new latest is published (what automatable promotion becomes)

**Worked example (proposed, 2026-11-23): what's tracked for one Product.**

Setup: Product 1.7 made three changes:

- **(A)** `embargoed` removed, `status` added as required. `isEmbargoed()` gets a 1.7 implementation
  reading `status`.
- **(B)** `region` becomes required.
- **(C)** `sku`'s pattern tightens.

Product P was created at 1.3, with `embargoed: true` and an `sku` that doesn't match the new pattern.

**Registry for P after 1.7 is published (batched recompute):**

- **base:** 1.3 (history)
- **conformance:** behind
- **gaps:**
  - surplus `embargoed` (A)
  - missing `status` (A)
  - missing `region` (B)
  - `sku` no longer valid (C)
- **governing:** `isEmbargoed` → 1.3's implementation
- **move-together groups:** `isEmbargoed` → {clear `embargoed`, set `status`}

**The user's write:** clear `embargoed` and set `status` to [EMBARGOED]. This crosses the group, so it's
accepted. Clearing `embargoed` alone would be refused, with the group shown.

**Registry for P after the write:**

- **base:** 1.3 (unchanged)
- **conformance:** behind
- **gaps:** missing `region` (B), `sku` no longer valid (C)
- **governing:** `isEmbargoed` → 1.7's implementation

**Ledgers:**

- **Item ledger:** the property changes.
- **Conformance ledger:**
  - gaps (A) closed
  - `isEmbargoed` governance changed from 1.3 → 1.7, at time T, by user U

**Side effect: markers on other items.** Cover's decision reads `product.isEmbargoed()`. A governance
change (or any change in the term's answer) on P means Covers linked to P need re-deciding. Here the
answer is unchanged (embargoed before and after), so no markers change. But the dependency must be
tracked.

**Later:** `region` is set and `sku` is fixed.

- **conformance:** current, as of the schema revision that published 1.7
- **gaps:** none
- When 1.8 is published, the batched recompute may make P behind again.

**User (2026-11-23): isn't "conformance: behind" just derived from the existence of gaps?**

**Proposed: yes.** Current means no gaps, and behind means at least one. It's not separate state. An index
for fast counts is an implementation detail.

**What *is* separate:** the schema revision the gaps were computed against.

- Recompute is batched, so just after 1.8 is published, P's gaps may still be those against 1.7.
- Recording "gaps as of schema revision R" says whether the list is fresh. That can't be derived.

**The registry per item, revised:**

- the gaps (with causes)
- the schema revision they were computed against
- the governing implementation per term
- the base version (history)

**User (2026-11-23): what does "per term" mean for governing implementations? Accessors and methods?**

**Proposed:**

- **Yes, both: every contract member that has more than one implementation** across the versions
  holding items.
- **Accessors and methods must switch together.**
  - Say `embargo()` is governed by 1.3 (sets `embargoed`) while `isEmbargoed()` is governed by 1.7
    (reads `status`).
  - A state machine could then embargo a Product and find it isn't embargoed.
  - So members whose implementations read or write the same inputs must share governance.
- **So governance is really per move-together group, not per member.**
  - The group `{embargoed → status}` covers `isEmbargoed()` and `embargo()` alike.
  - Crossing it switches both.
- **Members without a changed implementation need nothing recorded.**
  - The base version's implementation is implied, and it's the same as the latest's.
  - In practice, the registry records governance only for groups whose implementation changed between
    the item's base and the latest.
- **The registry per item, revised:**
  - the gaps (with causes)
  - the schema revision they were computed against
  - the governing implementation per *group*
  - the base version

## 31. Looking for something simpler (user, 2026-11-27)

**User concern (2026-11-27): the model is still too complex.**

- That covers incremental progress, governing implementations per group, gaps with causes and
  freshness.
- The user wants to explore other options that keep most of the benefits without so much complexity.

**User proposal: a new property usage, "required on create".** It's a middle ground between:

- **required:** must be supplied on create and/or update
- **optional:** can be omitted, or even removed

**Proposed reading:**

- **On create:** it must be supplied.
- **On update:** it may be omitted, so nobody is forced to fill it in when editing something else.
  - **Open:** may it be *cleared* once set? If yes, it's optional with a create-time check. If no, it
    ratchets: once set, it stays set.
- **Existing items conform without it.**
  - Adding a required-on-create property creates no gap for items that predate it.
  - It needs no promotion, migration or move-together group.
  - Only new items must carry it.
  - This is "required going forward", a common real-world intent.
- **Revision test:** a create without it becomes invalid, so it's still a revision. But every existing
  item stays conformant, so the revision is free for data.
- **What it doesn't cover:**
  - Removal (the surplus `embargoed`).
  - Shape changes.
  - Contract implementations still have to handle absence for older items (e.g. `status` absent).

**Agreed (user, 2026-11-27): "required on create" means:**

- the property *must* be set on item creation
- an update doesn't require it
- an update can't remove it (part of the ratchet)

**Proposed consequences:**

- **Old items without it may gain it** through any update, and from then on it stays set.
- **The conformance condition is "present, or absent since before it became required on create".** For
  an old item, absence isn't a gap.
- **Changing from required on create to required** is a revision that does create gaps, for old items
  still without it.
- **Changing from optional to required on create** creates no gaps. Items where it's already set simply
  can't clear it any more.
- **Removal is unaffected:** an old item with the value can't clear it, but that's the ratchet, not a
  gap.

**User proposal (2026-11-27): "deprecated" as another usage value, a ratchet of a different kind.**

- Admins use it to keep existing data available for a period before removing the property outright.
- Deprecated values can't be changed on create or on update.

**Note:** a `deprecated` usage was removed from the code in cf880ee ("read-only properties are handled by
marker permissions"). This reintroduces the name with a different, schema-evolution meaning.

**Proposed reading: deprecated + required on create replace most of the machinery.**

- **The lifecycle of a property:** optional or required → **deprecated** (frozen, readable) → removed.
- **With a deprecation period, removal needs no surplus gap.**
  - The deprecation period *is* the "anyone knowing".
  - On removal, the remaining values are dropped from current state, and the ledger keeps them.
  - Surplus non-conformance disappears as a concept.
  - **Open:** is this acceptable, given "data is never overwritten without anyone knowing"?
- **`embargoed` → `status` under the two usages:**
  - **`embargoed`:** deprecated. Old values stay visible but frozen.
  - **`status`:** required on create. New Products must have it; old ones needn't.
  - **To change an old Product's embargo,** a user *must* set `status`, because `embargoed` can't be
    edited. Deprecation funnels change toward the new property naturally.
  - **`isEmbargoed()` gets one implementation:** `status` if present, otherwise `embargoed`.
- **The key property: both ratchets are monotonic.**
  - A required-on-create property, once set, can't be removed.
  - A deprecated property can never change.
  - So "has this item moved to `status`?" is simply "is `status` present?", and once true it stays
    true.
- **What this would remove:**
  - The recorded governing implementations: the implementation is chosen by data that can only move
    one way.
  - The move-together groups: you can't clear `embargoed` alone, because you can't touch it at all.
  - Most gaps: required on create makes no gaps; deprecated-then-removed makes no surplus.
- **What remains:**
  - **Shape changes** (single → list, a type change).
  - **Tightened constraints** (a pattern, list values removed): "no longer valid" values.
  - **Link changes.**

**Open:**

- May a deprecated value be *cleared* (not changed)? Proposed: no, "frozen" means frozen. Removal is the
  only way it goes.
- Whether removal drops values (no surplus gap).

**Agreed (user, 2026-11-27):**

1. **Deprecated values are frozen.** They disappear when, and only when, the property is removed.
2. **Property removal makes the system act as if the property never existed.** It's the final step in
   retiring a previously used property.

**Proposed consequences:**

- **Surplus non-conformance is gone as a concept.** This reverses "surplus is non-conformance" (§23,
  §20.0).
- ~~**Removal only from deprecated.**~~ Set aside by the user below.
- **Removal is blocked while anything still references the property.** Contract implementations (e.g.
  `isEmbargoed()`'s fallback to `embargoed`) must be updated in the same changeset. The changeset
  evaluation lists the references, and grants on it go with it.
- **The ledger keeps the history** (assumed): "never existed" applies to current state and every read,
  not to audit.

**Agreed (user, 2026-11-27): removal doesn't require prior deprecation.**

- Most organizations will deprecate first. But if everyone says "we genuinely don't need that property
  any more", admins can just remove it, with no extra ceremony.
- Admins may deprecate first if they don't trust that statement. That's their choice.

**Proposed:** the changeset evaluation still says how many items hold a value ("N Products have a value
for X; removing it discards them from current state"). It informs, it doesn't block.

**Agreed (user, 2026-11-27): an impact analysis before changeset application is useful no matter what is
eventually implemented.**

It gathers the evaluation reports proposed so far:

- values discarded by removals
- items affected by tightened constraints
- contract terms broken and their consumers
- implementations needed
- grants on removed or replaced properties
- other unapplied changesets touching the same elements
- in a sandbox, concrete marker changes

**User suggestion (2026-11-27, "I *think*"): the goal is *not* to support an arbitrary number of
historical item versions in the inventory.** The goal is:

1. to let admins define what an item type "is now", and
2. to provide tools for users and admins to reasonably work toward bringing all items into conformance
   with the new definition.

**Proposed response: agreed, and it simplifies a lot.**

- **One definition, the current one.** Items are measured against *now*, as §30 already concluded ("not
  at a version").
- **Versions and revisions become history of the definition,** for audit and explanation. Items don't
  reference them. The schema revision (a global timestamp) remains for request dialects and audit.
- **Contract implementations: one current implementation per term,** made simple by the ratchets
  (`status` if present, otherwise `embargoed`). Patches are its history. There are no per-version
  implementations, governing-implementation records or move-together groups.
- **The transitional tools:**
  - required on create
  - deprecated
  - removal ("never existed")
  - migrations (bulk)
  - the gap advisory (per item)
  - impact analysis (per changeset)
- **The remaining sources of non-conformance, under this lens:**
  - **Shape changes** (single → list, a type change) can be expressed as *add a new property (required
    on create) + deprecate the old*. The ratchets then do the rest, so shape needs no versions at all.
    Lossless conversions (single → list of one) could instead be applied as a migration with the
    change.
  - **Tightened constraints** leave values "no longer valid". The ratchet already covers them: the
    stored value round-trips, any change must meet the current constraint, and the advisory points them
    out.
  - **Link changes:** still to work through.
- **What's given up:** readers pinned to an older shape (strict integrations, the held topic). Names stay
  covered by schema revision dialects. Shape doesn't.
- **Non-conformance reduces to one kind:** current values that don't meet current constraints, plus
  required properties that are missing. It's computable against *now*.

**Open:** does "version" survive at all as a concept visible to anyone, or only as definition history?

**User (2026-11-27): still pinning this down.**

- **Versions:** item versions and revisions will probably still be wanted ("maybe not, but I suspect
  so"). The user isn't opposed to implementations pinned to them, which makes some things easier for
  admins to reason about.
- **The goal:** allow the schema to change over time, with tools that make changes less painful (no
  downtime, no user blackouts), but not taken so far that the system becomes overly complicated.
- **Schema changes will be relatively rare,** and when they happen, they happen for a reason.
- **Users and admins think holistically:** "item X used to contain that, and now it contains this".
- **The goal then becomes "bring all of our items into alignment with what we mean now".**

**Proposed response: agreed.**

- **A schema change is one intent,** expressed as one changeset. Versions and revisions name those
  intents: a definition snapshot admins can point to and pin implementations to.
- **Alignment is the direction:** every item converges on *now*. Fine-grained per-item machinery
  (governing implementation per group, gaps with freshness) is out of proportion to rare, purposeful
  changes.
- **The design rule:** prefer a few simple, explicit tools that admins understand. These are required on
  create, deprecated, removal, migrations, the advisory and impact analysis.

**Open (one tension):** pinned implementations need to know which version applies to an item. The simplest
answer is "the last version the item fully conformed to". But then progress short of full alignment
doesn't change which implementation answers.

- Example: setting `status` on a 1.3 Product has no effect on `isEmbargoed()` until the item is fully
  1.7.
- Deprecation already removes the dangerous half (`embargoed` can't be cleared).
- Is the remaining lag acceptable, or should implementations fall back (e.g. 1.3's implementation
  consults `status` if present)?

**User proposal (2026-11-27): an item really is at a particular revision,** to make it easier for admins
to reason about how things work.

- Move-together groups for incremental changes were a nice idea, but they create a "split-brain"
  approach: an item viewed through one revision's lens for some things and another's for others.
- That's the cognitive complexity to avoid.

**Proposed: agreed. One item, one revision, one lens.**

- **Each item is at exactly one version and revision.** Its pinned contract implementations are that
  revision's.
- **An item moves only when it fully conforms to a newer revision:**
  - **Automatically,** by promotion after a changeset is applied, or on the write that completes it.
  - **Deliberately,** by a targeted save that fully conforms. This reinstates the 2026-11-19 agreement:
    a targeted save must conform to its target in full, or it's refused with the gap shown.
- **Edits in place stay lenient** (the helpdesk case) within the item's own revision.
- **Writing a property the item's revision doesn't have** (setting `status` on a 1.3 Product) is a move,
  not an edit. It's either a full targeted save or refused. No item is half in 1.7.
- **The new usages make full moves cheap:**
  - **Required on create** adds nothing a move must supply. An old Product can move to 1.7 without
    `status`.
  - **Deprecated** values travel along, frozen.
  - So most moves are just "everything else that changed", and often nothing at all, which means
    promotion is automatic.
- **Implementations stay simple:** 1.7's `isEmbargoed()` is "`status` if present, otherwise the
  deprecated `embargoed`".

**This withdraws (§29–§30, 2026-11-23):**

- incremental progress across revisions
- governing implementations per term or group
- move-together groups
- "items aren't at a version"
- gaps with freshness as the registry's core

**The registry returns to recording each item's version and revision.** The gap advisory remains,
computed against the latest for guidance.

**User (2026-11-27), to consider and debate: some affordance for incremental progress toward a new
revision.**

- Say an item type's new revision has two changes. One can be handled in bulk by a migration; the other
  needs user input.
- Then a *portion* of the new conformant data must be set and viewable, but kept "off to the side" until
  all the newly required information is supplied. That's the "gap data" again.
- "Maybe it's too complex to be practical, but it deserves consideration."

**Proposed: three answers, from simplest up.**

1. **Sequence the revisions.**
   - Put the bulk change in one revision (1.7) and the user-input change in the next (1.8), in two
     changesets applied in order.
   - The migration moves everything to 1.7. Users then bring items to 1.8 one at a time, each a full
     save of just the one thing needed.
   - This uses no new mechanism. It's a guideline, which the impact analysis can suggest ("change A is
     migratable; change B needs per-item input; consider separate revisions").
2. **Compute the bulk part rather than store it.**
   - If one change genuinely needs both, the migration's deterministic result can be computed when the
     item is read for editing, and shown prefilled in the advisory (as proposed 2026-11-19).
   - The user supplies the rest, and one full save moves the item. Nothing is stored off to the side.
3. **Stored staged data (a "pending move").** Only if users must supply input across several sessions
   before the item can move.
   - **Why it's still one lens:** staged data is inert, a per-item draft toward the target. No
     implementation, decision or query sees it until the move completes atomically. The item stays
     fully at its revision meanwhile.
   - **Costs:**
     - per-item staged storage
     - in-place edits during staging (staged values may go stale, a per-item rebase)
     - who can see staged data
     - abandoned stages

**Recommendation:** 1 as the norm, 2 where needed, and 3 deferred until a real case needs it.

**User (2026-11-27):**

- Doubts option 1 would work well. It's unclear how often bulk-migratable and per-item changes can
  just be "worked out" and separated.
- Option 2 is interesting, and may be possible.
- Some changes will almost certainly be bulk-migrated: single value → list or set. "I promise they'll
  run that in bulk if at all possible."
- **The concern:** what if a second change in the *same changeset* can't be bulk-migrated?

**Proposed: it depends on what the second change is, and most kinds don't block.**

The problem in general: the migration can't move items to 1.4, because 1.4 also needs the second
change. And at 1.3, the item can't hold the list.

| Second change | Blocks the bulk move? | Why / what to do |
|---|---|---|
| A new property needing user input | **No, if it's required on create** | Old items needn't have it. The migration moves everyone to 1.4, users fill it in over time, and admins may later tighten it to required. |
| A removal | No | It's gone ("never existed"). |
| A deprecation | No | Values travel frozen. |
| A tightened constraint (pattern, list values) | Only for items with now-invalid values | Those items stay at 1.3 until fixed (below). The rest move. |
| A new property that *every* item truly must have now (required) | **Yes** | This is the genuine case (below). |

**For the genuine cases, option 2:**

- **The migration runs.** It moves every item it can fully move.
- **Every other item is "needs a person"** and stays at 1.3, single-valued.
- **When a user opens one, the migration's result is computed and prefilled** (the list), together with
  what only a person can supply. One full save moves it to 1.4.
- **Nothing is stored off to the side.** The migration's work for those items is recomputed when the
  item is opened, which is cheap and deterministic.

**Impact analysis helps:**

- "Change B (required `region`) will stop the single → list migration from moving 8,200 items. Make
  `region` required on create instead?"
- That's the system steering toward the non-blocking form, without requiring admins to know the
  pattern.

**Open:**

- Whether "required now, for everyone" is common enough to need more than option 2.
- Whether tightened constraints should get a "going forward" form, like required on create.

**Agreed (user, 2026-11-27): option 2 is about the best that can be done.**

- **A migration stays split** between "here's what the transformation is" (definition) and "apply this
  transformation" (execution).
- **A user editing an item gets the calculated recommendation** from the migration, rather than doing
  everything by hand. That was the big pain point.
- **"Required now for everyone"** would, the user thinks, be a transformation that can be defined and
  executed in bulk in most cases (e.g. a default or derived value).
- **Even what can't be bulk-transformed gets a suggested change,** and this removes the need for "gap
  data", which the user most wants to avoid.

**So:** no stored staged data. Option 3 (pending moves) is set aside.

**Proposed note:** a migration's definition is then useful even if it's never run in bulk. It serves as
the source of per-item recommendations (the 2026-11-19 observation that a migration can be designed
without being executed).

**Agreed (user, 2026-11-27, "I think so"): tightened constraints get no ratchet or "going forward" form.**

- Bulk transformation works in some cases, through a migration.
- The rest are handled per item by users, helped by the migration's recommendation where one is
  defined.
- Items with now-invalid values stay at their revision until fixed. Edits in place follow that
  revision's rules.
- **Examples considered:**
  - max length, range, pattern
  - list values removed, or a list replaced by a subset
  - decimal places, uniqueness, minimum list size
  - link maximum cardinality
  - optional → required

## 32. Link changes under "one item, one revision" (2026-11-27)

The user's hypothesis (2026-11-23): link conformance is part of item conformance.

- A cardinality change revises that side only.
- A link property change revises both sides.

**The key question: what does "this Product is at 1.8" claim about its links?**

- **(A) The relationship set only.** Its links satisfy its perspectives: targets, and cardinality on its
  side. Each link's *property values* conform per link, at the link's own revision.
- **(B) Everything.** As (A), plus every one of its links' property values conforms.

**Why it matters:** under (B), one non-conforming link holds back *both* ends. A Product with 30 covers,
one of whose links lacks a newly required property, is stuck below 1.8, and so is that Cover. That's
the 3-legged race again, and it contradicts 2026-11-19 ("a non-conforming link holds back neither end").

**Proposed: (A).**

- **Item revisions cover link *definitions*.** A perspective's target and cardinality, and the link
  type's property definitions (so both sides revise when link properties change, per the hypothesis),
  are part of each item's revision.
- **Link instances carry their own revision for their property values,** with the same rules as items:
  one revision, one lens, edits in place lenient, moves when fully conformant, and pinned link-contract
  implementations.
- **An item's conformance never depends on another element's data,** only on its own properties and
  its own relationship set.

**Change kinds under (A), with the new usages:**

| Link change | Effect |
|---|---|
| Add an optional link property | Nothing |
| Add a link property, **required on create** | New links need it; old links conform. Item revisions on both sides, promoted automatically. |
| Add a required link property | Old links stay at their revision until filled (migration or per link). Items unaffected. |
| Deprecate or remove a link property | As for item properties: frozen, then "never existed" |
| Tighten a link property constraint | Per link: migration or user, as for items |
| Widen cardinality | No revision (no valid link set becomes invalid) |
| Narrow cardinality | A revision on that side. Items over the limit stay at their revision until links are removed (per item: someone must choose). |
| Widen the target (Car → Vehicle) | No existing link becomes invalid. Proposed: a revision on the owning side, not a version with cascade (revises 2026-11-19). |
| Narrow or change the target sideways | A new link type (agreed 2026-11-19) |
| Change a link property's shape (single → list) | A migration over links, with recommendations per link |

**Open:**

- (A) vs (B).
- Whether target widening is a revision or a version.
- Whether minimum cardinality (a Cover must have a product) gates item creation.

**User insight (2026-11-27, "I could be wrong"): links are hard for the same reason required item
properties were before "required on create".** Link cardinality and properties, as currently defined,
apply equally to new and existing items. The 3-legged race may be the result of treating existing data
and new data uniformly.

**Proposed: largely right. The race had two causes, and this names the remaining one.**

1. **Structural coupling:** perspectives pointing at specific versions. Solved by contracts and by
   targeting concepts.
2. **Retroactive constraints:** a new link rule applies to existing links and items on *both* sides at
   once, so both must be fixed before either conforms. This is the user's point.

**"Going forward" forms for link constraints:**

| Link constraint | Going-forward form | Effect on existing data |
|---|---|---|
| Link property required | **required on create** (for links) | Old links conform |
| Minimum cardinality (a Cover must have a product) | **on create**: new items must have the link | Old items without it conform. This answers "does minimum cardinality gate creation?": yes, on create. |
| Maximum cardinality lowered | **going forward**, with the ratchet: an item over the limit can lose links but not gain them | Over-limit items conform. Unlike item constraints, cardinality has a natural ratchet. |
| Target narrowed | none: still a new link type | — |

- **With these forms, nothing becomes non-conforming,** so both sides promote automatically and nothing
  needs coordinating.
- **The race reappears only when admins choose a retroactive rule** ("every Cover must have exactly one
  product, now"). Then it's deliberate, visible in impact analysis, and handled by migration and
  per-item recommendations.
- **(A) vs (B) matters less.** Going-forward forms create no non-conformance under either. (A) is
  still proposed for the retroactive cases, so one bad link doesn't hold back both ends.

**Open:**

- Whether going-forward forms become the default for link constraints added to existing types.
- Whether the max-cardinality ratchet is acceptable, given that the user rejected ratchets for tightened
  item constraints.

**User question (2026-11-27):** Product is at 1.3, and a new required-on-create property is added
(1.4). Are existing Products 1.4-conformant, or 1.3?

**Proposed: 1.4.**

- Required on create imposes nothing on items that already exist. So every 1.3 Product meets 1.4, and
  automatable promotion moves them all to 1.4 on apply.
- **The difference between old and new Products isn't their revision. It's the create-time rule they
  were subject to.** Both are 1.4.
- **The consequence for implementations:** 1.4's pinned implementations must handle the property being
  absent, because 1.4 Products may lack it. That's the price of the single lens, and it's stated once,
  in the implementation.
- The same holds for going-forward link rules (required-on-create link properties, minimum cardinality
  on create, max cardinality going forward). Existing items and links promote immediately.

**Agreed (user, 2026-11-27): links can have required-on-create properties,** the same as items.

- New links must supply them.
- Existing links work without them, and conform at once.
- They can't be removed once set (the same ratchet).
- Link-contract implementations handle their absence on older links (e.g. `isActive()` is true when
  absent).

**User question (2026-11-27):** for link cardinality, could there in theory be "cardinality for new items"
separate from "cardinality for existing items"?

**Proposed: yes, with one refinement and one recommendation.**

- **The refinement:** "existing" isn't a fixed set. A Cover created tomorrow is existing the day after.
  So the real split is **items created before the rule vs items created under it,** the same as
  required on create.
- **The ratchet carries over.** A Cover created under "at least 1 product" can't later drop to 0, just as
  a required-on-create property can't be removed once set. Items created before the rule may have 0.
- **Recommendation: one range plus a mode, not two ranges.**
  - A perspective has one cardinality, e.g. 1–any, and the mode says whom it applies to:
    - **all items** (retroactive), or
    - **items created from now on**, with the ratchet for the rest.
  - Two independent ranges per perspective would be more to understand, and would allow odd
    combinations.
- **For the maximum:** "from now on" means items created before the rule may stay over the limit, but
  can only shrink (as proposed above).

**User (2026-11-27): "I'm still struggling with this, after all this time. I keep arriving at the same
conclusion: structural conformance has to be treated as separate from relational conformance."**

This revisits relational conformance (set aside 2026-11-23 over complexity), under the much simpler model
since adopted.

**Proposed: the earlier objections are weaker now.**

- **Why the intuition keeps returning:**
  - Structure is what an item *is*. Relationships are what it's *connected to*, and those change on
    other elements' schedules.
  - Folding link changes into item revisions makes an item's revision move for reasons that have
    nothing to do with its own data. That's the user's "why can't I link more covers just because I
    changed `status`?"
- **What it would look like now:**
  - Each item is at one structural revision (its properties) and one relational revision (its
    perspectives: targets, cardinality, link property definitions).
  - Each axis has one revision and one lens. There's no split-brain *within* an axis.
  - Link instances keep their own revision for property values, per (A).
- **The earlier costs, re-weighed:**
  - **Two promotion axes.** With going-forward forms, relational changes almost always promote
    automatically. So the second axis is rarely visible.
  - **Implementations keyed by both axes (the combinatorial risk).** This is avoidable with one rule:
    - Property terms are implemented per structural revision.
    - Relationship terms (`products()`) are implemented per relational revision.
    - Composite terms (`hasEmbargoedProduct()`) are written only in terms of other contract terms,
      never shape, so they need no per-revision implementation at all.
  - **Admin load:** two numbers per item. But they answer two questions admins actually ask ("what
    data does it hold?" and "how may it be connected?").
  - **Storage:** one more entry per item.

**Open:** the user's decision. A clarifying question: is it the item's revision moving because of link
changes that feels wrong, or something else?

**User (2026-11-27):**

- Changing item revisions on a link change doesn't feel encapsulated enough.
- Treating relationships as a separate axis "just *feels* correct".
- There are no easy answers.
- **The concern for now is blast radius and conceptual complexity.**

**Proposed: compare on those two criteria, with one correction to the version above.**

**The correction:** link *property definitions* belong to the link type alone, not to the items'
relational axis. Otherwise a link property change would again revise both sides. The relational axis
holds only what each side owns: its perspectives' targets and cardinality.

**The rule this gives: every change revises exactly the one thing that owns what changed.**

| Change | Folded into item revisions (hypothesis, 2026-11-23) | Separate axis |
|---|---|---|
| Item property | that item type (structural) | that item type (structural) |
| Link property | **both item types** (+ implementors via traits) | **the link type only** |
| Cardinality | that side's item type | that side's relational revision |
| Target widened | owning item type | owning side's relational revision |

- **Blast radius:**
  - **Folded:** one link property change revises two item types and, through traits, their implementors.
    Their pinned implementations, impact analysis and promotion all move.
  - **Separate:** it revises one link type.
- **Conceptual complexity:** three owners, each with its own revision:
  - item data (structural)
  - item relationships (relational)
  - link data (the link type)

  Each change touches exactly one. That's one rule to learn, and it is the encapsulation the user felt
  was missing.
- **This withdraws the user's 2026-11-23 hypothesis,** and returns to the 2026-11-19 agreement: link
  property changes revise the link type only.

**Recommendation:** adopt the separate axis tentatively, with the one-owner rule, and test it against the
running examples (Cover/Product, Person/Vehicle).

**Clarified (user, 2026-11-27):** the user meant that *item property changes* should be isolated from link
changes. Treating link property changes as independent of an item's relational makeup wouldn't be
practical, and would be far more confusing to admins. So the correction above (link property definitions
on the link type alone) is **withdrawn**.

**Stipulated (user, 2026-11-27, "for the moment"):**

1. **Structural version:** item property definitions together make up a structural version. Each item
   exists at one.
2. **Relational version:** item link definitions (cardinality, target, link properties) make up a
   relational version. Every item also exists at one.

**Proposed consequences:**

- **Two coordinates per item,** S and R, each with one lens and promoted independently.
- **Where each change lands:**

  | Change | Lands on |
  |---|---|
  | Item property | that type's S (+ implementors/subtypes via traits) |
  | Cardinality | that side's R |
  | Target | the owning side's R; plus any type that gains or loses the far perspective (e.g. Vehicle's implementors) |
  | Link property | both sides' R (+ implementors via traits) |

- **The isolation the user wanted holds both ways.** An item property change never touches
  relationships, and a link change never touches structure.
- **Each axis has its own contract implementations.** This avoids combinations of the two:
  - Property terms are implemented per S.
  - Relationship terms (`products()`) and link terms (`isActive()`) are implemented per R.
  - Composite terms (`hasEmbargoedProduct()`) are written only over other terms, so they need no
    per-revision implementation.
- **Promotion, migrations and the advisory split by axis:**
  - **Promotion** is two independent passes.
  - **Migrations** target S or R. Single → multi links and backfilling a link property are relational
    migrations.
  - **The advisory** separates "data" from "relationships".
- **Traits and supertypes:** a trait's property changes revise implementors' S. Its perspective changes
  revise their R.
- **Registry:** S and R per item.
- **Decisions and state machines are unaffected.** They read contracts.

**The new difficulty: a link is shared by two items, which may be at different R.**

- Example: Product's R2 and Cover's R5 both add `isActive` (same changeset). A Cover still at R4
  (behind for some retroactive reason) links to a Product at R2. The link carries `isActive`, which the
  Cover's R4 doesn't define.
- **Proposed:**
  - A link write is held to both ends' *latest* R (writes strict).
  - Writing it promotes an end that then fully conforms to its latest R, or is refused, with the
    advisory.
  - With going-forward forms (required on create, cardinality from now on), every item promotes on
    apply, so both ends are at their latest and this doesn't arise.
- **Link property *values* count toward each end's relational conformance.** So a retroactive required
  link property holds back both ends' R. This is the 3-legged race, but confined to the relational axis,
  and avoidable with going-forward forms.
  - **Open:** accept that, or keep per-link revisions for values ((A) above)?

**Costs:**

- Two numbers per item, shown in the UI as "data model" vs "relationships".
- Two promotion passes.
- One more registry entry.

**User question (2026-11-27): would per-link relational versions be possible, and advisable, instead of
one global relational version per item?** E.g. Product→Cover has its own version and conformance, and
Product→Contributor has its own.

**Proposed: possible, and I think advisable.**

- **What it means:** an item has S, plus one relational version per perspective. A Product is "current on
  covers, behind on contributors", not "at R7".
- **For:**
  - **Smaller blast radius.** A change to Product→Cover never touches Product→Contributor conformance.
    An item behind on one relationship is current on the others.
  - **More useful answers.** "Behind on covers" tells admins and users where the work is. A global R
    only says "something relational".
  - **Implementations line up.** A relationship term (`products()`) depends on one perspective, so it's
    implemented per that perspective's version.
  - **The shared-link problem shrinks.** A link only concerns one perspective on each side, so other
    relationships never get involved.
- **Against:**
  - **More coordinates per item** (S + one per perspective). Mitigation: show them only when behind;
    normally "relationships: current".
  - **Registry rows are items × perspectives.** Mitigation: record only the exceptions (perspectives
    where the item is behind). Most are current, so storage stays small.
- **Two variants:**
  - **Per perspective:** Product.covers and Cover.products are separate lines, each owned by its item
    type. A link property change bumps both. This keeps ownership with each side, in line with the
    user's pushback on 2026-11-21.
  - **Per link type:** one line shared by both perspectives. Both ends always conform against the same
    version, which removes "ends at different R" entirely. But it's close to "link versions tied to
    perspectives", which the user called shaky ground.

**Recommendation:** per perspective, recording only exceptions.

**Open:** the user's choice, and whether link property values count toward each side's perspective
conformance.

**Agreed (user, 2026-11-27, "I suppose"):** link property values count toward conformance to a given
relationship (perspective) version, under the same rules as item property values: constraints, required,
required on create, deprecated, removal.

**Proposed consequences:**

- **A link with non-conforming values holds back the perspective on both ends,** but only that
  perspective. The blast radius is one relationship on each side, never the item's structure or its
  other relationships.
- **Fixing the link's values once fixes both sides.** It can be done by a link migration or per link, and
  both ends' perspective versions then promote.
- **Going-forward forms avoid the hold-back entirely** (required-on-create link properties, cardinality
  from now on).

**Agreed (user, 2026-11-27): per-perspective relational versions.** "The more I think about it, the more
inevitable it seems." Recorded in §20.0.

## 33. Conformance tracking: transitional settings (2026-11-27)

**User (2026-11-27):**

- With a required-on-create property, everything is 1.4-conformant, including Products with no value.
  Most admins would probably choose this.
- **Don't lose sight of the fact that some Products still lack the property.** Required on create is
  only meant to be a *transitional* setting, while admins and users ideally backfill it.

**Proposed: separate *conformance* from *completeness*.**

- **Conformance** asks whether the item meets its revision's rules. It answers yes/no, and sets the
  revision.
- **Completeness** asks what transitional work is still outstanding. A 1.4 Product without the property
  is conformant but *incomplete*.
- **Completeness is derived, not stored:** "Products lacking X" is a query. No registry state is
  needed.
- **What admins see:** per transitional setting, progress ("3,200 of 41,000 Products still lack
  `region`"). When it reaches zero, or close to it, the system suggests the final step: change required
  on create to required. If every item already has it, everyone promotes at once.
- **What users see:** the gap advisory lists it as recommended backfill ("`region` is missing; new
  Products require it"), not as a non-conformance.
- **Deprecated is transitional too, in the other direction.** Its progress is "Products still holding
  `embargoed`", and its final step is removal.
- **Open:**
  - Is required on create *always* transitional? Some admins may want "only new items need it"
    permanently.
  - Should admins record the intended end state (e.g. "→ required"), so the system knows what
    completion means?

**User position (2026-11-27, hypothesis): ntrloc should take a clearly defined position, with clearly
communicated consequences.**

- **Choosing required on create, deprecated, or a "from now on" cardinality is a statement of intent.**
- **The consequence (perhaps the only one for now):** a metric is captured and sent, recording the
  number of items that haven't met the target.
- **Why:** "status" is set required on create to replace `embargoed`. Left alone, nobody is ever pushed
  to clean up the old data, nobody looks at it, and nobody "closes the loop".
- **The system should nag, within reason,** or at least let someone easily see that no progress is being
  made.
- **The risk is largely administrative, but real.** While data is heterogeneous:
  - admins must handle missing data in interface implementations
  - projections keep offering both `embargoed` and `status`, forever, if nobody fixes things

**Proposed: transitions as first-class, visible things.**

- **Each transitional setting opens a *transition*, with an implied target:**

  | Setting | Target |
  |---|---|
  | required on create | required |
  | deprecated | removed |
  | cardinality "from now on" | all items |

  This answers §33's open questions: by ntrloc's position, these are always transitional, and the end
  state is implied.
- **The metric:** the count of items not yet at the target, captured over time. The trend matters as
  much as the count, so a flat line means a stalled transition ("no progress in 90 days").
- **Where it shows:**
  - emitted as an operational metric
  - in the admin UI as a list of open transitions, with counts, trend, age and stalled flags
  - in each changeset's impact analysis ("this opens a transition")
- **Closing the loop:** when the count reaches zero, the system suggests the final step (make required,
  remove, or apply to all), as a changeset.
- **Making the cost explicit:** each open transition lists its ongoing upkeep:
  - implementations handling absence
  - both properties appearing in projections
  - references to deprecated properties
- **Users:** the gap advisory suggests the backfill when they edit an affected item. Nudges are limited
  to items they're already touching.

**Agreed (user, 2026-11-27), stated explicitly: the goal is for all items to conform to the latest
structural and relational definitions.** If Covers are at 1.3, then 1.4 is created (some don't yet
conform), and *then* 1.5 is created, the target is 1.5, not 1.4.

**Proposed consequences:**

- **Per axis, per perspective:** the target is always the latest structural version and the latest
  version of each perspective.
- **A 1.3 Cover moves straight to 1.5** when it fully conforms. 1.4 is never a target of its own.
- **The machinery all aims at the latest:** migrations, recommendations, the gap advisory, transition
  metrics and targeted saves.
- **1.4's pinned implementations are needed only while items sit at 1.4.** The impact analysis can say
  when the last one leaves.
- **Open:** if a 1.3 Cover fully conforms to 1.4 but not 1.5, does promotion still move it to 1.4?
  - **Yes:** fewer revisions in use. But note "newest revision it meets" was superseded earlier, in
    another context.
  - **No:** items move only to the latest, which is simpler to explain. Old revisions linger until items
    reach the latest.

**Agreed (user, 2026-11-27): revive "newest revision it meets".** What the user mainly wanted to avoid
before was per-version gap tracking. There's no gap tracking any more, so a per-item conformance level
can be kept.

- **It shows progress.** A 1.3 item that isn't yet 1.5-conformant but meets 1.4 is marked 1.4.
- **It enables retirement.** If that was the last 1.3 item, the 1.3 interface implementation can be
  marked retired (no longer in use).

**Proposed consequences:**

- **Promotion moves each item to the newest revision it fully conforms to,** per axis and per
  perspective. The target is still the latest. Intermediate levels record progress along the way.
- **The rule:** an item is at the newest revision it fully meets, and is guided toward the latest.
- **Retiring implementations:**
  - When no item remains at a revision on an axis, its pinned implementations are marked retired.
  - Impact analysis and the registry show "revisions in use".
  - A retired revision's implementations need no further maintenance, e.g. when a contract signature
    is added.
- **Conformance can't decrease.** An edit in place can't take a 1.4 item below 1.4. It may only move it
  up.
- **The registry per item** holds the newest revision met, per axis and per perspective. It's one number
  each, with no gaps.

## 34. Impact on schema representation and projections (2026-11-28)

**Question (user):** assuming structural and relational versions, what impact will that have on how the
schema is represented and, by extension, how projections work?

**Proposed: the schema representation.**

- **Concept level (unversioned):** the item type's identity, its contract signatures, and the
  identities of its properties and perspectives, all keyed by ID. Names attach here, global and
  immediate (rule 3).
- **Structural history, per item type:** an immutable list of `version.revision` entries. Each holds
  the property definitions (shape, usage, constraints) and the property-term implementations (patch).
- **Relational history, per perspective:** the same, holding targets, cardinality (range plus mode),
  link property definitions, and relationship and link-term implementations.
  - Link property definitions are stored once and counted in both ends' perspective histories. A
    change bumps both.
- **"The schema" most callers fetch is the latest of each history,** plus a few annotations:
  - revisions in use and retired
  - open transitions
  - alternate shapes in use (below)
- **Admins never type version numbers.** A changeset diff decides which axis and level each change
  lands on (§20.0 table), and impact analysis shows the result.
- **Register:** `register_item` gets an S column. Perspective exceptions go in a small side table,
  holding only the perspectives where an item is behind. Both are indexed for transition counts.

**Proposed: the key finding for readers. The latest definition is (almost) the whole readable
surface.**

- **Removal means "never existed".** No item holds a property or perspective the latest lacks.
- **Deprecated properties stay in the latest** until they're removed.
- **Older items only *lack* things the latest has** (newer properties, newer link properties). That's
  absence, which is already three-valued in predicates (§26.x).
- **Target widening is a superset, and narrowing is a new link type.** A perspective's latest targets
  cover every link it can hold.
- **Revisions never change shape** (§26), so readers ignore them entirely.
- **The one exception: a property whose shape changed in place** (single → list, text → integer).
  Items still at the older version hold the older shape.
  - Total changes (single → list) are bulk-migrated and finish, so the old shape disappears.
  - Only partial changes (text → integer, where some values don't convert) leave it in use.
  - Retirement removes it from the surface when the last item leaves.

**Proposed: projections.**

1. **Requests are unchanged.** They name item types, properties and perspectives at a schema revision
   (the dialect). A name is valid if it's in the latest definition, so removed names are invalid and
   deprecated ones valid.
2. **Responses return values as held** (rule 1). Each item is annotated with its conformance only where
   it's behind the latest: S, or a perspective's R. Current items carry nothing, which passes the UX
   acceptance test.
3. **Alternate shapes:** the schema marks a property "also held as single, 412 items" while that's true,
   so clients know to expect it.
   - Predicates match by membership (`status = x` matches a single `x` or a list containing `x`).
   - The response never converts values.
4. **Perspectives are always projected as lists.** Cardinality changes, mode included, then never change
   a response's shape.
5. **Optional filter by conformance** (e.g. "behind on structure"), for admins working a transition.
   It's a cheap column predicate on the register.
6. **Contracts stay out of projections** (agreed earlier). Nothing here changes that.

**Open:**

- **Allow in-place shape changes, or always "add new property + deprecate old"?**
  - Always adding a new property would make the latest definition describe all data exactly.
  - In-place changes match how the user thinks ("I changed `status` to a list").
  - **Recommended:** allow in-place. Alternate shapes are transient for total changes, and visible
    and countable for the rest.
- **Sorting** on a property with alternate shapes in use.
- **Whether a projection can ask for "latest only"** as a convenience, or only use the conformance
  filter.

### 34.1 What a client sees when it requests the schema (user clarification, 2026-11-28)

**The question, clarified (user):** not internal structures, but what a reader gets from the schema
endpoint. Today the schema serves two purposes:

- **Reading:** it tells a client what's projectable (properties, links, link properties).
- **Writing:** it plays a role when editing individual items.

What does a client get when there are several structural and relational versions?

**Proposed: one schema, the latest, for both purposes. Item-specific differences travel with the item,
not the schema.**

- **Reading:** the latest definition is the projectable surface (§34).
  - Removed properties are gone, deprecated ones are still listed, and older items only lack things.
  - The only extra a reader needs is the "alternate shape in use" annotation on a property.
  - Version numbers don't appear. The schema revision (the dialect) stays as it is.
- **Writing:** the transitional rules are expressed as usages on the latest definition, so one form
  works for creates and edits:

  | Element | Create form | Edit form |
  |---|---|---|
  | required on create | required | optional until set, then can't be cleared |
  | deprecated | hidden or read-only | read-only (frozen) |
  | cardinality, mode "from now on" | the range applies | the range applies to growth; an older item may sit outside it, but can only move toward it |
  | alternate shape in use | the latest shape | the latest shape; the held value is shown in it |

- **Per item, from the item read** (single-item reads only, bounded by grants): where this item falls
  short of the latest, why, and the recommended fix (the gap advisory and migration recommendation).
  The client overlays it on the latest-based form.
  - A save that fully meets the latest is a move. Otherwise it's a lenient edit in place.
- **Why not hand clients the item's own revision definition:**
  - Revisions differ only in constraints.
  - Versions differ in shape only for in-place shape changes, which are rare and usually transient.
  - Every client would otherwise need to understand version history, and render forms that send
    users backwards.
  - The form should always point at the latest.
- **Admin-only:** the schema at a given version or revision, and the history, for impact analysis and
  audit. Ordinary clients never need it.

**Open:**

- Whether an edit form should show a value held in an alternate shape converted to the latest shape
  (single shown as a one-element list), or as held, with a prompt to convert it.

### 34.2 Can one schema serve retrieve, create and update? (user, 2026-11-28)

**The question (user):**

- Today the schema tells a client everything it needs to retrieve, create and update.
- Can one schema representation still serve all three?
- It seems unlikely for updates, which will trend toward per-item requirements and hints.

**Proposed: one format, two scopes.**

- **Agreed in substance:** updates are inherently per item. That's already partly true today:
  - permissions come from markers and grants on the item
  - available transitions come per item (`ProjectedItemState`)

  Conformance adds a third per-item input.
- **The type-level schema** answers "what a Product is". It's the latest definition, plus usages and
  annotations (§34.1).
  - It's sufficient for retrieve and create.
  - It's the base for update.
- **The item-level edit descriptor** answers "what you can do to *this* Product, and what it needs".
  It's derived on a single-item read, never stored. It's the latest definition with per-item overrides:
  - **permissions:** which properties and perspectives this principal may change
  - **ratchets and freezes:** required-on-create properties already set (can't clear); deprecated
    properties (frozen); cardinality allowances (over the maximum, may only shrink)
  - **conformance:** where the item falls short of the latest, and why
  - **recommendations:** migration-computed values to prefill, and what only a person can supply
  - **held shape:** where a value is held in an alternate shape
- **The same vocabulary at both scopes.** The descriptor uses the schema's own property and perspective
  definitions, with overrides. A client then understands one model, applied at two scopes (like a class
  and an instance), rather than two representations.
- **It consolidates what's scattered today:** permissions, states and conformance hints all describe
  per-item affordances.

**Open:**

- Whether the descriptor is part of the item read (an `include` option, like permissions and states
  today) or a separate resource.
- Whether create gets a descriptor too, for per-user create permissions or defaults, or stays
  schema-only.

**User (2026-11-28), the underlying concern:**

- The nature of the schema changes. Today "the schema is the schema": one representation tells a
  client most of what it needs.
- With versions, that's no longer as true.
- Assumption: update concerns are split into a per-item representation. The client requests the item
  first (a single-item projection). The response includes the item's data and what can be set on it,
  what's missing, and so on.

**Proposed notes on the assumption:**

- **The schema keeps one job: what a type is,** for retrieve and create. What it gives up is "what
  can I do to this item", which was only ever partly its job (permissions and transitions were
  already per item).
- **The descriptor is a snapshot, not a guarantee.** The server revalidates every write. The update
  carries:
  - the schema revision (as today)
  - the item's revision stamp, to detect changes since the read

  A stale request gets a fresh descriptor back instead of a confusing failure.
- **It applies to single-item reads only.** Collection projections never include it, consistent with
  the gap advisory.

### 34.3 Separate read and create representations? (user, 2026-11-28)

**The question (user):** if one schema representation serves both reads and creates, isn't it more
complex than a separate "read" representation and a separate "create" representation would be?

**Proposed: yes. The two needs barely overlap beyond names and shapes, and splitting them makes the
transitional vocabulary disappear from both.**

| | Read needs | Create needs |
|---|---|---|
| Elements | everything projectable, including deprecated | only what can be set on a new item; deprecated is absent |
| Shape | the latest, plus alternate shapes in use | the latest only |
| Usage | not needed (perhaps a "deprecated" flag, for information) | plain required or optional: "required on create" is simply *required* here |
| Constraints | not needed | needed (ranges, patterns, controlled list values) |
| Cardinality | list, plus targets | the range only; the mode is irrelevant, since a new item is always created under the rule |

- **The create representation has no transitional concepts at all.** For a new item, every transition
  is already at its target: required on create *is* required, deprecated *is* gone, and "from now on"
  *is* "now".
- **The read representation has almost none:** a deprecated flag and alternate shapes.
- **Transitional complexity lives only at item scope** (the update descriptor), where it actually
  applies.

**The resulting set: two vocabularies, at two scopes.**

| | Type scope | Item scope |
|---|---|---|
| Readable | read schema | (the item's data, as held) |
| Writable | create schema | update descriptor |

- **Create schema and update descriptor share one input vocabulary.** The descriptor is "the create
  schema, adjusted for this item": optional-but-ratcheted, frozen, allowances, gaps, recommendations.
- **No sync cost.** All of them are derived from the same internal definitions, with the same element
  IDs.
- This echoes the earlier read view vs write view distinction (§ on views): reading is free to be
  broad, and writing must map exactly onto what can be set.

**Open:** whether to offer a combined response as a convenience (e.g. for the admin UI), or keep the
endpoints strictly separate.

**User (2026-11-28):**

- **The admin schema and the user schema are already separate,** with different representations:
  - The admin one is closer to the underlying reality, e.g. property IDs, which users never see.
  - The user one hides such details.
  - The user expects them to diverge further.
- **In the user UI, nobody runs projections and creates or updates items at the same time,** so
  nothing stops having a separate read representation and write representation.

**Agreed in substance; proposed shape:**

- **Admin schema:** the underlying reality:
  - IDs
  - structural and relational histories, with version numbers
  - revisions in use and retired
  - open transitions
  - implementations
  - impact analysis inputs
- **User read representation** (type scope): the projectable surface (§34.3).
- **User write representation:**
  - type scope: the create schema
  - item scope: the update descriptor

  Both are in one input vocabulary.
- **This resolves the "combined response" question.** The admin UI uses the admin schema, and users
  get no combined response.
- **Not a conflict:** a write screen still reads.
  - Picking a link target means a projection over the target type, using the read representation.
  - Showing current values comes from the single-item read that carries the descriptor.

  These are separate requests, each using one representation.

## 35. Creates and permissions (user, 2026-11-28)

**Agreed (user):**

- Permissions come from grants, mostly predicated on markers. `item-type:create` (and read) are
  direct grants.
- **A type-level create permission lets a user supply required properties and links** they may have
  no permission to write, or even read, afterwards.
- **A creator can lose sight of a property they supplied, or of the whole item.** The values they
  supply drive marker decisions whose markers may not grant them read.
- **That's acceptable only when intended** (e.g. an intake or submission flow). It must be deliberate,
  never a surprise: users won't understand why they can't see something they created two seconds ago,
  and the system will be perceived badly.

**Proposed: evaluate the markers of the proposed item before committing the create.**

- **Contracts make it possible.** Marker decisions are current-only policy over contracts (§20.0), so
  they can run against a proposed item exactly as against a stored one.
- **The create is checked against the result:**
  - Would the creator have `item:read` on the item?
  - Would they have read on each property they supplied?
- **If not:** the create is refused with a plain explanation ("you wouldn't be able to see this item
  after saving"). The exception is when the admin has made it intentional.
- **Making it intentional:** a setting on the create grant (or the item type), e.g. "creators may lose
  access", for intake flows. The create form can then say so up front ("once submitted, you won't be
  able to view this").
- **The same evaluation can drive the create form live,** as the user fills it in, warning before they
  save rather than refusing after. That bears on whether create needs a descriptor (§34.2 open).

**Open:**

- Refuse, or warn and let the user confirm, when the setting isn't on.
- Whether the explanation reveals too much policy (it tells the user something about how markers are
  decided).
- What to do about property-level *write* after create (the creator can see a value but no longer
  change it). It's probably acceptable, but it should be predictable too.

**User (2026-11-28): the system may already hold enough to decide whether a create will behave as
expected.**

1. Required properties are known; they must be set no matter what.
2. Link cardinalities are known.
3. The marker decision pipeline is known and fully deterministic, given the item's values, its links,
   link properties and other items' properties. So the marker outcome is known.

From that outcome we know whether the user will have edit permission on all required properties,
whether any grant gives them read on the item, and so on.

**Proposed: right for a concrete create at commit time, with limits elsewhere.**

- **Exact for a submitted payload.** Run the pipeline on the proposed item, in the create's own
  transaction, so the far-side items it reads can't change between check and commit. Resolve grants
  for the creator's groups. The answer is exact.
- **Not a static guarantee before values exist.** "Can this user ever create a Product they can see?"
  or "which fields should the form offer?" would mean searching over possible values. That's
  intractable in general.
  - Live form feedback is the same exact check, run on the values so far.
  - The answer can change as values are added, so it advises; only the submit decides.
- **Inputs that aren't in the payload must be included or excluded explicitly:**
  - **System-assigned values:** created time, the creator, defaults, the initial state, if the pipeline
    reads them. These are known at commit, so they're fine if the check runs where they're assigned.
  - **Time:** a decision that reads "now" (an embargo date) is exact at commit but can flip later.
  - **Asynchronous effects:** processes started on create that later change values or markers. The
    check covers the commit only.
- **After create, it's ordinary policy.** Re-evaluation, group membership changes and changes to linked
  items can all change access later. That isn't the create surprise; it's the normal behavior of
  markers.
- **Explanation is possible.** A decision evaluation can report which rule produced each marker. That
  lets the refusal or warning point at the values responsible ("setting `region` to EU removes your
  access"), subject to the policy-disclosure question.
- **Cost:** a full pipeline evaluation, including traversals, per check. That's fine on submit. Live
  checks should be debounced and evaluated server-side.

**User (2026-11-28): could the pipeline be "run backwards"?** That is: start from the outcome we want
(the creator keeps access) and work out which inputs produce it.

**Proposed: yes, in principle. It isn't wild. It's symbolic evaluation (constraint solving), and it's
tractable if the decision language stays analyzable.**

- **How it works:**
  - Treat the item's unsupplied values as unknowns, and walk every path through the pipeline.
  - Each path gives a condition (a conjunction of comparisons) and a marker outcome.
  - Combine the outcomes with grants, then collect the paths where the creator keeps read. The union of
    their conditions is the answer.

  Example: "you keep access if `region` ∈ {NA, APAC} or `visibility` = internal".
- **What keeps it tractable:**
  - conditions built from comparisons, ranges, controlled-list membership and boolean combinations,
    over contract terms
  - finite rule sets
  - known hit policies

  Gap and overlap analysis of decision tables is the same kind of reasoning.
- **What makes it hard:**
  - **Accessor implementations as arbitrary expressions.** Either keep them in the same restricted
    language, or treat an opaque accessor as "unknown" (the analysis then says "can't tell", and the
    forward check decides).
  - **Traversal inputs.** Other items' values are concrete once a link target is chosen. Before that,
    the choice of target is itself an unknown, over a finite but possibly large set. Hybrid: symbolic
    over the item's own values, concrete over linked items once chosen.
  - **Time:** a free variable, unless it's pinned to "now".
- **Two uses, with different payoffs:**
  - **Users:** form guidance, i.e. which values keep their access, before they type anything. Useful,
    but the live forward check already covers most of it.
  - **Admins (the bigger payoff):** questions such as:
    - "Can any member of group G create a Product they can't see?"
    - "Which values cause that?"
    - "Does this policy change open or close such cases?"

    This is policy analysis, and it belongs in impact analysis.
- **The forward check stays the authority** at submit. The backward analysis only advises.
- **Design implication, worth deciding now:** keep marker conditions, and ideally accessor
  implementations, in a restricted, analyzable language. Arbitrary code there would close this door
  for good.

**Open:** whether to adopt that restriction now, and whether opaque accessors are allowed at all, or only
with "can't analyze" as their cost.

**User (2026-11-28): marker decisions are already defined along strict lines,** using only predicates
and values ntrloc defines, never open-ended expressions.

**Confirmed in code:** the pipeline's predicates are a closed, sealed set:

- typed value comparisons (string, number, date, boolean)
- list and link aggregates (size, count, sum, avg, min, max)
- presence and existence
- state predicates
- any/all/none combinations
- one identity comparison, "equals self"

Contexts are typed steps (to link, item, property, state machine).

**Proposed consequences:**

- **Backward analysis is feasible for decisions as they stand.** Every predicate has known semantics.
- **The parts that need the most care:**
  - aggregates over lists and links (arithmetic over unknown values; still decidable for these forms)
  - per-instance quantification over to-many traversals
  - wildcard patterns
  - identity comparisons
- **The open question narrows to contract implementations.** Once decisions read contracts (§26.y),
  accessor implementations sit between the pipeline and the data. They should be written in the same
  closed vocabulary (or a compatible one), or analyzability is lost exactly where decisions meet
  types.

**Agreed (user, 2026-11-28): contract implementations are built from a controlled vocabulary,** much
like marker decisions. The whole path from data, through contracts, to markers and grants therefore
stays analyzable, both forward (the commit-time check) and backward (guidance and policy analysis).

**Proposed:**

- **Share the vocabulary.** Implementations use the same typed steps, predicates and aggregates as
  decisions, plus whatever mapping forms accessors need, e.g.:
  - "`status` includes `embargoed`"
  - "`status` if present, otherwise `embargoed`"
  - value mapping between controlled lists
- **Methods (setters)** need a matching controlled form for writes (set, add to list, clear).
- **Analysis can then treat an accessor as its definition** (inlining it), rather than as an opaque
  unknown.

**Open:** the exact set of mapping forms for accessors and methods. To be derived from the examples
(Product, Cover, Agency, Photographer) when contracts are designed in detail.

**Alternative (user, 2026-11-28), not favored by the user: item constructors.** Admins define create
forms in advance (which fields, perhaps preset values), and users or groups are granted access to each
constructor. The user's doubt: it doesn't seem to solve many, if any, of the real permission
challenges. Recorded as open, not rejected.

**Proposed assessment:**

- **What constructors would genuinely add:**
  - **Pinned values make outcomes predictable for a whole class of creates.** A constructor that fixes
    the values driving marker decisions can be checked once, at design time, over its remaining free
    fields.
  - **A place to state intent.** A "submit for review" constructor is an intake flow by name.
  - **They bound what a user writes on create** to the constructor's fields.
- **What they don't solve:**
  - The outcome still depends on any free field that decisions read, so the commit-time check is still
    needed.
  - Permissions after create are unchanged.
- **What they cost:**
  - Another admin artifact.
  - Another schema consumer to keep compatible as types change (more blast radius).
  - Overlap with the create schema.
- **Conceptually they fit the class model:** a constructor is a method with parameters, and forms
  already prompt for method parameters (§20.0).
- **Recommendation:** not a permission mechanism. The create check, together with an "intake" setting
  on the create grant, covers the real problems. Constructors (or presets) can stay as a possible later
  UX convenience, built on methods.

**Agreed (user, 2026-11-28): the type-level create permission stays, as the first gate.** A user
without `item-type:create` isn't allowed to start *trying* to create an item of that type.

**Proposed: creates are checked in two layers.**

1. **Gate (static, cheap):** `item-type:create`, a direct grant.
   - It decides whether the Create action appears at all, and whether the create schema is offered.
   - It's checked first on submit.
2. **Outcome (exact, per submission):** the commit-time evaluation of the proposed item's markers.
   - Would the creator keep read on the item and on the properties they supplied?
   - The answer is refused, warned, or allowed by an intake setting.
   - The same evaluation gives live advice while the form is filled in.

- **The gate answers "may you try".** The outcome check answers "will this create behave as you'd
  expect".
- **The intake setting naturally lives on the create grant,** next to the gate it qualifies.

**User (2026-11-28): use backward analysis to guide the *conditions* of a create.**

- **The example:** a user with `item-type:create` creates a Photograph, which must link to a
  Photographer. The UI says to create one at the same time, or choose an existing one. They choose an
  existing one.
- **The problem:** given the proposed properties and that Photographer, no path through Photograph's
  pipeline yields markers that grant the user read on the Photograph.
- **What could be offered:** access would have followed had they chosen a Photographer whose status is
  "active".
- **The question:** how feasible is that?

**Proposed: feasible. The key is to compile the backward analysis once, rather than solve it per
interaction.**

- **Compile an access condition** per (item type, creator's groups): the union of every pipeline path
  whose markers grant the creator read. It's expressed over:
  - the item's own values
  - the contract terms of linked items, e.g. `photographer.status = active`

  It's computed once and cached, then invalidated when the decisions, the relevant grants, or the
  groups' grant sets change.
- **The condition then splits into two kinds of guidance:**
  - **Over the item's own fields:** form validation and hints ("choose `visibility` = internal to keep
    access").
  - **Over a link target:** a filter for the target picker. The pipeline's predicates and projection
    predicates are both closed vocabularies, so `photographer.status = active` translates into a
    projection filter on Photographers, intersected with what the user can read. The picker can mark
    or filter "choices that keep your access" *before* the user picks.
- **After a choice, it's the same exact check.** "Is there any completion of the remaining fields that
  grants access?" (satisfiability). If not, say why, in terms of the choice:
  - "this Photographer isn't active"
  - or, if that would disclose too much, "this choice won't let you see the result"
- **Creating the Photographer in the same request:** both items are proposed, so the analysis runs
  jointly.
  - The Photographer's values are free too.
  - The Photographer's own pipeline separately decides the user's access to it.
  - It's one atomic create, checked together.
- **Several paths mean several alternatives.** Present the fewest changes first (minimal change).
- **Disclosure is the main policy question.** A suggestion must be stated only in terms of facts the
  user may read. A condition on a field the user can't see becomes the generic warning. This connects
  to the open disclosure question above.
- **Harder but still within the vocabulary:**
  - conditions that reach through the target's own links (deeper traversal filters)
  - aggregates over the target's links
- **Suggested phasing:**
  1. the forward commit check
  2. the "any completion?" check, with a generic warning
  3. compiled access conditions, driving picker filters and specific suggestions

### 35.1 Worked example: Cover create with an embargoed Product (user, 2026-11-28)

**Setup (user):**

- Cover → Product, 1–1.
- Marker decisions on Cover:
  - **Global Read** if the Product isn't embargoed.
  - If it's embargoed, the Product's `owner` decides: TRADE → **Trade Embargoed**, EDUCATION →
    **Education Embargoed**.
  - Any other owner → no marker.

**Presence conditions** (all over the linked Product, none over the Cover's own values):

| Marker | Present when |
|---|---|
| Global Read | `product.isEmbargoed()` = false |
| Trade Embargoed | `isEmbargoed()` ∧ `product.owner` = TRADE |
| Education Embargoed | `isEmbargoed()` ∧ `product.owner` = EDUCATION |

- The creator's access to the Cover depends entirely on the Product chosen.
- **Gap:** embargoed with another owner → no markers → visible to admins only. Analysis would flag it.

**User's question:** the user has `item-type:create` on Cover. The Cover → Product link has a required
link property `active`, and no marker grants the user write on it. What then?

**Proposed:**

- **First decide what write permission means at create.** Today a create effectively ignores
  property-level grants (§35). Proposed rule: **at create, each value the creator supplies must be one
  they could write right after the create,** judged under the outcome markers.
  - One evaluation of the proposed item, with no circularity to resolve.
  - It's predictable: "you may set now what you could set a moment later".
  - The intake setting on the create grant relaxes it, as it relaxes read.
- **Under that rule, the example is statically impossible.** `active` is required, and no marker
  anywhere grants this user write on it. So no Cover create by this user can ever succeed, whatever
  Product they choose.
- **It's detectable before the user starts:**
  - **For the user:** the Create action is disabled with a reason ("creating a Cover requires `active`
    on its Product link, which you can't set"), not offered and then refused.
  - **For admins:** a misconfiguration, "group G has create on Cover but can never complete one". It
    belongs in policy analysis and in the impact analysis of the changes that cause it (making
    `active` required, removing a grant).
- **The usual legitimate escape: a default.** If `active` is required with a default value, the
  system supplies it and the creator writes nothing, so no write grant is needed. The user can change
  it later only if granted.
- **Link property write grants come from markers on *both* endpoint items** (corrected 2026-11-28, from
  code: `PropertyValidator.checkCanWriteLinkProperties` requires the grant under each endpoint's
  markers). So the proposed item's outcome markers, together with the target's current markers, decide
  `active`, in the same check.

**Open:**

- Adopting the "writable right after create" rule (vs today's "create ignores property grants").
- Whether required properties may have defaults (and whether a default counts as the creator writing
  it).

### 35.2 Creates designed in advance (user, 2026-11-28)

**User (2026-11-28):**

- This is already getting rather difficult to reason about.
- The user can't shake the feeling that create scenarios are something admins need to be able to
  design in advance.

**Proposed: agreed in direction; this revises my earlier "constructors aren't a permission
mechanism" (§35).** The difficulty comes from open-ended creates: any values, any targets, judged against
policy at run time. Designing creates in advance shrinks that space, and moves the reasoning to
design time, where admins have impact analysis, and away from the moment a user is filling in a form.

- **A create scenario declares:**
  - **Who may use it:** the grant attaches here.
  - **What the user supplies**, and what's fixed or defaulted.
  - **Which link targets may be chosen:** a filter on each picker. They may also create the target in
    the same scenario.
  - **The intended outcome:**
    - the creator keeps read (and write)
    - or **intake**: the creator gives up access, stated to the user up front
- **The system verifies the design against the pipeline** (the backward analysis, run once on the
  design):
  - "This scenario can't guarantee its outcome when `product.owner` is neither TRADE nor EDUCATION."
  - "Required `active` isn't supplied, defaulted, or writable by this scenario's users."

  The admin fixes the design by narrowing a picker, pinning a value or adding a default, until it
  verifies.
- **Users get a simple experience:** choose a scenario, fill in its fields, and get the outcome it
  promised. Nothing is refused for reasons they can't see. The forward check at commit stays as the
  safety net (time, concurrent changes).
- **Different from the system the user disliked:** users never choose security. Markers still come only
  from decisions. A scenario states intent, and the system checks that intent against policy.
- **It's a schema consumer.** In the class model it's a constructor (a method with parameters, §20.0).
  It goes through contracts, and impact analysis re-verifies scenarios when the schema, the decisions
  or the grants change ("this change breaks scenario 'Add cover'").

**Open:**

- Does `item-type:create` remain the outer gate, with scenario grants inside it, or do scenario grants
  replace it?
- Is there an implicit default scenario per type (generated from the create schema, then verified), so
  simple types need no admin work, or must every create be designed?
- Do open-ended creates (no scenario) remain possible, for admins only, or for anyone with the type
  grant?

**User (2026-11-28): what's most valuable.**

1. Making item creates **conceptually manageable for admins.**
2. Making creates **gated from the user's perspective.** It's less "choose a scenario" than keeping the
   user informed of what they need to do to execute the create.

This goes beyond creates. (This refines §35.2: the "scenario" framing is secondary to admin
manageability and to informing users.)

### 35.3 Per-item control of link edits: Collection and Photograph (user, 2026-11-28)

**The example (user):**

- A Photograph links to one or more Collections.
- Some Collections are publicly readable.
- Only certain users may modify the Photograph–Collection links on *this specific* Collection.
- How can that be expressed?

**From code, how links are authorized today:**

- **Creating or deleting a link needs the perspective's create or delete grant on *both* ends,** each
  under that end's item markers (`MutationRequestProcessor.processLinkCreate`/`processLinkDelete`). A
  user with rights only on the Photograph side can't attach a Photograph to a Collection.
- **Writing a link property needs the link-property write grant under *both* endpoints' markers.**

**Proposed: it's expressible today, through markers on the Collection.**

- **Public read:** a decision sets e.g. **Public** on Collections with `visibility` = public. Its
  grants give everyone `item` read and `perspective` read on `photographs`.
- **"Only certain users on this Collection":**
  - A decision sets a marker from a Collection property, e.g. `curatedBy` = Team A → **Curated: Team A**.
  - That marker's grant gives group Team A `perspective` create and delete on `Collection.photographs`.
  - Because link writes need both ends, nobody else can add or remove this Collection's photographs,
    even with full rights on the Photographs.
- **"This specific Collection" is therefore a property value plus a decision.** It's per team, and it
  scales because the set of teams is finite.
- **Where it stops working: arbitrary individuals per Collection** ("Alice and Bob on this one, Carol on
  that one"). It would need either:
  - one marker per Collection (an explosion of markers and grants), or
  - a new kind of grant relative to the principal ("users or groups named in this item's `editors`").

  Decisions are principal-independent today; that's what keeps markers cacheable and analyzable.
- **The user-facing side (point 2 above):** the item descriptor already knows the user lacks
  `perspective` create on this Collection. The UI can say why and who can ("only Team A curators can
  change this collection's photographs") instead of failing on save. The same applies from the
  Photograph side: the Collection picker can mark Collections the user can't add to.

**Open:**

- Is "certain users" a team (a group, so expressible today) or arbitrary individuals per item (a new
  principal-relative grant)?
- How much of "who can" the UI may disclose.

## 36. Should writes be authorized the way reads are? (user, 2026-11-28)

**User (2026-11-28):**

- Today read and write concerns are both handled through markers.
- Markers are in the registry specifically for *read* performance: they allow fast marker-ID filtering
  at projection time.
- Are markers the best way to express write concerns? They're already problematic for creates, and
  may be inhibiting writes more generally.

**Proposed: reads and writes have different natures, and stored markers fit only reads.**

| | Reads | Writes |
|---|---|---|
| Volume | bulk: collections, filtering thousands of items | one item (or a few) per request |
| When it's decided | ahead of time, so it must be precomputed and stored | at the moment of the request, so it can be evaluated then |
| What it judges | the item's current state | a change: current state → proposed state (a create has no current state) |
| Depends on who's asking | must not, or caching and filtering break | often wants to ("I'm one of this Collection's editors") |
| Cost tolerance | tight (live projection performance) | generous (a single evaluation per request) |

- **Marker-based writes judge the pre-change state.** That's exactly why creates break: there are no
  markers yet. It's also why "who may edit this Collection" can't name individuals: markers mustn't
  depend on the principal.
- **Writes evaluated at request time, over the proposed state, would remove both limits:**
  - **Creates become ordinary writes** with an empty "before". The create check of §35 is simply the
    write rule.
  - **Rules may refer to the principal** ("principal ∈ `editors`", "principal = creator"). Nothing is
    cached, so nothing breaks.
  - **Rules may judge the change itself** ("may set `status` to published only if …").

**Proposed form: keep the concepts, change when they're evaluated.** Rather than a second policy
system:

- **Read markers:** as today. Stored in the registry, principal-independent, evaluated on state change.
- **Write markers:**
  - The same pipeline vocabulary and the same grants model.
  - Evaluated per request, over the proposed state, with the principal available.
  - Never stored.
- **Admins still think "decisions produce markers; grants attach to markers".** The difference is
  stated on the marker: *stored, for reading* vs *evaluated, for writing*.
- **Probably: writing requires reading.** A write grant applies only to items the user can read, and
  policy analysis flags write-without-read combinations.
- **The grant areas that would move** are the write-ish ones in `Permission`:
  - `property`/`linkProperty` write
  - `perspective` create and delete
  - `item` delete
  - `transition` and `start`
  - the type-level create

  Read stays: `item` read, `property`/`linkProperty` read, `perspective` read.
- **Still analyzable:** it's the same closed vocabulary, so the update descriptor, create guidance and
  backward analysis all work. They become simpler, because the rules see the proposed state directly.
- **Costs:**
  - **Bulk writes** (bulk edits, migrations) evaluate per item. That's acceptable, since migrations are
    admin-only and batched.
  - **Admins must understand two evaluation modes.**
  - **"Why can't I edit this?"** needs the rule trace, not just the item's stored markers.

**Open:**

- Write markers (same concept, evaluated per request) vs a distinct "write rule" concept.
- How state machines' transition guards relate. They are already request-time write gates, and might
  absorb part of this.
- Whether write-requires-read is a rule or a default.

**Agreed (user, 2026-11-28): writing requires reading.**

**User (2026-11-28): consequence.**

- Writing has a greater consequence than reading.
- A read-permission mistake at worst shows a user information they shouldn't have seen.
- A write mistake can establish a "false truth", or at least affect every read from then on.
- Reads don't change the system. Writes do.

**Proposed notes:**

- **They're different kinds of harm.**
  - A read mistake is *disclosure*. It can be severe (an embargo leak), and it can't be undone, but it
    doesn't spread.
  - A write mistake is *integrity*. It compounds through decisions, markers, other items' access and
    every later read. The ledger makes it recoverable (it can be reverted), but it doesn't stay put.
- **Writes change markers, so writes change who can read.** Un-embargoing one Product moves every
  linked Cover to Global Read. The create problem (§35) is one case of the general rule: any write can
  change access, the writer's own included.
- **Consequence preview for writes:** the request-time evaluation (§36) can report a write's access
  consequences as well as permit it:
  - "This edit will make 3,000 Covers readable by everyone."
  - "You'll lose access to this item."

  It's the same machinery as the create check, at the scale of one write.
- **Consequence can shape policy:**
  - High-consequence writes can be gated more strictly than ordinary ones, e.g. through a state
    machine transition, or request and approval (as bulk migration already is).
  - The read side stays simple and fast.

**Open:** where the line between an ordinary and a high-consequence write is drawn, and by whom: admins
per property or perspective, or derived from the consequence preview (e.g. "affects more than N other
items' access").

**Agreed (user, 2026-11-28): access markers stay exactly as they are for reads.** The user sees them as
the best possible solution for:

- item filtering going into the register
- property filtering on the way back out

The mechanism isn't to be adjusted. The open questions are about create and update only. The user will
come back to §35–§36 later.

**User (2026-11-28): markers as categories.**

- Markers, as currently defined, could as easily be thought of as categories. Marker selection is a
  form of categorization.
- Grants simply specify the access a user has to items, based on those categories.

**Proposed: that framing explains where markers fit writes and where they don't.**

- **A category is about the item, never about who's asking.** That's exactly what makes markers right
  for reads: they're principal-independent, stored and filterable.
- **Write questions come in three kinds, and only one is categorical:**

  | Kind | Example | Fits categories? |
  |---|---|---|
  | **Category:** "items like this" | embargoed Covers are read-only except for Legal | yes |
  | **Relationship:** "you, with respect to this item" | this Collection's editors; the creator | no: it depends on the principal |
  | **Change:** "this transition of values" | `status` → published only with approval | no: it's about the change, not the state |

- **Creates are mostly categorical after all.** "What category *will* this item be?" is categorization
  of the proposed state, which is the commit-time check (§35). §36's "write markers" may then not be a
  new concept at all: they're the same categories, applied to the proposed state.
- **The other two kinds are what markers can't express:**
  - Relationship questions need principal-relative rules.
  - Change questions are what state machines' transitions and guards already are.
- **Suggestion:** keep markers purely as categories, for reads and for category-based writes. Add
  something for relationship-based writes only when a real case needs it (e.g. §35.3's individual
  editors). Let state machines own change-based writes.

**Open:**

- Whether relationship-based write rules are needed now, or only once a concrete case demands it.
- Whether "change" writes belong entirely to state machines, or need a lighter form for single
  properties.

**User (2026-11-28): the create question, in terms of categories.**

- Given a set of properties, links, link properties and so on, *how would this hypothetical new item be
  categorized*?
- The create isn't allowed until that question can be answered, at the very least.

**Proposed: this gives a simple, staged gate, simpler than backward analysis.**

- **The inputs to categorization are known statically.** A pipeline's reads (its contexts and
  predicates) name exactly which properties, links, link properties and linked items' terms it uses.
  For Cover: the Product link, and through it `isEmbargoed()` and `owner`.
- **"Can be answered" means every one of those inputs is settled.** Each is either supplied, or left
  absent. Absence is a definite value (§26.x three-valued), so on a complete submission the question is
  always answerable. The gate matters most *while the form is being filled in*.
- **The staged gate:**
  1. **May you try?** `item-type:create`.
  2. **Can it be categorized?** Every categorization input is settled. The form knows which fields those
     are, and says so ("choose a Product: it decides who can see this Cover").
  3. **Is the outcome acceptable?** The resulting categories grant the creator read (writing requires
     reading), or the create grant allows intake.
- **The user is informed, not left to guess.** Before gate 2 passes, the form shows what still decides
  the outcome. After it passes, it shows the consequence ("you'll be able to see and edit this", or
  "you won't be able to see this after saving"). Whether category names themselves are shown is the
  disclosure question.
- **Backward analysis becomes an optional enhancement** (picker filters, suggestions), not a
  prerequisite.

**Open:** whether gate 2 requires categorization inputs to be *supplied*, or allows "left empty" to count
as settled. That matters for optional properties that decisions read.

**User (2026-11-28): the first missing piece.**

- The Cover is hypothetical, so there's no Product link yet. Finding a Product somewhere doesn't by
  itself establish a link.
- The decision pipeline doesn't know what traversing the link means. That's part of the contract
  implementation, to which the pipeline isn't privy, by design.

**Proposed:**

- **The hypothetical item is the whole proposal, not just the item.** The create request already
  carries a graph: the new item, its new links (with link properties), and perhaps new targets, all
  atomic (mutation requests already resolve refs between new elements). The proposed links are part of
  what's categorized. Until the user adds one, "the Product link" is simply absent.
- **The pipeline stays ignorant; the system resolves the contract.** Categorizing the hypothetical
  Cover means:
  - **The pipeline** asks `ICover.product().target().isEmbargoed()`, as always.
  - **Cover's latest implementation** (creates target the latest) resolves `product()` against the
    *proposed* links, not stored ones.
  - **The Product's implementation**, pinned to that Product's own version, answers `isEmbargoed()`
    from its stored data.

  Encapsulation holds. Only the system combines the two, as it does on every evaluation.
- **This corrects §36's "a pipeline's reads name exactly which fields it uses".** They name contract
  terms. Mapping terms to inputs (here, "the Product link") composes the decision's terms with the
  implementations of the latest version. That's a system-level analysis. The pipeline never learns
  it, and the form gets it from the system.
- **So "can it be categorized?" means:** every contract term the pipeline reads can be evaluated
  against the proposal, using the latest implementations. For a relationship term, that means the
  proposal contains the link, or deliberately has none.

**Open:** if an implementation maps one relationship term to several link types (allowed, with caution),
which proposed links count, and does any one of them settle the term?

**User (2026-11-28): the asymmetry.**

- `cover.product()` has a getter but no setter.
- That creates a risk: what the getter depends on, which is what the pipeline needs, may not be
  properly set.

**Proposed: the contract should close the loop. Whatever a decision reads must be establishable
through the contract.**

- **The gap today:** the pipeline reads through the contract (`product()`), but the create writes the
  *shape* (a link on a perspective). Nothing guarantees that what the user sets is what the accessor
  reads. Only the implementation knows that they meet.
- **Pair accessors with methods where needed,** e.g. `ICover.setProduct(IProduct)`.
  - The implementation maps the method to creating the link on the right perspective, and the accessor
    to reading it.
  - Forms already prompt for method parameters (§20.0), so the create form is driven by the contract.
- **Not every accessor needs its own setter.** The requirement is coverage: the inputs of every term
  a decision reads must be produced by some method, directly or transitively.
  - `isEmbargoed()` reads `status` (or the deprecated `embargoed`), which `setStatus(...)` produces.
  - `product()` reads the Cover → Product link, which `setProduct(...)` produces.
- **Verified statically, at changeset time.** Implementations use a controlled vocabulary, so the
  system can check that every input of each decision-read accessor is the output of some method. A
  gap is reported:
  - "Cover's decision reads `product()`, but no method sets it."
  - "`active` is read but only settable by the system."
- **This also defines gate 2 precisely.** The categorization inputs are the parameters of the methods
  that produce what decisions read. The form asks for those.
- **Interaction with earlier agreements:**
  - "Link mutators change link properties only" (§20.0) applies to `ILink` mutators. A relationship
    method on the *source* type (`setProduct`) creates or replaces the link itself. That's a new kind of
    method, needing the user's agreement.
  - Method authorization still belongs to whoever uses the method (§20.0). Here, the create.

**Open:**

- Relationship methods on the source type (establish or replace links): agreed?
- The coverage rule: required for every decision-read term, or only checked as a warning?

## 37. From the ground up: how a system gets set up (user, 2026-11-29)

**Approach (user):** come at creates and writes from another angle, through concrete examples of how
admins and users would set the system up in the first place.

**User, the natural first steps:**

1. **An inventory of types:** Products, Covers, See Inside PDFs, Barcodes, Contributors, Expressions,
   Works, etc.
2. **The properties each should have.**
3. **How those things can be linked.**

**Proposed notes:**

- **These steps are pure shape.** Nothing about access, behavior or contracts is needed yet, and
  nothing needs versioning (everything is at its first version).
- **Contracts appear later, when the first consumer does:** a decision, a state machine or a form
  method. So a contract is built for a consumer, not up front. This is consistent with "link interfaces
  are created only when a consumer needs them".

**User (2026-11-29):** admins would next think things through in **CRUD terms, literally in that order**,
starting with the most commonly used types. Here that's **Product**: everything else revolves around
Products.

**Proposed notes:**

- **Hub first also follows create dependencies.** Covers, Barcodes and See Inside PDFs link to Products,
  so their creates need Products to exist, or to be created alongside. Product's own create is the most
  self-contained.
- **"C" for Product, concretely:**
  - who creates Products (people, or an upstream feed or integration)
  - what's required
  - what decides a new Product's categories
  - who can see and edit it afterwards

**User (2026-11-29):**

- Question 1 would be "who can create a Product, and what properties do they need to provide?"
- Create scenarios will be the first ones admins talk about, because the other operations can't be
  discussed until items exist.
- The user's own mistake: deferring create and focusing on R, U and D. That isn't how real users would
  think.

**Proposed notes:**

- **The R/U/D work isn't wasted.** It's what a create has to land into: categories, access and
  conformance. But create is where an admin's model of a type *starts*. It should be a first-class
  thing admins configure per type, not a side effect of `item-type:create` plus the schema's usages.
- **The question bundles *who* with *what*.** "Who can create, and what must they provide?" suggests the
  answer may differ by audience. For example, editorial staff supply one set of values and an upstream
  feed another. Whether that's real for Products would shape everything after it.

**Agreed principle (user, 2026-11-29): the access model must be a common frame of reference.**

- Admins configure the system with users who understand the day-to-day access needs: who works with
  what data.
  - **Admins** are the SMEs in system configuration. They "translate" requirements into configuration.
  - **Users** are the SMEs in real-world access control needs.
- **That, more than anything, drives the need for a conceptual model of access control that both can
  understand and reason about.** It must be intuitive enough for a non-admin, because it's the common
  frame of reference in those conversations.

**Proposed: an acceptance test for the model.**

- **Any configuration must read back as plain sentences a user would recognize and could correct:**

  > Editorial staff can create Products. They must provide a title, an ISBN and an owner.
  > A new Product is categorized by its owner and embargo. Editorial staff can then see and edit it.
  > Covers follow their Product: everyone can see Covers of non-embargoed Products …

- **If a requirement can't be stated that way, or the configuration can't be read back that way, the
  model is too complex for its purpose.** This applies to every proposal in §35–§36.
- **Vocabulary:** "categories" (§36) may be the user-facing word for markers. Users talk about kinds of
  items, not markers.
- **The read-back is also a product feature:** a per-type "policy statement" view, generated from the
  configuration, that admins and users review together.

### 37.1 Example: who creates Products (user, 2026-11-29; a real-world case)

**Admin:** "Who can create Products?"

**Users:**

- A group of **product data stewards**. They create dummy Products in pre-production, while it's being
  decided whether to publish the product at all.
- Once the decision is made to move forward, they fill in the ISBN and mark the Product active.
- The stewards work with nothing *but* Products, and never touch other items.

**Proposed translation:**

| Requirement | Configuration |
|---|---|
| a group that creates Products | group **Product Data Stewards**; create on Product |
| dummy Products in pre-production | a Product state machine starting in **Pre-production** |
| ISBN not needed until moving forward | ISBN is *not* required on create; it's required by the **Activate** transition (a method parameter: `activate(isbn)`) |
| "mark it as active" | the Activate transition: Pre-production → **Active**, granted to stewards |
| stewards only touch Products | their grants are on Product categories only |

**Read back:**

> Product data stewards can create Products. A new Product starts in Pre-production and needs only
> [title, …]. Stewards activate a Product once it's approved to publish. Activating requires an ISBN.

**Proposed observations:**

- **"Required" depends on the lifecycle stage.** ISBN is required to *activate*, not to *create*. That's
  a change-based write (§36), owned by the state machine, not a property usage. Property usages alone
  couldn't say it.
- **The lifecycle stage is a natural category.** Pre-production and Active would likely decide who can
  see a Product (e.g. pre-production visible only to stewards and decision-makers).
- **The create check passes trivially here.** A steward creates a Product, it's categorized as
  Pre-production, and that category grants stewards read and write. Nothing surprising happens.

**Questions an admin would ask next:**

1. Who can see pre-production Products? Only stewards, or also the people deciding?
2. Who *decides* to move forward? Stewards carry it out, but is the decision theirs, or someone
   else's?
3. What's the minimum a dummy Product needs?
4. Can a dummy be abandoned (deleted), and by whom?
5. Can Covers and other items link to a pre-production Product?

**User (2026-11-29): a term, the "authoring cohort".** A group of people characterized by their need and
ability to create Products. (§37.1's remaining questions are pinned for now.)

**Proposed reading:**

- **An authoring cohort is defined relative to a type:** "the authoring cohort for Product". It answers
  the admin's first question ("who can create Products?") directly, in users' terms.
- **It can carry the "what":** what this cohort provides on create. Several cohorts for one type could
  then differ (e.g. stewards vs an upstream feed), which answers the earlier who-and-what question.

**Open:**

- Is a cohort the same thing as a group, or a role that one or more groups (or users) play for a type?
- Can one cohort author several types, and can one type have several cohorts?

**User (2026-11-29), the example continues:** a user chimes in: "But wait, what about digital Products?
That's a different group of people."

**Proposed: this answers one open question and raises the important one.**

- **One type can have several authoring cohorts.** Print Product stewards and digital Product stewards
  both author Products.
- **So a cohort is scoped by type *and* by kind.** Digital stewards author *digital* Products. Two
  ways to express "kind":
  - **A category of the same type.** Product has e.g. `format`. The digital cohort's create pins
    `format` = digital, and the resulting category (Digital Product) grants that cohort read and write.
    The print cohort's create pins print, likewise.
  - **A subtype.** `DigitalProduct` extends Product (type inheritance exists), and each cohort authors
    its own type.
- **The usual dividing line:**
  - If digital Products have substantially different properties or lifecycle (file formats,
    distribution rights, no print ISBN), use a subtype.
  - If they're mostly the same with a different audience, use a category of one type.

  It's for the users to say.
- **The cohort now plainly carries "what":** at least the pinned values that put a new item in the
  cohort's kind. This is the create scenario idea (§35.2) arrived at from the users' side, and it
  reads back naturally:

  > Digital product stewards can create digital Products. Print product stewards can create print
  > Products.

**Questions an admin would ask:**

1. Do digital Products differ in what's stored, or only in who handles them?
2. Does either group ever touch the other's Products (read, edit)?
3. Is the lifecycle the same (pre-production → active, the ISBN at activation)?
4. Are there Products that are both print and digital, or is each one or the other?

**User (2026-11-29), focusing on the cohort concept:**

- The users first said there was one cohort, then realized there were two.
- **In common:** both create Products.
- **The difference:** aspects of the Products they create. E.g. print stewards always set medium to
  PRINT, and digital stewards to DIGITAL.
- **Most important: the whole conversation is specifically about Product create.** Nobody is talking
  about read access, updates or deletes yet.
- **Agreed principle:** the system design should facilitate that conversation, letting people focus
  on what they're talking about without involving things that are out of scope for it.

**Proposed: create is configured on its own, and cross-scope consistency is checked later rather than
demanded up front.**

- **An authoring cohort, as a create-only configuration:**
  - **who:** groups or users
  - **the type**
  - **pinned values:** medium = PRINT
  - **what they must provide**

  Nothing in it mentions categories, markers or grants. It extends today's `item-type:create`, which is
  already a direct grant, not marker-based. So it fits the existing design.
- **Cross-scope questions are deferred, not ignored.** "Will a print steward be able to see what they
  create?" belongs to the read conversation. When read rules exist, the system checks the two against
  each other (§35's outcome check) and reports any mismatch *then*:
  - "Print stewards create Products they can't see."

  Until read rules exist, there's nothing to check, and nothing gets in the way of the create
  conversation.
- **The read-back stays scoped too:**

  > Product create: print stewards create Products with medium PRINT and must provide [title, …];
  > digital stewards create Products with medium DIGITAL and must provide [title, …].

- **This is a general design principle (proposed): each CRUD conversation has its own configuration
  surface.** Interactions between surfaces show up as consistency findings, never as prerequisites.

### 37.2 Example: who creates Covers (user, 2026-11-29)

- **Admin:** "Who can create Covers?"
- **Users:** "That depends."
- **On what (user):** almost certainly **owner and embargo**, virtually guaranteed. Covers are the most
  public-facing data, second in importance only to Products.

**Proposed: Cover cohorts are conditioned on the Product the Cover is for.**

- **A new shape of cohort.** Product cohorts pinned values on the item being created. Cover cohorts set
  conditions on the *link target*, phrased over Product's contract (`owner()`, `isEmbargoed()`):

  | Cohort (illustrative) | May create Covers for Products where |
  |---|---|
  | Trade art department | owner = TRADE ∧ not embargoed |
  | Education art department | owner = EDUCATION ∧ not embargoed |
  | (embargo handling: to be asked) | embargoed |

- **The read-back is still create-only:**

  > Trade's art department creates Covers for Trade Products that aren't embargoed.

- **Mechanically, it's simpler than §35 feared.**
  - The cohort's condition *is* the filter on the Product picker: a projection predicate in the same
    closed vocabulary. Nothing needs to be inverted, because the admin stated the condition directly.
  - The form starts from the Product ("choose the Product this Cover is for"), and offers only Products
    the user's cohort covers.
  - The create establishes the link, and the condition is rechecked on the proposal at commit.
- **Contracts stay intact.** The cohort reads `IProduct` terms, not Product's shape, so a Product shape
  change (`embargoed` → `status`) doesn't touch Cover cohorts.
- **Cross-scope, for later:**
  - The same inputs (owner, embargo) will almost certainly drive Cover *read* categories too. They
    stay separate surfaces, and consistency is checked when both exist.
  - Writing requires reading: a cohort member must be able to read the Products their condition admits.

**Questions an admin would ask:**

1. Who creates Covers for *embargoed* Products: the owner's department (with clearance), or a separate
   group?
2. Can Covers be created for pre-production Products?
3. Is a Cover always for exactly one Product (1–1, as assumed in §35.1)?

**User (2026-11-29): keep internal concepts out of it** (contracts, etc.).

- Users answer "it depends". The admins laugh and say "OK, can you give me some examples?"
- **People don't think in rules; they think in concrete examples.** Admins extrapolate the general
  rules. They're the translators.

**Proposed: let examples be first-class in configuration, as tests of the rules.**

- **Capture the users' examples as stated,** e.g.:
  - "Jane in Trade's art department makes the cover for *Spring Novel* (a Trade title, not embargoed):
    yes."
  - "Jane can't make the cover for an Education title: no."
- **Admins write rules; the system checks the rules against the examples.** It shows which examples
  pass and which don't. A failing example is either a rule to fix, or an example the users need to
  revisit.
- **It keeps the conversation in users' terms.** The examples are the shared artifact, and the rules
  are the admins' translation of them. Users validate by reading examples, not rules.
- There's a precedent in the system: the marker pipeline editor already has test pickers for checking
  a pipeline against items.

**Open:** whether examples are stored with the configuration (as living tests re-run on every change)
or used only during the conversation.

**Users (2026-11-29), on Covers:** "The only people we can think of who ever add Covers to the system
are the manufacturing groups for the different business units."

- Trade has a manufacturing group, as do Education, Clubs, and so on.
- They receive commissioned artwork, take part in art and editorial approval, and are ultimately
  responsible for adding *approved* Covers to the system.

**Proposed translation:**

- **One cohort pattern, instantiated per business unit:**

  > Covers are added by the manufacturing group of the Product's business unit.

  That's one statement, rather than one cohort per unit.
- **It needs an association between a business unit and its groups:** owner TRADE ↔ Trade
  Manufacturing, and so on. That's a mapping from a value (the Product's owner) to a group. It would be
  reusable wherever "the X group for this business unit" comes up again, which seems likely.
- **Embargo didn't come up.** That suggests embargo may matter for who can *see* Covers, not for who
  adds them. The admin should confirm.
- **Examples to capture:**
  - Trade Manufacturing adds the Cover for a Trade title: yes.
  - Trade Manufacturing adds the Cover for an Education title: no.
  - Education Manufacturing adds the Cover for an embargoed Education title: ? (to confirm)

**Questions an admin would ask:**

1. Does embargo change who adds a Cover?
2. Does the approval happen in the system, or outside it, so that only the approved result is added?
3. Is a business unit always one manufacturing group, or can it be several?

**User (2026-11-29):** it's a pattern, but simply a pattern of cohorts: these are the **Cover authoring
cohorts**. The split isn't into two, as for Product, but into 5, 6 or 10, before embargo is even
considered.

**Proposed: agreed; keep explicit cohorts.**

- **One concept, used the same way for every type.** Each Cover authoring cohort is a group, plus a
  condition on the Product the Cover is for (owner = TRADE, …). That's the same concept as the Product
  cohorts.
- **Each cohort maps one-to-one onto a users' example and a sentence:**

  > Trade Manufacturing adds Covers for Trade Products.

- **My value-to-group mapping is set aside for now,** in favor of explicit cohorts. It's an
  optimization that adds a concept. If the repetition ever hurts, it can come back, as a way of
  generating cohorts, not a replacement for them.
- **The repetition (5–10, perhaps doubled by embargo) is a UI concern:**
  - a table view of a type's cohorts (group | conditions | pinned values | must provide)
  - duplicating a cohort to make the next one

**Admin (2026-11-29):** "Should someone in Education Manufacturing be able to set the cover for a
Product owned by Trade?"

**Users:** "Absolutely not. Nor should Trade Manufacturing be setting the cover for an Education
Product."

**User:** that tells us a lot about where the restrictions truly lie, or how users truly think about
data governance.

**Proposed observations:**

- **Governance follows ownership.** The boundary is the business unit that owns the Product, and the
  Cover inherits its governance from its Product. Owner is very likely the governance dimension in the
  other conversations too (read, update, delete). That's noted for later, not configured now.
- **The users' own words: "set the cover *for a Product*".** They don't think of creating a Cover as
  a standalone item. They think of giving a Product its cover.
  - A Cover has no meaning apart from its Product.
  - So the natural form is "Add cover" from the Product, with the Product already chosen. Picking from a
    list of Products is secondary.
  - It's the users' version of the earlier getter/setter point: the action is "set this Product's
    cover".
- **Negative examples are as valuable as positive ones.** They're the ones that reveal the boundary.
  Both get captured:
  - Education Manufacturing sets the cover for a Trade Product: **no**.
  - Trade Manufacturing sets the cover for an Education Product: **no**.

**Agreed (user, 2026-11-29):**

- **Governance is as much about what people can't do as what they can.**
- **People naturally think of one thing in terms of its relationship to another thing.** This
  validates how important links are in a system like this.

**Proposed consequence:** cohorts conditioned on a related item ("Covers for Trade Products") are a
central case, not an edge case. The configuration surface should make "for a [related item] where …" as
easy to state as a condition on the item itself.

**User (2026-11-29), food for thought: implied permissions.**

- If the Education Cover Authors cohort can *only* create and link Covers to Education Products, they
  must be able to *view* Education Products.
- A discrepancy is something the system can and should flag immediately, as an invalid configuration,
  long before anyone tries to put it into effect.

**Proposed: cohorts produce implied requirements, which are tracked from the moment they exist.** This
refines the earlier "consistency is checked once both surfaces exist".

- **Each cohort implies obligations on other surfaces,** e.g. "Education Cover Authors must be able to
  read Education Products".
- **Before read rules exist,** the obligation is listed as *outstanding*: not yet an error, but visible.
- **Once read rules exist,** an unmet obligation is an *invalid configuration*. It's reported in the
  changeset's impact analysis and blocks apply (or warns, depending on whether this is strict).
- **The obligations also form the agenda** for the next conversation ("read: these must hold").

### 37.3 Example: embargo and Covers (user, 2026-11-29)

**Admin:** "You mentioned embargo. How does that change things?"

**Users:**

- "Embargo is much more restrictive. Even the manufacturing groups shouldn't be able to set the covers
  for embargoed Products."
- "They have to send those covers to the group admins. Only the group admins can set embargoed covers,
  and only the group admins can ever see them."

**Proposed translation (create only):**

| Cohort | Sets covers for Products where |
|---|---|
| Trade Manufacturing | owner = TRADE, not embargoed |
| Trade Group Admins | owner = TRADE, embargoed |
| Education Manufacturing | owner = EDUCATION, not embargoed |
| Education Group Admins | owner = EDUCATION, embargoed |
| … per business unit | … |

> Trade Manufacturing sets covers for Trade Products that aren't embargoed. For embargoed Trade
> Products, only Trade's group admins set covers.

- **"Only the group admins can ever see them" is a read requirement.** It's recorded for the read
  conversation, not configured here. It also adds implied obligations:
  - Group admins must read embargoed Products of their unit.
  - Manufacturing must *not* read embargoed Covers. That's a negative obligation, checkable the same
    way.
- **"Send those covers to the group admins"** is a hand-off outside the system (files), as described.
- **Examples:**
  - Education Manufacturing sets the cover for an embargoed Education Product: **no**.
  - Education Group Admins set it: **yes**.
  - Trade Group Admins set it: **no** (governance by owner still holds).

**Questions an admin would ask:**

1. Are "group admins" per business unit (Trade's, Education's), as assumed?
2. Can group admins also set covers for *non*-embargoed Products?
3. Does the hand-off ever happen in the system? E.g. manufacturing uploads, and a group admin
   approves.
4. Parked for update and read: what happens to an existing Cover when its Product becomes embargoed, or
   the embargo lifts?

**User (2026-11-29), on per-business-unit group admins:**

- In an ideal, rational world, yes. But the world is neither ideal nor rational, which is partly why
  the user has been saying "cohort" and not "group".
- **To a real user, "group" means organizational structure:** literally the department you work in.
- **What the user calls a "cohort", a real user would most likely call a "role".**

**Proposed: this answers the open question. A cohort is not a group; it's a role.**

- **A role is defined by what its members do,** e.g. "sets covers for embargoed Education Products".
- **Membership is assigned separately,** to individual users and/or whole groups, and needn't follow
  the org chart:
  - One person may hold the embargo role for Trade *and* Clubs.
  - Education's embargoed covers may be handled by someone outside Education.
  - A unit may have no one in a role at all (an obligation finding: "nobody can set covers for
    embargoed Clubs Products").
- **Groups stay what they are:** organizational structure, and a convenient way to assign many people
  to a role at once.
- **Examples are easier to state in role terms:** "whoever handles Clubs embargoes sets the cover:
  yes".

**Open:**

- Does a role stay specific to one operation ("authoring"), or does it carry across conversations,
  e.g. the same "Education embargo handler" role later governing read and update?
- How roles relate to today's grants, which are assigned to users and groups.

**User (2026-11-29):**

- One role could conceivably relate to several usage scenarios, but the user would be cautious about
  allowing it. It risks muddied conversations.
- **There are endless ways to express the same restrictions and allowances,** on the same items, for
  the same people.
- **So this isn't a code or architecture question. It's about concept and language:** how access is
  *expressed* to actual people, not how it's enforced under the hood.

**Proposed: separate expression from enforcement.**

- **Expression** is what admins and users discuss and review:
  - roles, each scoped to one scenario (e.g. "Cover authoring, embargoed Education")
  - the sentences they read back as
  - the examples that test them
- **Enforcement** is how it's carried out: markers, grants, evaluation. Expression *compiles* to
  enforcement. Many expressions may compile to the same enforcement, and that's fine. The system's job
  is to keep the *expression* consistent and scenario-scoped.
- **One role per scenario by default.** Reuse comes through *membership*, not through roles spanning
  scenarios. A person may hold many roles: "Cover author for Education" and, later, "Education Product
  reader". Each conversation stays clean, and people still get the combined access.
- **This also places the earlier enforcement questions** (§35–§36: stored markers vs per-request
  evaluation, write markers) under the hood, as choices about how expression compiles. They aren't
  part of what users see.

**Open:** whether a role spanning scenarios is disallowed outright, or allowed but discouraged
(consistent with "offer options and guardrails, don't police").

**User (2026-11-29):** some roles are far less restrictive. The business may not need to restrict who
creates a Contributor at all. Maybe anyone can. Then a single generic **Contributor creator** role,
held by everyone, is enough.

**Proposed notes:**

- **The same concept covers both extremes, with no special "open" mode:** a role with no conditions,
  whose membership is everyone (a built-in "all users" group).

  > Anyone can create Contributors.

- **The converse is a finding:** a type with no authoring role means only admins can create it.
  Impact analysis should report it ("nobody can create Barcodes"), since it's usually an oversight.
- **Obligations still apply,** but are minimal here. With no conditions on related items, nothing
  else needs to be readable.

**User (2026-11-29): roles may constrain the *values* they can set.** If Product has `medium`, the Print
Product Manager role can *only* set it to PRINT, and the digital role only to DIGITAL. Otherwise there's
no meaningful distinction between the roles.

**Proposed:**

- **Generalize "pinned values" to allowed values.** A role may restrict a property to a subset of its
  values. A single allowed value is the pinned case: the form prefills it and the user doesn't choose.
  Several allowed values give the user a choice among them.
- **A role is then uniformly:** who, plus conditions on the item's own values, plus conditions on
  related items, plus what must be provided. Value constraints and related-item conditions are the same
  kind of thing, and read back the same way:

  > Print Product Managers create Products whose medium is PRINT.

- **A subtlety for people who hold several roles: a create is authorized by *one* role, and must
  satisfy all of that role's conditions.** Allowed values aren't combined property by property across
  roles.
  - **Example:** role A allows medium PRINT with owner TRADE. Role B allows medium DIGITAL with owner
    EDUCATION. Combining them would also permit PRINT with EDUCATION, which neither role allows.
  - **The form:** the user (or the form, when it can tell) creates *as* one role. Or the form simply
    checks that the proposed item satisfies at least one of the user's roles completely.

**Agreed (user, 2026-11-29):**

- A create is authorized by one role, and must satisfy all of that role's conditions.
- Allowed values aren't combined across roles.

Next (user): what this means for links, which is what started the user thinking about all of this.

### 37.4 Links in role terms: Cover → Product (user, 2026-11-29)

**Setup (user):**

- The goal: let a role (e.g. Trade Cover Author) create Covers.
- Cover → Product is 1–1 on the Cover side, so a Cover can't be created without being linked to a
  Product in the same request. The Product side is 0..1.
- The user has been looking at this mechanically, not functionally.

**User:** under today's permissions, this would need grants for:

- item create on Cover
- link create
- probably property write for any required link properties

**Confirmed from code, and worse than that:**

| Needed | Today's check | For a new Cover |
|---|---|---|
| create the Cover | `item-type:create` (direct grant) | OK |
| Cover's own properties | not checked on create (`processItemCreate` checks only the type grant and required properties) | OK, but ungoverned |
| link, Cover side | perspective create on `Cover.product`, under the **Cover's** markers | **always fails** for non-admins: a new item isn't in the register, so it has no markers |
| link, Product side | perspective create on `Product.covers`, under the Product's markers | OK if granted |
| required link property | link-property write under **both** endpoints' markers | **always fails** for non-admins, for the same reason |

- **As far as the code reads, a non-admin can't create a Cover at all today.** The required link can
  never be authorized on the new Cover's side.
- **This is the marker-based write problem (§36) in its sharpest form:** a grant judged on markers that
  don't exist yet.
- **In role terms, three or four mechanical grants express one functional statement:**

  > Trade Cover Authors set covers for Trade Products.

  The role should *imply* the link create and the link property writes the scenario needs. They
  shouldn't be granted separately.

**Agreed principle (user, 2026-11-29): express intent, and let the system work out the mechanics.**

- The mechanical grants are the consequence of "mechanical thinking".
- From every perspective (admin overhead, user conversations, configuration consistency checks), the
  natural way is to let admins and users talk about and specify *intent*, and let the system work out
  conflicts and ambiguities.
- If the intent is that the Trade Cover Authors role can create Covers for Trade Products, *let them
  say exactly that*. To do it, the user must be allowed to:
  1. create the Cover
  2. populate at least its required properties
  3. create the link between the Cover and the Product
  4. populate at least the required properties on that link

**Proposed consequences:**

- **The system derives the mechanics from the role and the schema.** Admins never grant link create
  or link-property write for this scenario.
- **Derived permissions are scoped to the act, not standing grants.** "May create the Cover → Product
  link" holds *while authoring a Cover under this role*. It isn't a general "may link Covers to
  Products". Re-linking an existing Cover would be its own scenario (update), with its own roles.
- **Schema changes flow through automatically.** If Cover gains a required property, the role's
  implied permissions include it with no grant maintenance. Impact analysis reports the change in
  intent terms ("Trade Cover Authors will now need to provide `colorspace`").
- **Obligations are derived the same way:** Trade Cover Authors must be able to read Trade Products.
- **Enforcement then has a clear job.** It checks a create against the *role* (its conditions,
  allowed values, and what the schema requires), not against markers on items that don't yet exist.
  That removes the §37.4 failures by construction.

**Open:** optional properties at create. Does a role implicitly allow every optional property of the
Cover and the link, subject to allowed values, or only those the role lists?

**Agreed (user, 2026-11-29): no need to prohibit optional properties at create, for now.** A role
implicitly allows every optional property of the item and its links, subject to the role's allowed
values.

- **Proposed:** deprecated properties stay excluded (they can't be set on create, §20.0). A role can
  still narrow an optional property through allowed values, and later a role setting could exclude
  one if a real case arises.

**Agreed principle (user, 2026-11-29): permission is a layer on top of the data model's constraints.**
Required properties, link cardinality and the like are the lowest-level constraints, and can't be
violated for any reason, ever.

**Proposed consequences:**

- **Roles only narrow, never widen.**
  - A role's allowed values must be a subset of the property's valid values.
  - A role can't make a required property optional, or relax a cardinality.
  - A role that tries to is an invalid configuration, flagged at definition time.
- **Admins included.** Admin status bypasses *permission*, never the data model.
- **Consistent with conformance:** "never violated" means against the definition that applies. Creates
  are held to the latest. Lenient edits in place are held to the item's own revision (§20.0), so data
  valid when it was set isn't treated as a violation.
- **Order of evaluation:** the data model first, then permission. A request that breaks the model fails
  for that reason, whoever sends it.

**Agreed (user, 2026-11-29): several items in one request, each with its own role, by design.**

- A role granting Photograph create lets the user create a Photograph. A role granting Photographer
  create lets them create a Photographer. With both roles, they can do both at once.
- They're different roles, defined separately and discussed separately.

**Proposed consequences:**

- **Each item is checked against one of the user's roles for its type** (one role per item, §37.3).
  The request is atomic: if any item fails, nothing is created.
- **Related-item conditions see the proposal.** If the Photograph role requires "for a Photographer
  where …", a Photographer created in the same request is judged on its proposed values.
- **The link between them is implied by the role whose scenario includes it.** That's usually the side
  with the required link (Photograph → Photographer). No separate link permission is needed.

**Agreed (user, 2026-11-29): authoring roles replace `item-type:create`.** It never really made sense
(§35–§37.4).

**Proposed consequences:**

- **The first gate becomes "do you hold any authoring role for this type?"** That decides whether
  Create appears at all. Your roles then shape the form: allowed values, related-item pickers, and what
  must be provided.
- **Translating existing configuration** (if needed): each `item-type:create` grant could become an
  unconditioned authoring role ("X creator") held by the same users or groups.
  - **User (2026-11-29):** that assumes the grant mechanism stays as it is, which isn't guaranteed.
  - **Open:** whether grants remain the enforcement mechanism under roles, or change. DB resets are
    fine, so migrating existing grants isn't a constraint either way.
- **`item-type:read` is untouched.** It belongs to the read conversation.

**Agreed (user, 2026-11-29): non-human creators are ordinary principals.** An external feed or
integration operates as a defined principal, a "system user", subject to the same concepts and
restrictions as a human.

**Proposed consequences:**

- **Feeds hold roles like anyone else.** Typically a role of their own ("Product feed"), with its own
  allowed values and requirements, and discussed in the same conversation:

  > The upstream feed creates Products with medium PRINT and must provide an ISBN.

- **Only the delivery differs, not the model:**
  - no form
  - refusals and guidance come back through the API, in the same terms (which role, which condition,
    what's missing)
- **The data model floor applies equally** (§37.4).

**Parked (user, 2026-11-29):** what happens after create (which state machines start, initial states,
lifecycle requirements such as ISBN at activation). State machines need their own conversation.

**User (2026-11-29), defaults:**

- Required properties can't have a default at the item-type level.
- A pre-filled value for the user's convenience would be appreciated. It's just a pre-fill: the user can
  change it before submission.

**Proposed consequences:**

- **A pre-fill is the user's value once they submit it.** It counts as the creator writing it, and
  is checked like any other value. Nothing is system-assigned.
- **Pinned vs pre-filled:**
  - **Pinned** (one allowed value): the user can't change it.
  - **Pre-filled:** a suggestion the user can change.

  A pre-fill must lie within the role's allowed values.
- **Defined on the role** (proposed), since different roles may suggest different values, e.g. the
  Trade feed vs Trade stewards. Possibly with a type-level suggestion as a fallback.
- **§35.1's "escape through a default" is withdrawn, and isn't needed.** Under intent-based roles, the
  role implies write on every required property and link property its scenario needs, `active`
  included.

**Agreed (user, 2026-11-29): pre-fills live on the role,** the only reasonable place. There's no type-level fallback.

**User (2026-11-29), roles and schema change:** roles must evolve along with the schema. They're part of
the same consistency check that grants are today, to the extent that a schema change intersects with
roles that use the things that changed.

**Proposed: how each change intersects a role.**

| Schema change | Effect on roles that use it |
|---|---|
| property added, required or required on create | the role's "must provide" grows automatically; reported in intent terms |
| property deprecated | a role pinning, constraining or pre-filling it is **invalid** (deprecated can't be set on create); fixed in the same changeset |
| property removed | the role is **broken** until updated in the same changeset (as with contract consumers) |
| controlled list value removed / constraint tightened | allowed values and pre-fills outside the new valid set are invalid. If a role's *only* allowed value goes, the role can't be used. |
| related type's shape changes | none, if the role's related-item conditions are phrased over the related type's terms (internally, the contract) |
| perspective removed or retargeted | related-item conditions using it are broken; fixed in the same changeset |

- **Roles are current-only,** like marker decisions. A role describes how items are created *now*, and
  creates always target the latest.
- **Roles live in changesets and sandboxes** with everything else. Their history is for audit.
- **Impact analysis reports role effects in intent terms,** e.g. "Print stewards will now need to
  provide `format`".

**User (2026-11-29): a significant risk, possibly a fundamental incompatibility, in roles transcending
versions.**

- Marker decisions can transcend versions because of contracts, *and* because they only read data to
  arrive at their outcomes.
- Roles are different. They often involve reads, but also writes.
- The risk: contracts would have to expand greatly in scope, to handle "write changes" as well as "read
  changes". At some point that raises the question of what benefit contracts really give.

**Proposed: agreed that contracts shouldn't expand to writes. Roles don't need them to, because a role
splits the same way encapsulation does.**

- **What a role writes is its own type's shape, always at the latest.** Creates always target the latest
  definition, so a Cover authoring role only ever writes the latest Cover: properties, its own Product
  link, and link properties.
  - It never has to work across Cover's versions, so it can name Cover's properties and perspectives
    directly, with no contract.
  - It's *bound* to the latest version of its type, and updated in the same changeset when that
    changes (the table above).
- **What a role reads is other types,** through their contracts, as decisions do: "for a Product where
  the owner is TRADE". That part does transcend the Product's versions, and it's purely reading.
- **This matches what contracts are for.** Contracts protect *outsiders* from a type's shape. A Cover
  authoring role is an *insider* to Cover: part of Cover's own configuration, like its implementations.
  It's an outsider only to Product, and there it only reads.
- **Correction to the table above:** "roles are current-only, like marker decisions" was the wrong
  comparison.
  - Decisions are version-independent consumers.
  - Roles are bound to their type's latest version, and version-independent only in their reads of
    other types.
- **This withdraws the getter/setter coverage proposal** (relationship methods such as `setProduct`,
  §36). The role writes Cover's perspective directly, as an insider, so no write methods are needed for
  creates.
  - It also bears on "forms prompt for method parameters" (§20.0). For creates, forms prompt for the
    latest shape's properties and links, as the role allows. Whether methods are needed anywhere is
    worth revisiting.
- **For the update conversation:** an update role meets items at older revisions. Under "one item, one
  revision", removal and usages, older items mostly only *lack* things, so a latest-bound role probably
  still works. To be confirmed there.

**Agreed (user, 2026-11-29), summary of roles and versions:**

- **Writes:** a role writes using the latest structural and relational definitions of its *own* item
  type (the type being created): its properties, its perspectives and their link properties.
- **Reads:** a role reads related items through their types' concept-level contracts.
- **At the boundary:** a new link exists from both ends. It's also held to the latest relational
  definition of the far side's perspective (`Product.covers`), as part of the data-model floor, not
  the role. A Product that already has its cover (0..1) refuses a second one, whatever the role allows.

**Deferred (user, 2026-11-29): examples as living tests.** A nice-to-have for the future. There are
bigger things to tackle in the short term.

**Create topics: status.**

- **Agreed:**
  - authoring roles (one per scenario)
  - allowed values and pinned values
  - pre-fills on the role
  - intent over mechanics
  - the data-model floor
  - multi-item creates, one role each
  - roles replace `item-type:create`
  - system users as principals
  - roles and versions
- **Parked:**
  - intake (for the read conversation)
  - state machines after create (their own conversation)
- **Deferred:** examples as living tests.
- **Open:**
  - whether the grant mechanism stays under roles
  - whether roles spanning scenarios are disallowed or discouraged
  - whether methods are needed at all

## 38. Read (user, 2026-11-29)

We continue in CRUD order.

**Already known:**

- **Enforcement stays as it is (agreed, §36):** access markers for item filtering into the register and
  property filtering out of it.
- **The question is expression.** How do "who can see what" conversations translate into categories
  (markers) and grants, in the same role and intent terms as create?

**The agenda, carried over from create:**

- **Obligations from authoring roles:**
  - Product stewards (print and digital) must read the Products they create.
  - Each business unit's manufacturing role must read that unit's non-embargoed Products.
  - Each unit's embargo role must read that unit's embargoed Products.
- **Users' statement:** "only the group admins can ever see embargoed Covers". Manufacturing must
  *not* read them (a negative obligation).
- **Intake:** submitters who deliberately don't keep access.

**Background (user, 2026-11-29):**

- At the user's prior company, data was split between a product master data management system and a
  digital asset management system. A subset of product data was replicated from the former into the
  latter.
- In the asset system, users would have said "anyone can see any product and all it contains". In the
  master data system, they'd answer very differently.
- **Reference point chosen: the master data perspective.** "Anyone can see Products, but *what* they
  can see about a Product … that depends."

**Proposed reading:**

- **Item-level read: everyone** (an unconditioned read role held by all users).
- **Property-level read: that depends,** which is the property filtering on the way out that markers
  already handle.
- **The key question for the users:** does what you can see depend only on *who you are*, or also on
  *which Product* (its owner, embargo, stage)?
  - **Only who you are:** a role sees a set of properties on every Product. It isn't really
    categorical.
  - **Also which Product:** categories are needed, e.g. "Finance sees pricing, except on embargoed
    Products".

**Users (2026-11-29): both which Products people see, and which properties.**

- **Pre-production Products:** only the people working through the decision to go forward see them at
  all. They're not relevant to the organization as a whole, and nobody should be trying to do anything
  with them yet.
- **"Official" Products:** not everyone sees the same information. There may be Trade-specific fields
  only Trade sees, Clubs-specific fields only Clubs sees, and so on.

**Proposed translation:**

| Statement | Read role | Depends on |
|---|---|---|
| deciders see pre-production Products | **Pre-production reviewers** read Products in pre-production | the Product's stage |
| everyone sees official Products | **All users** read Products that are active | the Product's stage |
| only Trade sees Trade fields | **Trade** reads the *Trade fields* on Products | (to confirm, below) |
| only Clubs sees Clubs fields | **Clubs** reads the *Clubs fields* on Products | (to confirm) |

- **"Trade-specific fields" maps naturally onto property groups,** which already exist. A read role
  can name a group ("the Trade fields") instead of listing properties, which is how users talk anyway.
- **The lifecycle stage is a read category,** so read leans on the state machine conversation (parked).
  For now, "pre-production" and "active" are taken as given.
- **The obligations check already has something to say:**
  - **Stewards** must read the pre-production Products they create. Are stewards among the reviewers?
    If not, that's flagged.
  - **Manufacturing** can read only active Products, but their create roles admit any Product of their
    unit. So the finding is: "Trade Manufacturing can't set covers for pre-production Trade Products,
    because they can't see them." That fits "nobody should do anything with them yet". The admin either
    narrows the create role to active Products (to make it explicit) or accepts the finding.

**Questions an admin would ask:**

1. Who exactly are the pre-production reviewers: the stewards, others, or both?
2. Do Trade fields appear only on Trade-owned Products, or on any Product (e.g. a Trade Product also
   sold through Clubs, carrying Clubs fields)? This decides whether "Trade sees Trade fields" depends
   on the Product's owner or on nothing at all.
3. Does embargo also hide fields, or only Covers?

**User (2026-11-29):**

- Reads are almost certainly the most nuanced of the four CRUD scenarios.
- There's no imaginable world in which markers don't continue to play a critical role here.
- The question, again, is how best to govern and express them, so that they're as intuitive and
  "reasonable" as possible.

**Proposed: name categories explicitly, and let read roles refer to them.**

- **Today's configuration takes three hops:** a decision produces a marker, a grant attaches a
  permission to that marker for a group, and property-level grants are areas on the marker. Users
  think in one: "who sees which Products, and what about them".
- **Two candidate expressions:**
  - **(a) Derived categories.** Read roles state conditions directly ("Pre-production reviewers read
    Products in pre-production"), and the system generates markers, decisions and grants. It's simplest
    to state, but hides the categories, and complex decisions (Covers follow their Product) don't fit a
    simple condition.
  - **(b) Named categories (recommended).** Admins and users name categories, which are the things
    users already talk about: *Pre-production*, *Active*, *Embargoed Trade*. Each is defined by a
    decision (the existing pipeline: "how a Product gets this category"). Read roles then refer to
    categories:

    > Pre-production reviewers see Pre-production Products.
    > Everyone sees Active Products.
    > Trade sees the Trade fields of Active Products.

    Each step is intuitive on its own, and categories are markers under their user-facing name (§36).
- **A read role, under (b):**
  - **who:** users or groups
  - **which items:** one or more categories of a type
  - **what parts:** everything, or named property groups, properties and perspectives
- **Reads are additive, with no deny rules.** You see something if *any* of your read roles shows it.
  - Negative statements ("only group admins can ever see embargoed Covers") are *checks*, not rules: an
    obligation that no other role reads that category. They're flagged when violated.
  - This keeps "why can I see this?" answerable by pointing at one role, and avoids rule-precedence
    puzzles.
- **Under the hood, nothing changes:** categories are markers, and read roles compile to today's grant
  areas (`item` read, `property`/`linkProperty` read, `perspective` read).

**Open:**

- (a) vs (b).
- Whether a read role may name a category of a *related* item ("Covers of Active Products") directly,
  or only the item's own categories, with Cover's decision deriving its categories from its Product.

**Agreed (user, 2026-11-29):**

- "Category" is conceptual and "marker" is mechanical.
- Marker decisions never rely on other markers. Markers don't know about each other (§20.0: "markers
  are not a channel between items").

**User (2026-11-29), posited:** although markers don't know about each other, categories, *maybe*, could.

- Conversations take place around categories. Users talk about an "embargoed Cover" almost always. To
  them, the Cover *is* embargoed.
- The system sees it differently: the *Product* is embargoed, and a Cover is linked to it. The system
  wouldn't say the Cover *is* embargoed.
- That's the "impedance mismatch" between the system's perspective and the user's.

**Proposed: let categories be defined in terms of other categories, conceptually, and compile that away
mechanically.**

- **The definition, in users' terms:**

  > An *Embargoed Cover* is a Cover whose Product is *Embargoed*.

  The admin defines it exactly that way. The mismatch is resolved in the vocabulary, not by pretending
  the data is different.
- **Compilation keeps the mechanical rule intact.** The system never has a marker read a marker.
  Instead, a reference to another category is replaced by that category's *definition*, evaluated over
  the related item's data. The Cover's decision re-derives "embargoed" from the Product's data.
- **The connection to contracts:** a category that other types refer to is, in effect, a published
  boolean term of its type. "Product is Embargoed" *is* `IProduct.isEmbargoed()`. That's why it can be
  evaluated across the boundary, and across Product's versions, without reading Product's shape. Users
  never see this. To them it's just "the Product is embargoed".
- **Change flows through.** If the definition of *Embargoed* (Product) changes, every category defined
  in terms of it recompiles, and impact analysis reports it in category terms ("*Embargoed Cover*
  changes for 1,200 Covers").
- **Freshness is existing machinery:** a Cover's markers are re-evaluated when its Product's relevant
  data changes (the pipeline's watch derivation).
- **The read-back closes the gap:**

  > Only group admins see Embargoed Covers.

  This is the users' own sentence, now literally a configuration statement.

**Open:**

- **Categories of the same type defined over each other** ("*Restricted* = *Embargoed* or
  *Pre-production*"): allowed, and compiled the same way?
- **Cycles:** a category can't be defined, directly or indirectly, in terms of itself. That's
  detectable at definition time.

**User (2026-11-29):**

- It's likely more about vocabulary, and vocabulary matters a lot, even for admins. Markers may be used
  behind the scenes, but admins too may think about all this more naturally in terms of categories.
- **Admins work with and design "category decisions".** These may depend on:
  - aspects of the item being categorized
  - the categories of related items
  - or both

**Proposed: agreed. "Category decision" becomes the admin-facing term,** and "marker decision" is the
mechanical one.

**An observation worth testing:** the user's two inputs are *the item's own data* and *related items'
categories*, not related items' data.

- **If cross-type inputs are limited to categories,** a type's categories become the *only* surface
  other types' decisions see. In effect, they're the type's contract for decisions.
  - "Product owner = TRADE" would be the category *Trade Product*.
  - "Product is embargoed" would be *Embargoed*.
- **What that buys:**
  - Cross-type reads are always in users' vocabulary.
  - Accessor contracts may not be needed for decisions at all.
  - Product's categories are the one thing to keep stable when Product's shape changes, and Product's
    own category decisions are insiders (they read Product's shape directly, at each version).
- **Roles fit the same way:** "Trade Cover Authors set covers for *Trade Products*".
- **The cost:** every cross-type distinction someone needs has to be named as a category on the
  related type, even one that's never used for access itself, e.g. "Product has a cover price above
  $50". Whether that's a burden, or a healthy discipline, is the question.

**Open:**

- Are related-item inputs limited to categories, or may category decisions also read related items'
  data?
- If limited: do categories then replace accessor contracts for decisions (and roles), leaving
  contracts for anything else?

**User (2026-11-29), clarification:**

- When one item's category depends on another's, what's really meant is *the data from which that
  other item's category is derived*.
- **Example:**
  - Product has an *Embargoed* category, drawn from its own `embargoed` property.
  - It has a second category from its owner: *Trade Product*, *Education Product*, etc.
  - Cover defines its own categories, some derived conceptually from Product's:
    *Embargoed* + *Trade Product* = *Trade Embargoed Cover*.
- **That's how it's expressed to admins and users.** Under the hood, Covers have their categories set
  (at least partly) from Product data, which the system handles.

**Proposed: so the expression is categories, and the compilation is data.** This is the model proposed
above, made precise.

- **In expression,** cross-type inputs are always the related type's *categories*. Nobody reaches into a
  Product's data from a Cover's definition. That settles the first open question above for
  expression: categories only.
- **In compilation,** the system substitutes each referenced category's definition, i.e. the Product
  data it's derived from.
- **A consequence: a type's category decisions do the job accessor contracts were doing for
  decisions.**
  - *Embargoed* (Product) is defined by Product's own category decision, an insider that reads Product's
    shape.
  - When the shape changes (`embargoed` → `status`), only Product's decision changes ("`status`
    includes embargoed, or the deprecated `embargoed` is true"). *Trade Embargoed Cover* is untouched.
  - That's exactly the encapsulation the contracts were introduced for (§26.y), now expressed in
    users' vocabulary.
- **Open:** if categories cover every cross-type read by decisions and roles, are accessor contracts
  still needed anywhere, e.g. for state machine guards, or for non-categorical cross-type reads in
  projections (which contracts were already excluded from)?

**User (2026-11-29): decouple expression from mechanism.**

- Not sure that's how things would *really* work. Category decisions are still the marker decisions
  and contracts we have. What changes is the vocabulary.
- **Split one concept into two conversations:**
  1. how a Product gets its categories
  2. how a Cover "reacts" to the presence of a Product category
- Users can then say "a Cover gets the *Trade Embargoed Cover* category when its Product has the *Trade*
  category and the *Embargoed* category", without talking *at all* about how the Product got those
  categories. That's a separate conversation, not required in order to talk about Covers.
- It's another kind of conceptual encapsulation.

**Proposed response:**

- **Agreed, and my "category decisions replace accessor contracts" (above) is withdrawn.** The
  mechanism stays: marker decisions plus contracts. Only the expression changes.
- **It mirrors contracts one level up.**
  - A type's categories are its *conceptual* interface, for conversations.
  - Its contract is its *mechanical* interface, for evaluation.
  - In both, a consumer depends on what the other type publishes, never on how the other type arrives
    at it.
- **It follows the scoping principle (§37).** Each conversation has its own surface: "how Products are
  categorized" and "how Covers react to Product categories" are discussed and reviewed separately.
- **The one risk is drift between the two levels.**
  - The Cover reacts to "the Product is *Embargoed*", but mechanically that's evaluated through a
    contract term (`isEmbargoed()`).
  - If Product's *Embargoed* category decision and `isEmbargoed()` are defined separately, they can
    disagree. The Cover would then react to something that isn't really the Product's category.
- **Recommendation: one source of truth.** A category that other types react to has its contract term
  derived from the category's definition, not written separately. At the least, the consistency check
  verifies that the two agree.
  - Then "reacting to a Product category" is exact: the Cover sees precisely what the Product
    conversation decided.
  - A change to how Products get *Embargoed* flows to Covers automatically. Impact analysis reports it
    in category terms.
- **Read-back across the two conversations:**

  > Products: a Product is *Embargoed* when … (Product conversation)
  > Covers: a Cover is *Trade Embargoed Cover* when its Product is *Trade* and *Embargoed* (Cover
  > conversation)

**User (2026-11-29):**

- Is there a meaningful difference between how a category is *defined* and how it's *applied*?
- Maybe the drift concern points at a lack of real distinction between the contract(s) and the
  decision(s).

**Proposed: yes, there's a real distinction. The drift risk only arises when the two are blurred.**

- **Definition:** what it *means* to be *Embargoed*. It's a predicate over the type's own data,
  written per version, by the type: "`status` includes embargoed, or the deprecated `embargoed` is
  true". That's a boolean contract term with its implementations, an insider concern.
- **Application:** *which items get* the category, and what follows from that. "Products that are
  *Embargoed* carry the *Embargoed* marker." "A Cover whose Product is *Trade* and *Embargoed* carries
  *Trade Embargoed Cover*." That's the decision: current-only policy, phrased over definitions, never
  over raw data of another type. This was already agreed (§20.0: "marker decisions are current-only
  policy over contracts").
- **Drift happens only if a definition is stated twice:** once in a decision's predicates over raw
  data, and again in a contract implementation. The fix is the rule **define once, apply anywhere**:
  - A category is *defined* only as a term of its type.
  - Every decision, including the type's own, *applies* it by reference.
- **The two can exist independently:**
  - **A definition with no application:** *Trade Product* may never be stored as a marker on Products
    (no Product read role uses it), yet Covers react to it. Nothing needs to be applied for it to be
    referenced.
  - **An application with no definition** is impossible.
- **For users and admins, the split is the two conversations:**
  - *what makes a Product Embargoed* (definition)
  - *who sees Embargoed Products, and how Covers react* (application)
- **Terms vs categories:** every category definition is a boolean term, but not every term is a
  category (e.g. non-boolean accessors). "Category" is the name for a definition that conversations and
  applications refer to.

**User (2026-11-29), pushing further:**

- The user understands the needs that drive contracts, but isn't sure even admins would appreciate the
  role contracts play in the larger scope.
- There's not always a huge difference between admins and users. Talking about "contracts" or
  "interfaces" may be conceptual overkill.
- If we talk about items in terms of their categories instead, doesn't that unify these concerns into a
  more comprehensive whole? Maybe the answer is no.

**Proposed: largely yes, in expression. Categories can be the only cross-type concept admins and
users see. Contracts become purely internal.**

**What categories cover:**

| Cross-type need | As a category |
|---|---|
| decisions reacting to a related item | "a Cover whose Product is *Embargoed*" |
| roles conditioned on a related item | "Covers for *Trade Products*" |
| a value that selects among outcomes (owner → N Cover categories) | one rule per related category (*Trade*, *Education*, …), matching the preference for explicit cohorts (§37.2) |
| thresholds and aggregates ("price above $50", "more than 10 photos") | a named category on the related type (*Premium Product*, *Large Collection*) |

- **What admins do with the shape-change problem in category terms:** they edit a definition ("a
  Product is *Embargoed* when `status` includes embargoed, or the deprecated `embargoed` is true").
  That's the per-version implementation, expressed naturally, and Covers are untouched. It's the same
  encapsulation, with no "interface" vocabulary.
- **Contracts remain under the hood:**
  - Each category definition compiles to a boolean term with per-version implementations.
  - Decisions are evaluated through them.
  - Nobody configures a contract directly.
- **What's given up:** non-boolean cross-type reads. Every cross-type distinction must be bucketed
  into a named category. That fits the users' way of talking ("Trade Products", "embargoed covers"),
  and threshold categories are cheap to define.
- **Already reduced:**
  - methods for creates (withdrawn: roles write their own type's shape)
  - contracts in projections (excluded)
- **Where a non-categorical need might still appear:** state machine guards and actions. That's to be
  tested in the state machine conversation.

**Open:**

- Adopt "categories are the only cross-type concept in expression; contracts are internal"?
- Does any real case need a non-boolean cross-type read?

**User (2026-11-29):** not sure; maybe that's going too far. Perhaps leave **categories as "things
that are applied"**, and leave **"how data is read" to the contracts**.

**Proposed: that works, and it lines up with "define once, apply anywhere".**

- **Definitions live in contracts** (terms: `isEmbargoed()`, `owner()`). **Applications are
  categories** (decisions that attach markers).
- **Both Product's and Cover's decisions reference the same term:**
  - *Embargoed* (Product): Products where `isEmbargoed()`.
  - *Trade Embargoed Cover*: Covers whose Product `isEmbargoed()` and has owner TRADE.
  - No definition is stated twice, so nothing drifts.
- **Markers still never read markers.** A Cover reacts to the Product's *data, as read through its
  terms*, never to the Product's applied categories.
- **Vocabulary for admins (suggested):** present terms as *facts a type provides* ("a Product can tell
  you whether it's embargoed, and who owns it"). Avoid "contract" or "interface". The user-facing
  sentence stays natural: "a Cover is *Trade Embargoed Cover* when its Product is embargoed and owned by
  Trade".
- **The cost compared with the categories-only alternative:** the Cover conversation names Product
  *facts* (embargoed, owner) rather than Product *categories*. Users mostly talk that way anyway.

**Open (kept, not rejected):** categories as the only cross-type concept in expression (above), versus
categories as applications plus terms ("facts") for reading. The user currently leans toward the
latter.

## 39. Three kinds of role (user, 2026-11-29)

**User:** overall there are really three kinds of role: (1) **creator** roles, (2) **viewer** roles,
(3) **editor** roles, where editing includes both item edit and item delete.

**Proposed: agree. Each one answers a different question about a different subject:**

| Role | Question | Subject | Conditions are on |
|---|---|---|---|
| Creator | "may this new item exist?" | a hypothetical item (the whole proposal, incl. links) | proposed values (allowed/pinned values, related items, must-provide) |
| Viewer | "what may I see?" | existing items | categories (which items) + parts (which properties/perspectives) |
| Editor | "what may I change?" | existing items | categories (which items) + parts + allowed values for what is written |

- **Editor sits between the other two.** Like a viewer, it scopes existing items by category (the item
  exists, so categories are available). Like a creator, it constrains the proposed values.
- **Relationships between them (proposed, mostly following earlier agreements):**
  - ~~**Editor requires viewer**~~ (superseded below: editor *implies* read).
  - **Creator doesn't imply editor.** Creating an item doesn't grant editing it afterwards. Where a
    creator would lose sight or control of what they just made, the consistency check says so (the
    "intentional, not a nasty surprise" point from §35).
  - **Per-item link control** (§35.3, Collection/Photograph) is an editor role on Collection covering
    its photographs perspective, scoped by category.
- **Delete inside editor (proposed refinement):** keep it in the editor role, but as an explicit,
  separately stated capability, never implied by "may edit". Delete has the larger consequence: it's
  irreversible from the user's side and reaches the far side of every link.

**Open (for the update conversation):**

- **An edit that changes the item's own categorization** (e.g. owner Trade → Education). Must the
  resulting item still be within the editor role's scope, the way a create must land inside the
  creator role? Or is it a hand-off?
- **Delete as its own role kind** vs a capability of editor (user's position: inside editor).

**User (2026-11-30):** an editor role doesn't *require* a viewer role as such. Editing a property or
link does imply reading it, and under the hood the grant has to work that way, but admins shouldn't be
forced to create a duplicate reader role for every writer role.

**Agreed direction / proposed details:**

- **An editor role implies read of what it edits** (same items, same parts). The system derives it; no
  separate viewer role is needed. Writing requires reading still holds, mechanically.
- **Effective read = viewer roles ∪ the scopes of editor roles.** So any "who can see X?" answer, and
  any explanation, must include editors ("sees this field via *Trade Product Editor*").
- **Only the edited scope is implied.** Reading *related* items an editor needs (e.g. a Cover editor
  seeing the Products it may link to) isn't implied; that stays an obligation, as in §37.3.
- ~~**Open:** does a creator role similarly imply read of what it just created?~~ Answered below.

**User (2026-11-30):** the creator role is different. Editors work on items that *already exist*.
The right to create a new Cover doesn't, in and of itself, mean the user should see existing Covers.
Admins likely *intend* that, but the most the system should do is **warn admins in the UI** when a read
permission is missing.

**Agreed:**

- **Creator roles imply no read.** Implied read belongs to editor roles because they act on existing
  items; a creator role acts on a hypothetical one.
- **Missing read is an admin-facing warning,** not an automatic grant and not a block. It includes the
  case where creators couldn't see the item they just made, or parts of it they supplied (§35).

## 40. Update (user, 2026-11-30)

### 40.1 Edits that move an item out of the editor's scope

**User:** it may well be a **hand-off**. A user can make a change after which they can't see the item.
Strong precedent: **product ownership**. A Product wrongly marked Clubs should have been Trade. A Clubs
user (who can't see Trade Products) edits the owner to Trade. It becomes visible to Trade users and no
longer to that Clubs user.

**Agreed:** hand-offs are allowed; the edited item need not stay inside the editor's scope.

**Proposed:**

- **What limits a hand-off is the editor role's allowed values** (40.2). If Clubs editors may set owner
  only to CLUBS, they can't hand off; if any owner is allowed, they can. Admins control hand-offs
  without a separate concept.
- **Tell the user before saving** ("after this change you won't be able to see this Product"). This
  is the user-side twin of the admin warning in §39. It informs, it doesn't block.

### 40.2 Allowed values on edit

**User:** optional allowed values on editor roles would be appreciated by admins.

**Agreed:** editor roles may carry allowed values, optionally, as creator roles do.

### 40.3 Link edits: which side authorizes? (clarification requested)

**Restated question (proposed):** a link belongs to two items. When a link is added or removed,
whose editor role authorizes it: the side being edited, the far side, or both? (Today's code: link
create needs grants under **both** endpoints' markers.)

- **Collection/Photograph:** adding a Photograph to a Collection changes Collection.photographs *and*
  Photograph.collections. If only that Collection's curators should control membership, a Photograph
  editor must not be able to do it from the Photograph's side.
- **Cardinality is not part of the question:** the far side's limits (e.g. Product → Cover 0..1) are
  data-model constraints, enforced whoever acts.

**Proposed:** a link edit is an edit of **one perspective** on one item, authorized by an editor role
covering that perspective. The far item needs only **read** (you must see what you link to). Admins
choose which perspectives are editable at all. If both perspectives are editable by different roles,
either one suffices.

**Open:** whether that's right, or whether some links need consent from both sides.

**User (2026-11-30), example: Contributor ↔ Product** (Products 0..n to Contributors). A *Contributor
Editor* role should be able to remove a Contributor–Product link. Three options:

1. **Both sides:** specific permission on the Contributor side AND the Product side. The user considers
   this **not feasible**: grants on that link across who-knows-how-many markers on both types.
2. **Contributor side only:** easier to manage.
3. **Either side:** the user thinks this is the best *user experience* and most natural to users.

**Proposed: either side (3), made safe by two things already in the role model:**

- ~~**Each side decides whether its link list is editable at all.**~~ Corrected below: there is no
  separate switch.
- **Conditions on related items** (as in creator roles, §37): a Contributor Editor role may add or remove
  links only to Products matching conditions ("only Trade Products"). This covers most of what option 1
  was trying to protect, without far-side grants.
- **You can't touch what you can't see:** the far item must be readable (§36), so a link to a Product
  the user can't see is invisible to them and can't be removed by them.

**Open:** whether any relationship really needs both-side consent (option 1) despite the cost.

**User (2026-11-30):** if admins can "make one side non-editable", doesn't that imply editability from
the other side would have had to be granted in the first place?

**Agreed (correction of my wording):** yes. Nothing is editable unless some editor role grants it; there
is no per-side switch. "Either side" means: **a link add/remove is allowed when the user holds an editor
role, on either end's type, that covers that link list (with its conditions).** A side "isn't
editable" simply because no role on that type includes it.

- Contributor-side-only (option 2) is then just the case where only Contributor roles include the
  link list. No extra concept.
- **Optional guardrail (proposed, not needed now):** a relationship could be declared "governed from
  Product", and the consistency check would warn if a Contributor role includes it. A warning, not a
  block.

### 40.4 Delete (user, 2026-11-30)

**Agreed:**

- **Far-side minimums block a delete.** Deleting a Product whose Cover requires exactly one Product
  (1..1) is refused. The user resolves it **in the same transaction**: delete the Cover too, or relink
  it to a different Product. No cascade. (Consistent with multi-item requests: each item acts under its
  own role, §37.4.)
- **Don't offer delete when it's known not to work.** If an item can't be deleted by this user (e.g.
  blocked by items they can't see), the edit view simply doesn't offer "delete".
- **Delete = a final ledger entry** ("item deleted": not created, not updated), with timestamp and
  principal; the item is then removed from the register.

**Proposed details:**

- **"Deletable" belongs in the per-item update descriptor** (§34.2), derived on single-item reads like
  the rest.
- **Blockers the user *can* see:** offer delete with guidance ("also delete or relink Cover X") rather
  than hiding it. Hide it only when a blocker is invisible to them; hiding discloses nothing.
- **The commit-time check stays authoritative** (the descriptor can go stale). If it fails on hidden
  blockers, the error is generic.
- **Links removed by a delete get their own ledger entries,** so the far side's history shows the link
  ending (a Product's history shows its Cover link ended), not just the deleted item's.

## 41. Roles as the unit of assignment (user, 2026-11-30)

**User:** we seem to be moving toward grants assigned to roles, and users/groups mapped to roles.
Grants map to roles only, never directly to users or groups.

**Agreed, with a refinement (proposed):**

- **Assignment chain:** users and groups → roles. Nothing else is assigned to a principal.
- **Admins author roles, not grants.** A role states intent (who, which items by category, which parts,
  allowed values, conditions on related items). Grants, if the mechanism stays (open, §37), become
  **derived**: the system compiles roles into them. Admins never edit grants directly.
- **How each role kind compiles (proposed):**
  - Viewer → read grants under the markers of its categories.
  - Editor → write (and implied read) grants under its categories' markers, plus delete if stated.
  - Creator → the type-level create gate plus its proposal conditions (not marker-based; the item
    has no markers yet).
- **Groups stay organizational structure** (§37); a group holding a role is just shorthand for its
  members holding it.

## 42. Read scenarios answered (user, 2026-11-30)

**User:**

1. **Product stewards** review pre-production Products, can modify any property, and can delete them.
2. **Trade-specific fields** are visible only to users with a reader role on Trade-categorized
   Products: a *Trade Product* category, a *Trade Product Viewer* role granting read on those
   properties *for that category*, and the whole Trade group assigned to that role.
3. **Embargo** doesn't typically hide particular fields.

**In role terms (proposed):**

| Role | Kind | Items (category) | Parts | Held by |
|---|---|---|---|---|
| Product Viewer | viewer | *Official Product* (Active) | general properties | everyone |
| Product Steward | editor (+ delete) | *Pre-production Product* | all | stewards |
| Trade Product Viewer | viewer | *Trade Product* | Trade properties | Trade group |
| Clubs Product Viewer | viewer | *Clubs Product* | Clubs properties | Clubs group |

- **Stewards need no viewer role for pre-production:** their editor role implies read (§39). First
  real case validating that.
- **Embargo is item-level** (which Covers are seen), not field-level.

**Open (user to confirm):**

- Under (2), a Trade user doesn't see Trade fields on a **Clubs-owned** Product (fields are per
  category). Intended?
- Steward delete: only while pre-production, or also once Active?

**User (2026-11-30):**

1. Clubs-owned Products are unlikely to have Trade fields. If they did, add a role granting read on
   those properties for *Clubs Product* (additive, no change to the model).
2. **Stewards can delete any Product at any time.**

**Agreed:** (1) as stated, consistent with additive reads (§38).

**Proposed for (2):** steward edit and delete now cover different categories (edit: pre-production;
delete: all Products). Rather than a role with two scopes, stewards hold **two editor roles**:
*Product Steward* (pre-production, all properties) and *Product Deleter* (all Products, delete only, no
properties). Delete's read need on Active Products is already met by *Product Viewer*.

**Open:** do stewards also edit Active Products? If so, a single *Product Steward* role over all
Products, with delete, covers both.

**User (2026-11-30):** don't get hung up on the examples. Stewards can do anything to any Product at any
time; they're effectively "product admins". Everyone else can't create Products, can't delete them, and
can't see pre-production.

**Agreed (supersedes the two-role split above):** one *Product Steward* role: creator + editor (with
delete) over all Products, all properties. Everyone else: *Product Viewer* (Official Products) plus the
business-unit viewer roles. Product admin is just a broad role, not a special mechanism.

## 43. Can a creator know in advance whether they'll see what they create? (user, 2026-11-30)

**Question (user):** a user holding a Cover creator role is creating a Cover. Can we calculate in
advance whether they hold a role that lets them see it afterwards?

**Recap (from §35–§36, restated in role terms):** yes, at three points, each more exact:

1. **Configuration time.** Creator conditions and viewer/editor categories read the same facts in the
   same closed vocabulary. For each creator role combined with the other roles its holders actually
   hold, the system computes: **always / never / depends on X**. Membership changes re-trigger it.
   - Trade Cover Authors (non-embargoed Trade Products) → every Cover is *Global Read* → always.
   - Trade Group Admins (embargoed Trade Products) → every Cover is *Trade Embargoed Cover* → always if
     they hold a viewer role for it, never otherwise (the admin warning, §39).
   - Simpler than general backward analysis: the creator role's conditions already bound the space.
2. **While filling in the form.** For "depends" cases the deciding inputs are known (for a Cover, the
   chosen Product). The picker can mark choices "you won't see the result", and the answer is exact once
   those inputs are settled.
3. **At save.** Exact categorization of the proposal in the same transaction; authoritative.

**Limits:** time-based facts, asynchronous processes, and later ordinary changes (roles, linked items).

**Agreed (user, 2026-11-30): warn, don't refuse.** If the system determines the user won't be able to
see the item they're about to create, it **warns them before they create it**, so they know what to
expect. The create proceeds if they continue.

**Proposed:**

- The warning appears as early as it's known (configuration-time "never" → up front when the form
  opens; "depends" → when the deciding input is chosen), and again at save if the outcome changed.
- This settles §35's "refuse or warn" open question; it also covers intake without a separate setting
  (an intake flow is a create whose warning is expected, perhaps phrased by the admin on the role).

## 44. State machines: what's the value? (user, 2026-11-30)

**User:** still not totally sure what the value proposition of state machines really is.

**Proposed assessment: most of what they do is already expressible; two things aren't.**

| What a state machine gives | Expressible without one? |
|---|---|
| a current state (Pre-production, Active) | yes: a controlled-list property |
| who may put an item in a state | yes: editor roles with allowed values |
| categories by state | yes: a fact, applied by category decisions |
| requirements at a stage (ISBN to activate) | mostly: a conditional constraint ("ISBN required when Active") |
| history of who changed state, when | yes: the ledger |
| **which changes are allowed from where** (Pre-production → Active, never back) | **no:** allowed values constrain the target, not the from → to move |
| **work over time** (approvals, tasks, waiting on people, side effects on entering a state) | **no:** that's processes, attached to transitions |

- **So the honest value is (1) the allowed-moves graph and (2) the hook for processes.** Everything
  else duplicates properties, roles and categories, and that duplication has a cost (two ways to say
  the same thing; a separate "state" read path; state machine change mid-flow).
- **A possible simplification:** a state machine *is* a controlled-list property plus a graph of allowed
  moves. Roles grant moves the way they grant allowed values; requirements tied to a state are
  conditional constraints; processes hang off moves.
- **The test:** real lifecycles from the user's experience. Do they need the from → to rule, or approval
  work between states? If neither, state machines may not earn their place.

**Open:** whether state machines remain a distinct concept, become "a property with allowed moves", or
are dropped.

**User (2026-11-30), two examples where state machines *probably* have value:**

1. **A Jira-like system** (to be built on ntrloc eventually): things with clear states (open, in
   progress, in QA, done).
2. **A workflow at the user's prior company:** a pre-production Product chosen to move forward goes
   *In evaluation* → *Awaiting ISBN* → *ISBN in review* → *Approved*.

**Proposed reading: both are *progress through work*, and that's what distinguishes them from
classification.**

- **Classification** (Pre-production/Active, embargoed, owner) says *what the item is*. A property, set
  by editors, applied as categories. No state machine needed.
- **Progress** says *where the work is, and whose turn it is*. Here the state machine earns its place:
  - **Moves are named actions,** not value edits: "Request ISBN", "Submit for review", "Approve",
    "Send back". Users think in these, and a board's columns or a worklist ("what's waiting on me?")
    come from the states.
  - **The allowed-moves graph matters:** review can send back to *Awaiting ISBN*; *Done* may be
    reopened, but not skipped to from *Open*.
  - **Each move has its own who and what:** only ISBN reviewers approve; "Submit for review" requires
    an ISBN. Those are move-scoped, not property-scoped.
  - **Processes hang off moves** (notify, create a task, call out to an ISBN agency).
- **Example 2 shows the two side by side.** The workflow (evaluation → approved) is progress; the
  Product's Pre-production/Active is classification. Reaching *Approved* would likely be what *sets*
  Active. Today's model fits this: a state machine is started on an item and detaches at END.
- **Consequence for roles (proposed):** moves are granted by roles, like edits: "ISBN reviewers may
  Approve or Send back Products in *ISBN in review*". Whether that's a fourth role kind or a capability
  of editor roles is open.

**Open:**

- Is Product's Pre-production/Active a separate property that the workflow sets, or the workflow's own
  state?
- Moves: a fourth role kind, or part of editor roles?

**Agreed (user, 2026-11-30): state machines are extrinsic to the item.** You can have a complete,
meaningful conversation about an item without mentioning a state machine. What they do is gate activity
*involving* the item, drive assignments, give insight into items in progress, and give users labelled
one-click actions (set properties, notify, …).

**User's concern: is a state machine the right fit?**

- **Jira-like (open → in progress → QA → done):** is a full state machine overkill?
- **Product approval:** is a state machine *enough*?

**Proposed: the state machine is the right *face* in both, but it's too heavy for one and too thin for
the other. What it needs is a light core with the heavy parts optional, and processes behind it when
the work itself is complex.**

- **Jira-like needs only the core:** states, allowed moves, who may make each move, requirements per
  move. That's not overkill; it's the minimum. What would be overkill is anything *mandatory* beyond it
  (explicit start/attach, END pseudostates, guards, processes). So: a state machine with only states and
  moves should be trivial to define, and the rest opt-in.
- **Product approval likely outgrows a single state:**
  - **Parallel work:** ISBN requested *while* pricing and cover are being settled. One current state
    can't say "awaiting ISBN *and* awaiting pricing" without inventing combined states.
  - **Waiting on the outside world and on time:** an ISBN agency's response, deadlines, escalations.
  - **Several people deciding:** two of three approvers; sequential sign-offs.
  - **Several items:** approval may involve the Product, its Cover and its Contributors together; a
    state machine belongs to one item.
- **That's what processes (BPMN, already in ntrloc) are for.** Proposed layering:
  - **State machine = the visible progress of one item:** labels, gates, worklists, actions.
  - **Process = the orchestration behind it:** parallel tasks, timers, external calls, multiple
    approvers, multiple items. It advances the state machine(s) when milestones are reached.
  - Users see "*ISBN in review*"; the process knows that's waiting on two reviewers and an external
    check.
- **The spectrum:**

  | Need | Tool |
  |---|---|
  | what the item is | a property (+ editor roles, categories) |
  | simple progress, moves, who may move | a state machine, core only |
  | coordinated work: parallel, timed, external, multi-person, multi-item | a state machine as the face, a process behind it |

**Open (for the user's real cases):** did the approval flow involve parallel work, multiple approvers,
or more than one item? That decides whether processes are needed for it, or the core suffices.

**User (2026-11-30):** even the Jira case can't be viewed through one "thing". A Story can't move to
*Done* while it has subtasks still *In Progress*.

**Proposed: agreed. Moves need conditions on related items, and that belongs in the core, not in
processes.**

- **Gating across items** ("Story → Done only if no subtask is open") is a condition on a move that
  reads related items. It's the same shape as roles' conditions on related items ("Covers for Trade
  Products"), and the decision vocabulary already has state predicates and steps through links. A
  single-item state machine handles it, with no orchestration.
- **Driving across items** is different: "when the last subtask is done, move the Story to *Done*", or
  "approving the Product starts the Cover workflow". Something *happens* because of another item. That's
  a reaction, and it's where processes (or a lighter "on move, do X" rule) come in.
- **So the corrected spectrum:**

  | Need | Tool |
  |---|---|
  | what the item is | a property |
  | progress, moves, who may move, **gates that read related items** | a state machine, core |
  | **reactions** and coordinated work (parallel, timed, external, multi-person, cascading to other items) | a process behind the state machine |

- **A new kind of fact:** "this subtask is *In Progress*" is a fact supplied by a state machine, not by
  the subtask's type (state machines are extrinsic). Guards, and probably category decisions, read it
  alongside type facts.
- **Disclosure again:** "can't move to Done: 2 subtasks open" when the user can't see the subtasks. Same
  question as delete blockers (§40.4): generic message, or don't offer the move.

**Open:**

- Where cross-item *reactions* live: always processes, or a lighter rule on moves.
- Whether workflow state is readable by category decisions (e.g. visibility while *In evaluation*).

**Agreed (user, 2026-11-30): leave the state machine mechanism as it is for now.** How to evolve it
will come from real-world feedback. §44's analysis (extrinsic; core vs processes; gating vs driving;
workflow state as a fact) stays as input for then, all open.

## 45. Do grants stay under roles? (user, 2026-11-30)

**User:** ultimately it must be possible to say "this user can do these things" (read properties,
create items, …). Roles "grant" permissions to users, at least conceptually.

**Agreed conceptually. Proposed mechanically: grants stay, as a derived index; roles are the source of
truth.**

- **Conceptually:** a role grants permissions; a user's permissions are the union of what their roles
  grant. "What can this user do?" and "why?" are answered in role terms.
- **Mechanically, something must answer "may P do A on I?" fast,** especially for reads. Marker-based
  grant rows (marker × area × principal) are what make read filtering fast (§36, kept as-is). So viewer
  and editor roles **compile to grants**, which are never authored directly.
- **Not everything compiles to a marker grant:**
  - **Creator roles:** the item has no markers yet, so a create is checked against the role itself
    (conditions on the proposal).
  - **Allowed values and related-item conditions on editor roles:** a marker grant says *which items
    and parts*, not *which values* or *which link targets*. Those are checked against the role at
    request time.
  - So enforcement = compiled grants for "which items/parts" + role conditions evaluated per request.
- **Traceability:** each derived grant records the role(s) it came from, so "why can I see this?"
  points at a role, never at a bare grant.
- **Recompilation:** on role change, membership change, or category change, within the changeset/
  sandbox model like everything else.

**Open:** whether derived grants are materialized (stored, as today) or computed and cached from roles.

**User (2026-11-30):** store them, unless there's a reason not to. "Grants are grants": some are
computed one way, others another, but in the end they're all just grants.

**Agreed: derived grants are stored. Proposed: one grant shape, with optional conditions, so that
"grants are grants" holds for every role kind.**

- **A grant = principal × scope × action, plus optional conditions, plus provenance (the role).**
  - Viewer: (P, marker, property read). No conditions.
  - Editor: (P, marker, property write, allowed values); implied read is just another grant.
  - Creator: (P, item type, create, conditions on the proposal: allowed values, related-item
    conditions, must provide). Scope is the type, since there are no markers yet.
  - Derived link permissions for a creator's scenario: grants scoped to the act, with the role's
    conditions.
- **Enforcement has one concept.** Each check looks up grants; if a grant carries conditions, they're
  evaluated against the request. The role kinds differ only in how they *compile*, not in what
  enforcement sees.
- **The read path is untouched:** read grants have no conditions, so marker filtering stays exactly as
  it is.

**Agreed (user, 2026-11-30):** fine, provided roles, markers/categories, and user/group assignments
can all be worked on in a sandboxed changeset before it's applied to live.

**Proposed consequences:**

- **Authored in changesets:** roles, category decisions, and assignments (users/groups → roles). Derived
  grants are recompiled inside the sandbox overlay, never in live.
- **Impact analysis in access terms:** who gains or loses access to what (counts per role and
  category), new warnings (creators who can't see what they create), outstanding or broken
  obligations, role effects of schema changes.
- **Fits the existing drafts work:** the grant drafts become role drafts (roles are what's authored);
  the group drafts and conflict resolution carry over.

**Open:** should assignments (a new hire joining a role) *require* a changeset, or may they also be made
directly in live, as an everyday operation, with changesets for larger reorganizations?

**Agreed (user, 2026-11-30): yes, assignments go through a changeset too, for now.** Relax later if
people complain.

## 46. Toward a plan: roles/grants first (user, 2026-11-30)

**Goal (user):** a plan for (1) roles/grants, (2) changesets, (3) sandboxes.

**Agreed (user, 2026-11-30):**

- **Categories are simply markers under another name** (vocabulary; category decisions = marker
  decisions). No new mechanism.
- **Sequence:** work out everything for roles/grants first, before any further work on changesets and
  sandboxes.

**Proposed consequences:**

- Roles are built **live-only** first. The existing grant drafts (Phase 1) edit grants directly, which
  become derived; until changesets come, either grant drafting is switched off or kept only for the
  legacy screens. Role drafting arrives with the changeset work.
- **Still to settle for roles/grants:**
  1. the concrete contents of a role (kinds, scopes, parts, conditions, pre-fills, delete)
  2. the fate of `item-type:read`
  3. how derived grants map onto today's `Permission` areas (conditions, provenance, either-side
     links)
  4. scope of the first build (enforcement, Access UI, warnings/obligations, impact, descriptor)

### 46.1 What a viewer role contains (2026-11-30)

**From code (today's read mechanics):**

- Markers are scoped to one item type, trait or link perspective (`authorization_marker.scope_kind`),
  so categories are already per type.
- Item read and property read are **separate grants** under markers. A property-read grant under a
  marker reveals that property on any visible item carrying the marker, but doesn't make the item
  visible. An item with no readable marker is invisible (default deny).
- Property write already implies property read in projections (`readImpliedByWrite`).

**Proposed: a viewer role is**

| Part | Content |
|---|---|
| name, description | e.g. *Trade Product Viewer*; the read-back sentence is generated |
| applies to | one item type (or trait, matching marker scopes) |
| items | one or more categories of it (any of them), or **all items** of the type |
| mode | **sees** (makes the items visible, plus the parts) or **also sees** (adds parts to items visible through another role) |
| parts | **everything** (dynamic: includes properties added later), or chosen property groups, properties, link lists and link properties |
| held by | assigned users and groups (assignments are separate records, so they're changeset-able on their own) |

- **Read-backs:**
  - Product Viewer: "Everyone **sees** Official Products: the general properties."
  - Trade Product Viewer: "Trade **also sees** the Trade fields of Trade Products."
- **"Also sees" is today's property-only grant made explicit.** It's what lets Trade fields follow the
  Trade category without revealing pre-production Trade Products.
- **"All items"** ("anyone sees all Contributors") has no mechanical equivalent today short of a
  marker every item carries. It would compile to a new type-level item-read grant, or the role is
  required to name a category.
- **Seeing a link** still needs the far item visible (existing rule).
- **No conditions or allowed values:** reads are additive and unconditional beyond the categories.

**Questions:**

1. One type (or trait) per role?
2. Categories combined as "any of"; is "all items" needed?
3. Two modes (sees / also sees) acceptable?
4. "Everything" dynamic (future properties included automatically)?

**User (2026-11-30):**

1. **One item type per role.** Roles are on item types; no trait-based roles.
2. **No "all items".** Instead, warn the admin about a category no role gives access to.
3. **No sees / also sees.** A viewer role for an item type plus category(ies) *in and of itself* conveys
   item view; the selected properties cover the rest. (Unless there's a problem with that.)
4. **No "everything".** Instead, warn about a property that no viewer role covers.

**Agreed:** 1, 2, 4. (Proposed: trait-scoped categories can still be chosen by a type's role where the
type has the trait; perspectives and link properties get the same "not covered" warning; a role that
selects a property group covers properties later added to it.)

**On 3, the one problem (proposed):** if every viewer role conveys item view, *Trade Product Viewer*
(category *Trade Product*, Trade fields) makes **pre-production** Trade Products visible to Trade, which
the users said only deciders may see. Under the user's model, the fix is in the categories, not the
role:

- Define the category the role really means: *Official Trade Product* (owner = TRADE ∧ Active) in the
  marker decision, and give the role that.
- The cost is category combinations (business units × stages). Grants can't AND two markers (each
  grant is per marker), so a role can't say "*Trade Product* and *Official Product*"; the decision has to.
- Alternatively, if Trade seeing pre-production Trade Products (Trade fields only) is acceptable, no
  change is needed.

**Open (user):** accept narrower categories as the answer, or does this case argue for something else?

**User (2026-11-30):** the viewer role is bound to an item type *and* one or more of its categories.
*Trade Product Viewer* simply wouldn't include the *Trade Pre-production* category.

**Agreed: 3 stands as the user stated it.** Every viewer role conveys item view for its categories;
the selected properties cover the rest. Categories are defined at the granularity the conversations
need (e.g. *Trade Pre-production*, *Trade Official*), and a role picks the ones it means.

- **Consequence:** broad roles list several categories, e.g. *Product Viewer* = *Trade Official*,
  *Education Official*, *Clubs Official*, … (general properties). A new category (a new business unit)
  is covered by no role until added, which is exactly the "category with no role" warning.

**Viewer role, settled:** item type; one or more of its categories (any of); selected properties,
property groups, link lists, link properties; assignments. Warnings: category with no viewer role;
property, link list or link property with no viewer role.

### 46.2 What an editor role contains (2026-11-30)

**User:** allowed values pertain only to controlled-list-backed properties.

**Agreed in principle. Proposed: booleans too** (a two-value list in effect): e.g. a role that may lift
an embargo but not impose one (`embargoed` → false only). Numeric and date ranges as permissions stay
out (validation, not access). **Open:** booleans in or out.

**Agreed (user, 2026-11-30): controlled lists only; no booleans for now** (no real scenario for
lift-but-not-impose). May change later.

**Proposed: the editor role is**

| Part | Content |
|---|---|
| item type, categories | as viewer roles: one type, one or more of its categories (any of) |
| properties | selected properties / property groups the role may change; each controlled-list property optionally with allowed values |
| link lists | selected link lists (this type's perspectives) the role may add to or remove from; each optionally with conditions on the far item, phrased as its categories |
| link properties | on those link lists, which link properties may be set (allowed values as above) |
| delete | yes / no |
| assignments | users and groups |

- **Implied read:** the role's categories + everything it may change (item view included).
- **Far-item conditions as categories** (proposed): "may link to Products in *Trade Official*", the same
  vocabulary as everywhere else, rather than raw facts.
- **Required values:** an edit can't clear a required property whatever the role says (data-model
  floor); nothing to configure.

**Questions:**

1. Far-item conditions as the far type's categories, or as facts (owner = TRADE)?
2. Link properties: covered implicitly by the link list, or selected separately?

**Agreed (user, 2026-11-30):**

- **Other items are expressed by category.**
- **Per link list (perspective), the editor role says:** (1) can add, (2) can remove, (3) editable link
  properties.

**Proposed consequences:**

- **Creator roles follow suit:** related-item conditions become categories too ("Covers for Products in
  *Trade Official*"), replacing the fact-phrased version in §37.2–§37.3. One vocabulary for both.
- **Mechanically this is cheap:** the far item's categories are its stored markers, already in the
  register. (This is a role reading markers, not a marker decision reading markers, so §38's rule holds.)
  A far item created in the same request is categorized from the proposal (§36).
- **The far-item categories apply to both add and remove** on that link list; editable link properties
  take allowed values like item properties.

**Editor role, settled (pending delete details):** item type; categories; editable properties (allowed
values on controlled lists); per link list: can add, can remove, editable link properties, far-item
categories; delete yes/no; assignments. Implied read of all of it.

### 46.3 What a creator role contains (2026-11-30)

**Proposed (assembled from §37, §43, §46.2):**

| Part | Content |
|---|---|
| item type | one |
| allowed values | per controlled-list property, optional; one value = pinned |
| pre-fills | per property, optional; within allowed values; the user can change them |
| per link list | far-item categories (conditions), allowed values on link properties, pre-fills |
| also must provide | optional: properties or links the role requires beyond the schema (e.g. the feed must provide an ISBN) |
| assignments | users and groups |

- **No categories of its own:** the item doesn't exist yet. What the item *will* be is controlled
  through allowed values and far-item categories.
- **Implied by the schema, not configured:** required properties, required links (cardinality) and
  required link properties must be provided; the role implies permission to write them (§37.4).
- **Implicitly allowed:** optional properties (agreed, §37.4), subject to allowed values. Proposed:
  optional links too, subject to far-item categories.
- **No delete, no implied read.** The visibility outcome is computed in advance; the user is warned
  before creating something they won't see (§43); admins are warned at configuration time.
- **One role authorizes a create;** its conditions aren't merged with other roles' (§37.3).

**Questions:**

1. Optional links implicitly allowed at create, like optional properties?
2. Is "also must provide" needed, or is the schema's required set enough?

**Agreed (user, 2026-11-30):**

- **Optional links must be explicitly permitted** by the role (not implicit), and are never mandatory.
- **No "also must provide".** The schema's required set is enough.

**Creator role, settled:** item type; allowed values / pinned values (controlled lists); pre-fills;
required links and their required link properties (implied by the schema); optional link lists
explicitly permitted, each with far-item categories, link-property allowed values and pre-fills;
assignments. Optional properties remain implicitly allowed (§37.4).

**Noted asymmetry:** optional *properties* are implicit, optional *links* explicit. Proposed reason it
holds: a link reaches another item (governance follows relationships), a property doesn't.

### 46.4 `item-type:read` (2026-11-30)

**Agreed (user, 2026-11-30): membership in any role (viewer, editor, creator) in and of itself conveys
the ability to see its item type in the schema.** `item-type:read` goes away as a separate grant.

**Proposed details:**

- **The far types of link lists** aren't conveyed by the role; they come from the far type's own roles.
  A creator or editor role whose far type its holders can't see is an obligation finding (§37.3).
- **What of the type is shown follows the roles:** the read representation shows what the user's
  viewer and editor roles cover; the create schema shows what their creator role(s) allow.

### 46.5 How roles compile to grants (2026-11-30)

**Today (from code):**

- `authorization_item_type_grant`: direct (principal, type, `item-type:read` | `item-type:create`).
- `marker_grant` (marker × principal, unique): `item_can_read`, `item_can_delete`; children for
  properties (read/write), perspectives (create/read/delete), link properties (read/write),
  transitions, state machine start.
- Link create/delete: perspective grant under **both** endpoints' markers
  (`MutationRequestProcessor.canCreateLink` called for each end). Link property write: both endpoints.
- Property groups aren't grantable (leaves only). Write implies read only in projections.

**Proposed mapping:**

- **Roles are stored as authored** (role; categories; properties/groups with allowed values; link
  lists with add/remove, far categories, link properties; pre-fills; delete; assignments).
- **Grants are compiled per (role, category marker, assigned principal),** keeping groups as
  principals (membership changes need no recompilation, as today). Property groups expand to leaves at
  compile time and recompile when the group changes.

  | Role | Compiles to (under each of its categories' markers) |
  |---|---|
  | Viewer | item read; property, perspective and link-property read for what it selects |
  | Editor | item read (+ delete if set); property read+write; perspective read + create (add) / delete (remove); link-property read+write |
  | Creator | no marker grants: a (principal, item type, role) create entry |

- **Conditions stay in the role, referenced by the grant's role id,** not copied into grant rows.
  Enforcement looks up the allowed values / far categories of the role that granted it. One source of
  truth; provenance and conditions are the same pointer.
- **`authorization_item_type_grant` goes:** type visibility = any compiled grant (any kind) on the
  type; create = any creator entry.
- **Write-implies-read becomes compiled** (editor grants carry read), so `readImpliedByWrite` is
  redundant.
- **Either-side links:** a link add/remove is allowed if, on **either** end, the user has a grant for
  that perspective (add/remove) under that end's markers whose role's far categories match the other
  end's markers, and the other end is readable. Link property write likewise from either end.
- **Creates** are checked against the creator role directly (proposal, allowed values, far categories),
  never against markers. This removes the "non-admin can't create a Cover" failure by construction.
- **Draft grant overrides** (`draft_grant_override`) become obsolete (§46).

**Questions:**

1. **One role authorizes a whole edit?** For creates, agreed (§37.3). For edits, a per-property union
   across roles can permit a combination no single role allows (role A: owner TRADE + medium PRINT;
   role B: owner CLUBS + medium DIGITAL; an edit to CLUBS + PRINT). Same rule for edits, or union?
2. **State machine grants** (transition execute, start): state machines are left as-is (§44). Keep them
   as directly assigned grants for now (an exception to "roles only"), or attach them to editor roles?

**Agreed (user, 2026-11-30):**

1. **An edit must conform to at least one role's rules,** as a create does. No union across roles.
2. **State machine grants move into editor roles,** with the change kept to a minimum. Proposed: an
   editor role may list transitions it may execute and state machines it may start; they compile to
   today's `marker_grant_transition` / `marker_grant_state_machine_start` under its markers. Nothing
   else about state machines changes.

**Consequence of 1 (proposed):** an edit request is checked per role: some single role must cover
every change in it (properties, allowed values, link adds/removes with far categories, link
properties). Enforcement groups the user's grants on the item by role id rather than merging them.

**User question:** does an item create grant inherently allow the creator to set all properties and
links?

**Answer:**

- **Today:** properties yes (a create checks only `item-type:create` and that required properties are
  present; property grants are ignored). Links no: they need perspective grants under both ends'
  markers, and the new item has none, so required links fail for non-admins.
- **Under creator roles:** the create entry points at its role, and the role decides:
  - **Properties:** all of them, required and optional (deprecated excluded), subject to the role's
    allowed values (§37.4).
  - **Required links and their required link properties:** yes, implied by the schema.
  - **Optional links:** only those the role explicitly permits (§46.3), each limited by far-item
    categories.

**User pushback (2026-11-30), 1: creating doesn't imply setting all properties.** Required properties
must be allowed, but there can be very good reasons why some users may set certain optional properties
and others may not. Creator roles are set up like editor roles.

**Agreed; revises §37.4's "a role implicitly allows every optional property".** Creator role now:

- **Required properties, required links and their required link properties:** implied by the schema
  (the data-model floor), with allowed values where set.
- **Optional properties:** only those the role selects (properties or property groups), with allowed
  values and pre-fills. Same shape as the editor role.
- **Optional links:** only those the role permits, with far categories and link properties (§46.3).
- **The §46.3 asymmetry is gone:** optional properties and optional links are both explicit.
- **Schema change effect:** a new optional property isn't settable at create by any role until a role
  selects it (consistent with the viewer "not covered" warning; no extra warning proposed).

### 46.6 Scope of the first build (2026-11-30)

**Proposed (live only; role drafting comes with changesets):**

| Step | What |
|---|---|
| A | **Model and compiler:** role and assignment tables; compile to marker grants carrying the role id; drop `authorization_item_type_grant`; switch off grant drafting (`draft_grant_override`) |
| B | **Enforcement:** creates against creator roles (fixes the Cover case); edits satisfied by one role (allowed values, link add/remove with far categories, link properties, delete, transitions/start); either-side links; type visibility from roles |
| C | **Admin API and React Access UI:** roles per item type, their contents, assignments; generated read-back sentences |
| D | **Configuration warnings:** category, property, link list or link property with no viewer role; creators who can't see what they create; far types a role's holders can't read |
| E | **User-facing warnings:** "you won't see what you create" (form and save); hand-off before saving; delete not offered when blocked |

**Deferred:** update descriptor; access-terms impact analysis (with changesets); examples as living
tests; role drafting (changesets).

**Questions:** the legacy `/admin` grant screens: retire them with this work? Seed data and tests that
create grants directly get rewritten to create roles (DB reset is fine).

**Agreed (user, 2026-11-30):** the React Access screens get significantly reworked, which is fine.
The plan is drafted in `docs/ntrloc-roles-plan.md` (phases A–E).

## 47. Sequencing schema evolution vs changesets (2026-11-30)

**Question (user):** undertake the schema evolution / conformance changes before or after the
changeset/sandbox work?

**Proposed order:**

1. Roles (`ntrloc-roles-plan.md`).
2. Changesets and sandboxes for access configuration (roles, assignments, groups, category decisions,
   including sandboxed category re-evaluation).
3. The schema-evolution core in live (per-item S/R, usages, promotion, transitions, representations).
4. Schema changes in changesets, with impact analysis and sandbox preview.

- Not before changesets: impact analysis (the main safety tool) needs a proposal to compare with live.
- Not schema changesets before the versioning core: their job is to produce new versions on apply.

**Note:** commit `cf880ee` removed "deprecated" as a property usage (read-only handled by marker
permissions). **User (2026-11-30):** it will need to come back. It was removed because its existence
didn't seem justified at the time; the justification returned with this design (deprecated = can't set
on create, frozen on update, readable until removal — a schema-evolution state, not a permission).

## 48. "Marker" → "category" everywhere (user, 2026-11-30)

**User:** go all the way to "category", not for end users but for long-term maintainability and
consistent terminology. Supersedes §38's "category is conceptual, marker is mechanical" as a *naming*
rule (the concepts are unchanged: categories are still principal-independent, stored, never read by
other category decisions).

**Size (measured):** ~190 source files and ~5,100 occurrences across Java, SQL, the React UI and config;
~40 files named after markers; ~40 more in the legacy `/admin` UI. Unrelated uses must survive (SVG
`<marker>` arrowheads in diagrams).

## 49. Role descriptions instead of generated read-backs (user, 2026-11-30)

**User:** for C.2, let admins write a description rather than generating plain-language sentences.

**Agreed.** The role's `description` is the admin's own words. The read-back idea (§37) was partly a check
that configuration matches intent; that check moves to the role editor, which shows what the role actually
covers (categories, properties, link lists, values) next to the description. Generated sentences can come
back later if descriptions drift in practice.

## 50. Guided assembly of a mutation request (user, 2026-12-02)

**Context:** roles plan C.4, gap 3. A Cover creator role whose `product` link list allows only Products in
"Trade Product", and a user who may also create Products (Trade product creators: owner = Trade; Education
product creators: owner = Education). Product's pipeline: owner = Trade → Trade Product; owner = Education →
Education Product. A Cover needs exactly one Product.

**User: what we're talking about, in general, is a "guided assembly" of the overall mutation request.**
Expected to take a few passes.

- The user starts to create a Cover. The UI can tell the conditions for creating it aren't met yet: no
  Product is linked. The system can also tell the Product must be in "Trade Product".
- The user decides: choose an existing Product, or create a new one.
  - **Existing:** search for Products in "Trade Product" (plus other criteria, possibly), and choose one.
  - **New** (if a role allows it): start creating a Product. However it's set up, it must *arrive* at
    "Trade Product". A new, blank one won't; what the user really wants to know is what to do to *make* it
    have that category.
- **Guidance:** "this Product won't be a Trade Product yet, because its owner isn't Trade." The user sets
  owner to Trade; the overall request's prerequisites are then met, and it can be executed.

**Proposed (first pass):**

- **The request is assembled step by step.** At each step, the system evaluates the request as assembled
  so far and answers two questions: what's still unmet, and what would meet each requirement.
- **Requirements come from three places:** the schema (Cover.product needs 1), the role (the far item in
  "Trade Product"), and creator roles for each new item in the request.
- **A link requirement has two routes:**
  - **Existing far item:** a search filtered by what the role needs (category) and by what the user can
    read. Projections have no category predicate today, so this needs one.
  - **New far item:** a nested assembly with a target ("arrive at Trade Product"). Guidance comes from walking the far
    type's pipeline backwards from the target, against the new item's values so far (§35). It's stated as
    the changes still needed ("owner = Trade"), intersected with what the user's creator roles let them
    set. If no role of theirs can reach the target, only the existing route is offered.
- **Execution stays the authority:** the forward check at save (gap 3, option B) decides; guidance only
  makes refusals rare.

**Open for the next pass:** where the evaluation runs (a server-side "assess this request" call vs. the
client working from the schema); the shape of a requirement; several paths to one category; nested
requirements (the new Product's own required links); disclosure; whether category names are something a
user may search on and see.

**User (2026-12-02), second pass:**

- Evaluation runs on the server, so API clients get the same guidance as the UI.
- The shape is a "little language" for validating a proposed mutation, built on **subject/predicate**.
- Every path to a category is mentioned, each expressed as the subjects/predicates that lead to it.
- Assembly is a tree; start with the simpler variations.
- Disclosing categories is unavoidable and fine. What matters is concrete guidance: *what do I need to set,
  on which items, to complete this work*. "This new Product isn't a Trade Product" says what blocks the
  work, not how to unblock it.
- Endpoint: `/api/mutation/validate`.

**Built (2026-12-02, first cut, stages 1–2 of the proposed staging):**

- `POST /api/mutation/validate` takes the same body as `/api/mutation`, runs every check it runs, writes
  nothing, and returns `{ready, requirements, problems}`.
  - A requirement is a subject (`$refId` / item id / `$new`, item type, property or link list), a
    predicate, the current value, `because`, and `ways`.
  - Predicates are the pipeline's own (e.g. `STRING_EQUALS`) where a category asks for them. Otherwise
    they're validation's: PRESENT, ABSENT, ONE_OF, LINK_COUNT, IN_CATEGORY, NOT_LINKED, READABLE,
    ALLOWED_BY_ROLE.
  - Ways are EXISTING (type + filter), NEW (type + steps on `$new`), STEPS (per role), or UNLINK.
- A new item's categories are decided in the request by the same enrichment the write performs. This
  closes C.4 gap 3: a Cover may link to a Product created with it, judged by the Product's decided
  categories.
- Backward walk (`CategoryPathFinder`): for each block adding a wanted category, the conditions on its
  gate that read the item's own properties (gates ALL or ANY). Each is given a value that meets its
  predicate and that one of the user's creator roles allows, and the path is kept only if the forward
  evaluation confirms it. Traversal, state and NONE gates are skipped (no path offered, never a wrong one).
- **Decided along the way (proposed, open to change):** a link between two new items is allowed by
  either end's creator roles, as links between existing items are (B.4), and the other end isn't asked.
  Before this, a Product creator role without the Product's own `cover` list refused the combined create.
- Inventory (prototype): a "To finish" panel re-checks after each change. It has buttons for "Choose an
  existing Product in Trade Product…", "Create a new Product", and "Set owner to Trade".

**Noticed:**

- With two creator roles that pre-fill different values (Trade vs Education), the create form takes one
  of them arbitrarily: the new Product started as Education.
- The existing-item picker filters client-side on the categories the user can see. A user without a
  viewer role on Products sees none.

**Second pass (2026-12-02):**

- **Conflicting pre-fills are left blank (user).** When a user's creator roles pre-fill a property
  differently, the create form starts it empty; roles that agree keep their value. Users don't know what
  role names mean, so asking which role to create under was rejected.
- A required single-valued list property with no value is now asked for as ONE_OF the values the user's
  creator roles allow ("owner needs a value: Trade or Education"), with a Set button for each. A category's
  own predicate on the same property (e.g. "set owner to Trade") still replaces it.
- **Every output must lead somewhere (user, 2026-12-02).** Found when the guidance offered only "owner =
  Trade": the Product pipeline's Education row wasn't routed to End, so no Product ever got Education
  Product, and the forward check rightly dropped that path. A pipeline with an output going nowhere (Start,
  a block, or a Select row) can't be saved: the editor marks the block and holds Save, and the server
  refuses it (400, naming each). Pipelines saved before the rule still load.
- **One choice, not one way per value (user, 2026-12-02).** Paths to the wanted categories that each set
  the same one property, differing only in its value, are merged: one "Create a new Product, then set owner
  to Trade or Education", and on the new item one requirement, ONE_OF those values (in the list's order),
  with each category's reason. Paths that differ in more than that are still offered separately.
- **"Choose an existing…" filters on the server (2026-12-02).** Collection projections take `categories`
  (names): only items in at least one of them, of those the caller can read (read access intersected with
  them; for an admin, just them). A name no category has matches nothing. Kept out of the predicate
  language, which pipelines share, where a test on an item's own categories would be circular. The picker
  sends the EXISTING way's categories and no longer filters in the browser.
- **Warnings: what you won't see (E.1, E.2, 2026-12-02).** `validate` returns `warnings` alongside the
  requirements, in the same language: a READABLE requirement on the item, its reasons and the ways that would
  keep it in sight. They never affect `ready`. A new item is warned once its values are chosen; while they're
  still asked for, only when no value the user could set would bring it into a category they read. Links in the
  request that touch it are named ("nor its 'cover' link"). An edit that moves an item out of every category
  the user reads is warned too; the Search item pane checks edits as they're typed.
- **Concern (user, 2026-12-02), open, to think over; not reverted.** The E.1 warning's "to keep it in sight:
  set owner to Trade" nudges a user toward the value they can see rather than the one that's true (they meant
  Education). The temptation will be real and the data wrong. What the user actually asked for was the admin
  side: catch it when roles are set up (D.3), e.g. "Local User may create Covers linked to Education Product
  items but can't see Education Product", long before an end user meets it.
- **Admin warnings (D.2, D.3, 2026-12-02).** The role editor now says, per assignment, what a creator or
  editor role lets its holders reach but not see: links to far categories (or a far type) none of their roles
  read, and new items whose categories, always or for some values, aren't theirs to read. Judged per person,
  groups expanded to their members. This is the place the user wanted the Education case caught.
- **D.1 (2026-12-02).** Each item type's Roles screen says what of it no one sees: items in a category, a
  property, a link list, a link property, that no assigned viewer or editor role includes, and separately
  what only unassigned roles include.
- **Edits and deletes guided (E.3, 2026-12-02).** The same language covers existing items: a delete that
  leaves another item short of a required link names it, with "link it another" or "delete it too" where the
  user may (DELETE is a new way); a blocker the user can't see is stated, not guided. Edits a role doesn't allow
  are guided per role like creates (UNCHANGED is a new predicate: leave it as it was).

## 51. Versions within a changeset (user, 2026-12-03)

Raised while building roles in changesets: the first cut gave the whole changeset one revision, checked on every
write (first as a header, then moved into the path at the user's request). The user's view, for everything that can
take part in a changeset, not just roles:

1. **Changes are tracked per element**, so Alice changing one role and Bob adding another don't interfere or block
   each other.
2. **Others working in the changeset see a change as soon as it's saved.** If Alice and Bob edit the same role and
   Alice saves first, Bob sees it at once and reconciles as needed.
3. **Changesets need a version of their own,** for lineage: "changeset A is live", "changeset R is in flight and was
   derived from A".
4. **An element's version travels with its data.** Reading role R in a changeset says it's version V; saving sends V
   back in the data saved. So the version isn't in the URL (nor a header): it's part of the payload.

**Settled (user, 2026-12-03):**

- **A role is one element, assignments included.** Splitting them lets a conflict pass unnoticed: Alice assigns
  the role to a user while Bob adds a property, and the user gets a property neither of them meant them to have,
  with nobody told. One version covers the role's definition and who holds it.
- **Versions are opaque tokens**, issued by the server with the element's data and sent back with it on save.
- **Changes to a changeset's elements must be synchronized (a mutex),** and across the cluster: Alice and Bob
  may be on different ntrloc nodes.

**How synchronization works (proposed):** the database every node shares is the mutex. A change to a changeset
takes a row lock on the changeset for the length of its transaction (today's `holdForChange`, an `UPDATE` of the
changeset row), so changes to one changeset are applied one at a time whichever node they arrive at; a lock held
only while one change commits, not while someone edits. Inside it, the element's version is compared with the token
sent, then the change is written. Whether changes conflict is the element's version's job; the lock only makes
"compare, then write" one step. Caches of a changeset's view on other nodes are cleared through its cluster topic, as
the group view's already are, and the same topic carries the "element changed" notices to browsers.

**Built (2026-12-03):** roles in changesets carry an opaque version (`c<n>` once the changeset has changed the role,
otherwise `l<seq>` from live's changelog), read with the role and sent back when it's saved whole, assignments
included; a save against a version the role has moved on from is 409. `changeset_element` holds each element's version
(migration V1_0_0_4); `holdForChange(scope, element, version)` takes the changeset's row lock, compares, writes, and
after commit sends `changesetChanged` to admins, whose tabs in that changeset read it again; the Roles editor shows a
role changed meanwhile, with "Take their changes" / "Keep mine". Groups and notices name an element too ("groups",
"notices") but don't check versions yet. The changeset-wide revision still moves on every change; apply and discard
don't check it yet (open: "apply what I reviewed").
