# ntrloc Operational Problems, and Peering Delivery Reliability — Design

Status: design, 2026-12-20, for review. Two parts: a general way for any part of the server to report a problem that
needs an admin, shown in one place (Operations); and peering's delivery queue as its first user.

## 1. Why

An admin asking "is this server healthy, and if not, what's wrong?" should have one place to look, whatever the
cause. Today problems surface wherever their feature lives, or only in the log: a peer's stalled queue appears as a log
warning while the Peering screen says the relationship is fine.

Principles carried in:
- **Current state, not a log.** A problem is listed while it's true and gone once it isn't. The list always means
  "what needs attention now". History stays in logs and the changelog.
- **In the admin's terms.** "The warehouse refused the change to Widget Pro: it has no property 'weight'", not
  "HTTP 422 on sequence 4812".
- **Nothing silently diverges** (safe by construction). When the server can't do what it should, it stops that one
  thing and says so; it doesn't skip ahead and leave another domain quietly different.

## 2. Operational problems (core)

### 2.1 A general contract, strongly typed problems

"Problem" is a general contract; problems themselves are **strongly typed**. Each area that can have problems
defines its own closed set of kinds (a sealed interface of records), each with the fields that kind needs: the
relationship, the item, the binary, how many changes are waiting. Peering's are in §3.9.

Typed, because:
- **Actions follow from the kind.** A kind declares which actions it has, from its own fields: "Try now" exists
  exactly for a peer that can't be reached, and nothing for one that doesn't recognise this domain, by the type, not
  by a rule elsewhere.
- **Wording is consistent.** Text is produced from the fields, so every problem of a kind reads alike, and can be
  translated later.
- **References are real.** A problem refers to the actual item, binary or relationship, so the screen links to
  them; text can't.
- **Code and tests work with kinds.** A test asserts it got `ItemsFailing` for Products, not a string. Code can
  reason across kinds (§2.5: while a peer can't be reached, its other problems aren't shown).
- **Grouping is free:** by area, by kind, by the thing affected.

The general contract every kind meets:

```java
public interface OperationalProblem {
    String key();              // stable identity while it lasts: area, kind, what it's about -- peering.messageRefused:<relationship>
    String kind();             // within its area: "messageRefused"; on the wire "peering.messageRefused"
    Instant since();
    default List<ProblemAction> actions() { return List.of(); }  // what the admin can do now; often none
    ProblemView view();        // the general view, below
    static String key(String area, String kind, Object... about) { ... }
}

public record ProblemAction(String id, String label, String explanation) {}

// What any screen can show without knowing the kind: produced by the kind from its fields.
public record ProblemView(String summary, @Nullable String detail, @Nullable ProblemLink link) {
    public record ProblemLink(String label, String path) {}   // a screen of the admin UI
}
```

An area's kinds extend it with their own sealed interface (`PeeringProblem extends OperationalProblem`). No severity
levels for now: anything listed needs attention; if one turns out to matter, it's a field added later.

### 2.2 Who reports them: computed, not stored

An area that can have problems provides an `OperationalProblems` bean for its kinds:

```java
public interface OperationalProblems<P extends OperationalProblem> {
    String area();                                        // "peering": prefixes its kinds on the wire
    String label();                                       // "Peering", as an admin knows it
    List<P> current();                                    // worked out from the area's own durable state
    void act(P problem, String actionId, NtrlocPrincipal by);
}
```

Operations finds the problem by key among the areas' current problems and checks it still has the action before
calling `act`, so the area gets its own kind back and only does the action. An area that throws while working out its
problems is shown as Operations' own kind `operations.areaFailed` ("Couldn't check Peering for problems"), so a
broken area is a problem too, not a missing one, and the others still show.

Operations asks every such bean when the screen is opened. Problems are **derived from each area's own state**
(peering's from its relationships and outbox), not written to a problems table. So a problem can't outlive its
cause, nothing needs cleaning up, and every node of a cluster gives the same answer, since the state is in the
database.

The area owns its actions: Operations shows the buttons and passes the press back with the problem's key; peering
decides what "Try again" means, and checks the problem still exists and still has that action.

### 2.3 Telling the screen

An area whose state changes calls `ProblemsChanged.publish()`, which sends the cluster event `operationalProblemsChanged`, visible to admins only (as
`backgroundWorkChanged` is). The Operations screen refetches on it, so a problem appears and clears without a reload.

### 2.4 API

- `GET /api/admin/operations/problems` → the problems, newest first. Admins only. Each carries its `kind`
  (`peering.messageRefused`), `key`, `since`, `actions`, the general `view`, and **its own fields**, typed by kind
  (references as ids with the names to show: `{"item": {"id": "…", "label": "Widget Pro"}}`).
- `POST /api/admin/operations/problems/{key}/actions/{actionId}` → 204, or 409 with a message if the problem has
  changed meanwhile (already resolved, or that action no longer applies). Either way the screen reads the list again,
  and a failed action's message stays on the card, naming the problem, since its row may be gone.

### 2.5 In the admin UI

- **Operations** gets a **Problems** card, first on the screen, grouped by area. None: "No problems."
- **Each kind core defines has its own layout**, peering's included: the refused item shown with a link to it, the
  peer with a link to its relationship, the waiting count. Any other kind, e.g. from the DAM, outside core, is shown
  with the general view (summary, since when, detail, link, action buttons), so Operations needs no knowledge of
  areas outside core to show their problems.
- **An area may suppress what follows from another of its problems**: while a peer can't be reached, nothing else
  about it is shown, since everything else would fail for the same reason (§3.2). Done by the area in `current()`,
  since it knows its kinds.
- **The sidebar's Operations entry shows a count** when there are problems, so an admin elsewhere knows to look.
  Without it, "one place to look" only works for admins who already suspect something.
- **Other screens may point, not repeat.** A Peering relationship with a current problem shows a short "Changes held up —
  see Operations" link; the problem itself is shown only in Operations. Other screens find the problems about their
  own things by kind and reference, not by matching text.

### 2.6 First users, and later ones

Peering delivery (§3) first. Natural later reporters, not part of this work: background work that has failed (the
Background work card's failures), the DAM's media processor being unreachable or a conversion failing repeatedly,
search index reconciliation falling behind.

## 3. Peering delivery reliability

### 3.1 How it works today

Each outbound relationship has a queue (`peering_outbox`), sent strictly in order in batches of up to 100 by
`PeeringDispatcher`. The target applies messages one by one, recording a high-water mark ("applied up to 4812"), and
answers 200 when all are done; anything at or below the mark is skipped on resend. Any failure leaves the batch
queued and waits (1s doubling to 60s, in memory) before trying again. Binary content is pushed first, inside the same
transaction.

What's wrong with that:
1. **Every failure is treated alike.** An unreachable peer, a schema change the target can't apply, and one item
   failing all mean "retry the batch", forever.
2. **One failure holds up everything** for that peer, in order behind it, though most of what's behind doesn't
   depend on it.
3. **Nobody is told** but the log.
4. **Content uploads run inside the queue's transaction**, holding its lock and a database connection for as long
   as the upload takes.
5. **Waiting times are in memory**: a restart forgets them.

### 3.2 Three levels

What goes wrong between a source and a target happens at one of three levels, each covering less than the one
above:

| Level | Covers | Typical causes |
|---|---|---|
| **Peer** | Everything sent to that target | It's down, the network or a gateway is, its hostname changed, it's down for maintenance; or it answers but doesn't let this domain in |
| **Type** | One lent type, and what depends on it | A schema change the target can't apply: it runs an older version, it can no longer hold copies, it already has its own type by that name, a bug |
| **Item** | One item (placeholder or copy), its links and binaries | A momentary failure (a lock timeout, a deadlock, a 500), or one that persists: a value that trips a bug, content that doesn't match its checksum |

Two rules follow:
- **A problem pre-empts what's beneath it, within what it covers.** While the peer can't be reached, nothing is sent
  to it, and no type or item problem is raised for it: they'd only fail for the same reason. While a type is held,
  its items aren't sent, and no item problem is raised for them. When the higher problem clears, what's beneath is
  tried again, and any problem still there shows then.
- **A problem holds only what it covers.** A held type doesn't stop other types; a held item doesn't stop other items
  of its type.

Refusals in practice are rare: lent types follow the source's changes automatically, and the target can't change
them, so a refusal means a real fault, a mismatch between the two servers or a bug, never routine friction. That's
why nothing is ever skipped past: carrying on would build divergence on a fault.

### 3.3 Peer level

**Can't be reached.** No answer, a refused connection, a name that doesn't resolve, a timeout, a TLS failure, or a
502/503/504 from whatever is in front of the target.

- **Nothing else is attempted while it lasts.** The dispatcher stops sending batches to that peer and **probes**
  instead: a cheap signed status request, with growing waits (1s doubling to 5 minutes), stored (§3.8). When a probe
  is answered, delivery resumes where it was.
- **Reported after 5 minutes**, so a blip or a restart of the other side raises nothing: `PeerUnreachable`, "Can't
  reach the warehouse since 10:42; 37 changes waiting", with **what was observed**, since the cause can't be known
  but the observation points at it:

  | Observed | Usually |
  |---|---|
  | Name not found | Its hostname changed, or DNS is broken |
  | Connection refused | It's down |
  | Timed out | A network problem or a firewall |
  | Gateway error (502, 504) | Something in front of it is up, but it isn't |
  | Certificate problem | TLS is misconfigured on one side |

  Action: **Try now**, which probes at once.
- **Down for maintenance.** A target taken down on purpose can say so: while an admin has it in maintenance, it
  answers every peering request 503 with `{until, note}`. The source shows `PeerInMaintenance`, "The warehouse is down
  for maintenance until 14:00", at once (no 5-minute wait), as a notice rather than an alarm, and probes from
  `until`. Setting maintenance is a small addition to the target's Peering screen.

**Not let in.** The target answers, but doesn't recognise this domain's signature (401 after a check of the
relationship), the relationship having been reset or its keys changed on the other side. Reported at once as
`NotRecognised`, pre-empting everything as unreachable does; no actions, since the two admins have to sort it out. A
relationship that has ended (403) isn't a problem: the existing check marks it revoked, as today, and the Peering
screen shows that.

### 3.4 Type level

Schema messages (`TYPE_LENT`, `TYPE_MATERIALIZED`, `TYPE_REACHABLE`, `TYPE_REDEFINED`, `TYPE_WITHDRAWN`,
`LINK_TYPE_LENT`) that the target refuses **hold their type**:

- **What waits:** every later message about that type; items of it, their links and binaries; links whose other end
  is of it; and types that depend on it, its subtypes (copies bring their supertype chain) and link types to it, with
  their own items in turn.
- **What goes on:** everything else.
- **Permanent by nature.** The target has the schema it has; asking again gets the same answer until something
  changes. So it's reported at once, without automatic retries: `TypeHeld`, "Products can't be sent to the warehouse:
  it already has its own type named Product. 412 changes waiting."
- **Guidance by cause**, from the refusal's reason (§3.6): the summary says what kind of fault it is, so the right
  admin acts:

  | Reason | Shown as | Who acts |
  |---|---|---|
  | `UNKNOWN_MESSAGE` | The warehouse runs an older version that can't receive {what} | Its admin: upgrade |
  | `CANT_HOLD_COPIES` | The warehouse can no longer hold copies | Its admin: reinstall copies, or the source: lend as placeholders |
  | `NAME_TAKEN` | The warehouse already has its own type named {name} | Its admin: rename theirs |
  | `NOT_VALID` | The warehouse can't take this change: {text} | Either: the text says what |
  | `FAILED` | The warehouse fails applying this change: {text} | Its admin: a bug to report |

- **Action: Try again**, after the cause is fixed. If it's refused again, it stays held with the new reason. There's
  no skipping a schema change: everything after it would be applied against a schema the target doesn't have.

### 3.5 Item level

Messages about an item (`ITEM_CREATED`, `ITEM_COPIED`, `ITEM_UPDATED`, `ITEM_RECLAIMED`), its links
(`LINK_MADE`, `LINK_REMOVED`) and its binaries (`BINARY_*`, `DERIVED_*`, and their content):

- **First assumed temporary.** Retried automatically, per item, with growing waits (1s doubling to 5 minutes),
  stored. A lock timeout or a momentary 500 clears by itself and nobody hears of it.
- **A problem when it persists**: after 5 attempts over at least 5 minutes, or at once if the target says the refusal
  is definite (a reason other than `FAILED`, §3.6).
- **What waits:** later messages about the same item (order matters per item), and links with it at either end.
- **What goes on:** other items, of its type and others.
- **Grouped, so problems don't multiply.** Items of one type failing for one reason are one problem:
  `ItemsFailing`, "412 Products can't be sent to the warehouse: {reason}", with the first few items named and
  linked. One item failing alone reads "Widget Pro can't be sent…".
- **Action: Try again**, for all of the group. Sending again always sends the item as it is now, since a copy's
  values, a link's names and a binary's description are read when sent; so Try again also covers what an earlier
  draft of this design called Skip it, and there's no separate skip.

### 3.6 What the target answers

To make the levels possible, the target answers **per message**, not for the batch as a whole:

```json
{ "applied": [4812, 4813, 4815],
  "refused": [{ "sequence": 4814, "reason": "NAME_TAKEN", "text": "…already has its own type named Product" }] }
```

- **Each message is applied in its own transaction**, and recorded as applied in the same one. Today applying and
  recording are separate steps, so a crash between them would apply a message twice; and one message failing no
  longer takes others with it.
- **Reasons are codes** (`UNKNOWN_MESSAGE`, `CANT_HOLD_COPIES`, `NAME_TAKEN`, `CONTENT_MISMATCH`, `NOT_VALID`, `FAILED`),
  with text for the admin. `FAILED` is an unexpected exception (a bug or a momentary failure): retried, as item
  failures are; the others are definite. Text names domains, not relationship ids ("from product", not "from source
  '01a2…'"); core's own refusals print the id today, and the target translates them.
- **A message the source shouldn't have sent** (one whose type the target holds as refused) is answered `refused`
  with the type's reason again, without applying it; so even a source that's out of step can't make things worse.

What the target remembers changes accordingly: **which messages it has applied**, not a high-water mark, since
messages now arrive out of sequence (held ones later). It keeps a mark below which everything is applied, plus the
sequences applied above it, compacted as gaps fill. Resends and replays are still skipped, so delivery stays exactly
once.

On the source, each queued message's dependencies are worked out (its type, its item, and for a link both ends):
held ones stay queued, and only what depends on them waits. §3.7 makes those dependencies the scheduler, with files'
bytes as units of their own.

### 3.7 Delivery as a dependency graph, in parallel

Until now delivery has been sequential in three ways: one relationship at a time per node, one batch at a time per
relationship, and a batch's file bytes uploaded inside it, one file after another, within its transaction and locks.
So one large file holds up everything to that peer, and, as each node sends over its relationships in turn, every
other peer too; and a failed upload fails the batch. Step 2 already made delivery dependency-aware (`DeliveryScope`:
what each message touches and needs; the target applies and records each message on its own, so order of arrival
doesn't matter). This section makes the graph the scheduler.

**One model: units with dependencies.** Everything delivered is a *unit*: a change (a message, as now) or a file's
bytes. A unit is **ready** when everything it depends on has arrived, and ready units can go **in parallel**. What
depends on what:

| Unit | Depends on |
|---|---|
| A type's change | the type's earlier changes |
| A change to an item | its type; the item's earlier changes (order per item matters) |
| A link | its link type; both its ends |
| A file link (`BINARY_LINKED`) | the item; the file's bytes |
| A derivation (`DERIVED_LINKED`) | both files' bytes |
| A file's bytes | nothing: immutable and content-addressed, it can go as early as it likes, and twice is harmless |

There's no stream, only the graph: what's not ready waits, and only it. In the case that motivated this: a video with
a tree of renditions, and ten products, at once. The video's files start uploading side by side; each derivation goes
once both its files are there, the video's link to its original once that is; the products go straight away,
needing nothing that's waiting. If an upload fails, only the video and its renditions wait.

**What differs between units is how they travel, not what they are.** Changes are small (bytes, applied in
milliseconds): ready ones are sent many to a request, in order, for efficiency only, and the target applies each on its
own (§3.6). A file is large (up to hours): streamed on its own, asking first whether the target has it (as now), with
no transaction or lock held while it goes.

**Concurrency, bounded at three levels**, each a setting:

| Limit | Default | Why |
|---|---|---|
| Overall, per node | 16 transfers at once | A central domain may send to many peers; their total mustn't eat its threads, connections or bandwidth |
| Per peer | 4 at once | Not to swamp one target |
| Small files | 1 slot per peer kept for files under 10 MB | So a picture never queues behind videos |

The overall limit is shared **fairly**: peers take turns for free slots, so one peer with a backlog can't take them
all. A batch of changes counts as one transfer. In a cluster, nodes share the work through the database (units are
claimed with `FOR UPDATE SKIP LOCKED`, as messages are now); limits are per node, so a cluster's total is nodes ×
the overall limit.

**Failures stay at their levels.** A unit that keeps failing is item-level (§3.5), a file included ("Widget Pro's
picture (1.4 GB) can't be sent: timed out"); bytes the target says don't match their checksum are `CONTENT_MISMATCH`,
definite. A type refused holds everything that depends on it (§3.4); a peer that can't be reached holds everything
to it (§3.3) and doesn't use the others' slots.

**An item arriving isn't shown until it's all there.** Units of an item go in any order; but an item arriving with
many files (a video with twenty renditions) or links shouldn't be shown to users part-way, so the target **withholds
an item that's in flight** until all of it has arrived:

- **The source says when it's complete.** An item's arrival is a *group*: its change, its file links and
  derivations, its links, as queued at the time. Its last unit is `ITEM_SETTLED`, which depends on all the group's
  others, so it's ready only once they've arrived, and needs no counting at the target. The target shows the item
  when that arrives.
- **Withheld means not there for users:** not in search, collections, or others' links; as if it hadn't arrived. Admins
  see it as arriving, on the Peering screen ("3 items arriving from product"), with what they're waiting for.
- **First arrival only.** An item already shown stays shown; what's later added to it (a new rendition) appears when
  it arrives, as a change to anything does. Hiding something people have seen, because more of it is on the way,
  would be worse than showing the new part late.
- **If the group can't complete,** the source has the item-level problem (§3.5: "Widget video's 500px rendition can't
  be sent: timed out"), with Try again; the item stays withheld at the target until it completes, rather than shown
  part-way. The target's Peering screen shows it as arriving since when.
- Placeholders send no files, and their links are read at the source when looked up, so for them a group is just the
  item's change and it settles at once; copies are what this is for.

### 3.8 Stored, so it survives restarts

| Where | What |
|---|---|
| `peering_outbound` | Peer level: `unreachable_since`, `observed`, `next_probe_at`, `maintenance_until`, `maintenance_note`, `not_recognised_since` |
| `peering_held_type` (new) | Type level: relationship, origin type, the refused message, reason, text, since |
| `peering_outbox` | Item level, per message: `next_attempt_at`, `failing_since`, `reason`, `text` (with the existing `attempts`, `last_error`); and what it depends on |
| `peering_content_outbox` (new) | Files' bytes to send, as units (§3.7): relationship, binary, size, attempts, failing since, reason, sent at |
| `peering_inbound` | On the target: the applied set (§3.6), and maintenance `until` and `note` |
| `peering_inbound_refusal` (new) | On the target: what it has refused, by type or item, reason, text, since; cleared when that type or item is next applied |

A restart neither retries everything at once nor forgets that the peer has been unreachable for an hour, and every
node gives the same answer.

### 3.9 Peering's problems

```java
public sealed interface PeeringProblem extends OperationalProblem
        permits PeerUnreachable, PeerInMaintenance, NotRecognised, TypeHeld, ItemsFailing,
                TypesRefusedFrom, ItemsRefusedFrom {}

// On the source: peer level
record PeerUnreachable(PeerRef peer, Instant since, Observed observed, String detail, int waiting) implements PeeringProblem {}
record PeerInMaintenance(PeerRef peer, Instant since, @Nullable Instant until, @Nullable String note, int waiting) implements PeeringProblem {}
record NotRecognised(PeerRef peer, Instant since) implements PeeringProblem {}
// On the source: type and item level
record TypeHeld(PeerRef peer, Instant since, TypeRef type, TypeChange change, Refusal refusal, int waiting) implements PeeringProblem {}
record ItemsFailing(PeerRef peer, Instant since, TypeRef type, Refusal refusal, int items, List<ItemRef> first) implements PeeringProblem {}
// On the target
record TypesRefusedFrom(PeerRef source, Instant since, TypeRef type, Refusal refusal) implements PeeringProblem {}
record ItemsRefusedFrom(PeerRef source, Instant since, TypeRef type, Refusal refusal, int items, List<ItemRef> first) implements PeeringProblem {}

enum Observed { NAME_NOT_FOUND, CONNECTION_REFUSED, TIMED_OUT, GATEWAY_ERROR, CERTIFICATE, OTHER }
record Refusal(Reason reason, String text) {}
enum Reason { UNKNOWN_MESSAGE, CANT_HOLD_COPIES, NAME_TAKEN, CONTENT_MISMATCH, NOT_VALID, FAILED }
enum TypeChange { LENT, REDEFINED, WITHDRAWN }
```

A `…Ref` is an id with the name to show, read when the problem is worked out (`ItemRef(id, label)`), so the screen
links to the thing and names it without a lookup of its own.

| Kind | Level | When | Shown as | Actions |
|---|---|---|---|---|
| `PeerUnreachable` | Peer | Unreachable for 5 min | Can't reach {peer} since {since} ({observed}); {waiting} changes waiting | Try now |
| `PeerInMaintenance` | Peer | It said so | {peer} is down for maintenance until {until}: {note} | Try now |
| `NotRecognised` | Peer | 401 after a check | {peer} doesn't recognise this domain | — |
| `TypeHeld` | Type | Refused | {type} can't be sent to {peer}: {refusal}; {waiting} changes waiting | Try again |
| `ItemsFailing` | Item | Persisting, or definite | {items} {type} can't be sent to {peer}: {refusal} | Try again |
| `TypesRefusedFrom` | Type | Target refused | Refusing {type} from {source}: {refusal} | — |
| `ItemsRefusedFrom` | Item | Target refused, definitely | Refusing {items} {type} from {source}: {refusal} | — |

Keys: the kind with the relationship, plus the type for `TypeHeld`, and the type and reason for the grouped kinds.
Pre-emption (§3.2) is applied in `current()`: while a peer-level kind holds for a peer, that peer's type and item
kinds aren't returned; while `TypeHeld` holds, that type's `ItemsFailing` isn't.

On the target, refusals are shown without actions: it can't resend, but its admin may be the one who can fix the
cause (rename a type, upgrade, reinstall copies).

The Peering screen shows "Changes held up — see Operations" on a relationship with any of these, finding them by
kind and `PeerRef`.

### 3.10 Not in this work

Retrying the target's own outbound work (lookups and searches are synchronous and fail to the admin directly);
TLS; chunked, resumable uploads of files (§3.7 streams each file whole; a large one that fails starts again).

## 4. Order of building

1. **Problems in core**: `OperationalProblem`, `OperationalProblems`, the API, the cluster event, the Problems card
   with the general view, and the sidebar count. Tested with a test area and its own kinds.
2. **Per-message answers** (§3.6): each message applied in its own transaction; refusals with reason codes; the
   target's applied set; messages recording what they depend on. Nothing new on screen yet, but one bad message no
   longer fails its batch.
3. **Peer level** (§3.3): probing, `PeerUnreachable`, `PeerInMaintenance` (with setting maintenance on the target),
   `NotRecognised`, stored.
4. **Type and item levels** (§3.4, §3.5): holding by type and item, retries per item, grouping, Try again; `TypeHeld`,
   `ItemsFailing` and the target's `TypesRefusedFrom` and `ItemsRefusedFrom`, with their own layouts.
5. **Delivery as a dependency graph, in parallel** (§3.7): files' bytes as units of their own, uploaded as soon as
   they're queued and depended on by the changes that need them; a scheduler per peer sending ready units in parallel;
   the overall, per-peer and small-file limits, shared fairly; no uploading inside a batch; items withheld at the
   target until their group settles (`ITEM_SETTLED`).
6. **The Peering screen's pointer.**


**Built (2026-12-20): step 1.** Core `org.ntrloc.graph.problems`: `OperationalProblem`, `ProblemAction`,
`ProblemView`, `OperationalProblems`, `OperationalProblemsService`, `OperationalProblemsController`, `ProblemsChanged`
(the event and its admin-only visibility), `AreaFailed`. Admin UI: `ProblemsDelegate`, the shared `ProblemsModel`
(fetched once, refetched on the event; used by the card and the sidebar), the Problems card first on Operations with
the general view and a layout registry by kind (`views/operations/problems/problemLayouts.js`, empty until peering's
kinds arrive), and the problem count on the sidebar's Operations entry, admins only. Tested with a test area of two
typed kinds (`TestProblems`): `OperationalProblemsIntegrationTest` (API) and `ProblemsUiTest` (card, count, live
updates, actions, an action on a problem resolved meanwhile).

**Built (2026-12-20): step 2.** The wire (`Delivery`): `Outcome(applied, refused)`, `Refused(sequence, reason, text)`,
`Reason` (with `WAITING`, for a message not tried because an earlier one of its batch that it depends on wasn't
applied; unknown reasons read as `FAILED`), `Message.after`, and `Kind.UNKNOWN` (an unknown kind read as such, refused
`UNKNOWN_MESSAGE`). The target (`PeeringReceiverController`): each message applied with its record in one
transaction, answered for one by one, refusals classified (`LentNameTakenException` from `ProxyReceiver` for a lent
type whose name a local type has → `NAME_TAKEN`; a 422 → `CANT_HOLD_COPIES`; validation → `NOT_VALID`; anything else
→ `FAILED`, logged in full), texts naming the source domain. What it has applied: `last_applied_sequence` as a mark
plus `peering_inbound_applied` above it (in the baseline migration), work proportional to the batch.
The source: `DeliveryScope` works out what each queued message touches and needs and chooses a batch around what's
held, with each message's `after`; `PeeringDispatcher` records the outcome, a refused message waiting 1s, doubling,
up to 5 minutes (`peering_outbox.refusal`, `next_attempt_at`) and holding up only what depends on it. A link touches
both its ends, so a held link holds up its ends' later messages too (else an end's removal could overtake it and leave
it failing for ever). Every refusal is retried for now; telling definite refusals from momentary ones, and the
problems, come in step 4. Tests: `DeliveryScopeTest`, `PeeringRelationshipStoreTest` (applied set), and in
`PeeringIntegrationTest`: a lent type whose name the target has is refused `NAME_TAKEN`, held with its items while
another type's arrive, and delivered once the target renames its own; a batch answered message by message (an unknown
kind refused, what depends on it `WAITING`, the rest applied, once).

**Built (2026-12-20): step 3.** Why a peer can't be sent to (`PeerFailure`): unreachable with what was observed (name
not found, connection refused, timed out, gateway error, certificate, other), in maintenance (a 503 carrying
`{maintenance: {until, note}}`), not recognised (401), or ended (403, left to the relationship's check, as before). An
unsigned answer can't say a relationship ended, but a 401 (a target that doesn't know the relationship can't sign), a
gateway's 502/503/504 and a maintenance notice still count. Stored per relationship (`peering_peer_state`, in the
baseline migration), so restarts keep how long it's lasted and when to try next; this replaces the
in-memory relationship backoff. The dispatcher sends nothing to such a peer but a signed status probe when it's due (1s
doubling to 5 minutes; a peer in maintenance, at `until`), and clears the state only once something got through or
nothing was left to send. Problems (`PeeringProblems`, area `peering`): `peer-unreachable` once it's lasted
`ntrloc.peering.unreachable-after` (5 minutes by default), `peer-in-maintenance` at once, `peer-not-recognised` at
once with no actions; Try now probes at once. Each carries the changes waiting. A problem's `severity` (new in the
framework): `ALERT` by default, `NOTICE` for maintenance, shown apart and not counted on the sidebar. The target:
`peering_maintenance`, answered by a filter after response signing, so peers can trust it; set and cleared on its Peering
screen ("Take down for maintenance", with back-at and a note), which also shows, per peer sent to, what's in the way and
the changes waiting; Check now probes too. Tests: `PeerFailureTest`, `PeerStatesTest`, the three cases two-domain in
`PeeringIntegrationTest` (maintenance shown at once as a notice and sent once over; unreachable probed, a problem only
after the threshold, with what was seen, then delivered; a relationship reset at the target, a problem at once), and a
notice in `ProblemsUiTest`.

**Built (2026-12-20): step 4.** On the source, each refused message keeps its reason, text, `refusals` and
`failing_since` (in the baseline migration). A **definite** refusal (any reason but `FAILED`,
`Reason.definite()`) is held with no next attempt, at either level, until an admin's Try again; `FAILED` is tried again
after growing waits (1s doubling to 5 minutes) at either level, and becomes a problem once refused 5 times over at
least `ntrloc.peering.failing-after` (5 minutes by default). That's a change from §3.4, which held type messages
without retries whatever the reason: an unexpected failure applying a schema change (a lock timeout, say) clears by
itself as an item's does, and only a definite answer waits for an admin. What's held holds what depends on it through
`DeliveryScope`, as built in step 2. Problems (`PeeringProblems`): `type-held` per type (keyed by relationship and
type), with guidance by reason and the changes waiting; `items-failing` per type and reason, the first few items
named (labels as this domain shows them), pre-empted by its type being held; both pre-empted by any peer-level state,
reported or not yet; Try again on both resets the group's messages to new, so they go as they are now and are refused
again, with the new reason, if the cause stands. On the target, `peering_inbound_refusal` records each definite refusal
by type or by thing (an item, link or binary), with the type's name here, cleared when that type or thing is next
applied; `type-refused` and `items-refused` (grouped by type and reason) have no actions. Each has its own layout on
the Problems card. Not done, and recorded here: types that depend on a held one (its subtypes, link types to it) aren't
held with it, so each is refused on its own merit and shows its own problem; the target doesn't yet answer a message
about a type it holds as refused with that refusal, without applying (§3.6); the target names refused items by count
only, as it doesn't have them; items are named, not linked, as the admin UI has no item route. Tests: a refusal held,
due again and tried again (`PeeringOutboxTest`); in `PeeringIntegrationTest`, a type whose name the target has held
as `type-held` and `type-refused`, not resent by itself, and delivered on Try again after the rename, clearing both;
items refused for one reason grouped as one `items-failing` naming them, delivered on Try again.
Also in this step, the dispatcher: one relationship failing unexpectedly no longer ends the pass for the others (each
is tried on its own, the failure logged), and a relationship whose delivery takes over 5 seconds is logged, since a
peer slow to answer holds up delivery to the rest on that node.

**Built (2026-12-20): step 5.** *Files as units.* `peering_content_outbox` (in the
baseline migration) holds each file's
bytes to send per relationship, queued with the change that needs them (`PeeringContentOutbox`): claimed by a node for
45 minutes while it sends (`FOR UPDATE SKIP LOCKED`, so another node takes it if this one goes), a rendition's only
once its original's have gone, as the target records one against the other. Each is sent on its own: the target says
whether it lacks the bytes (`content-needed`, one binary) and gets them only then. Bytes that don't match their
description there are `CONTENT_MISMATCH`, held until tried again; a peer that can't be reached, is in maintenance,
doesn't recognise this domain or has ended is the peer's state (§3.3), and the file goes when it's back; anything
else (a timeout part-way, say) is `FAILED`, tried again after growing waits. Files failing join the item-level
problems (`items-failing`, as a file link about its item, with Try again). A change linking a file waits until its
bytes have gone (`DeliveryScope.choose` with the unsent files), holding up what depends on it and nothing else; no
upload happens inside a batch any more. *In parallel.* A dispatch pass is now a scheduler: it offers free slots
(`Transfers`) to accepted relationships in turn, rotating where it starts each pass, and starts on its own virtual
thread a delivery of a relationship's ready changes (one at a time per relationship, across the cluster: the
advisory lock, as before; a batch is one transfer) and its files, one transfer each. Limits are per node:
`ntrloc.peering.transfers` (16), `transfers-per-peer` (4), and `small-file` (10MB): of a peer's slots, one is kept from
files that size or more, so a picture or a batch of changes never queues behind videos. A transfer ending offers its
slot again at once if a peer was turned away for want of one (and a delivery found something to send), so passes
can't chase each other. *Withheld while arriving.* Core: `register_item_withheld` and `WithheldItems` (in the
baseline migration): an item withheld is left out of searches (`ExplicitProjection.withhold`, on for
collection projections, off for a single item read by its id) and of other items' links, and written to as anything
is. On the source, a copy's `ITEM_COPIED` is marked `arriving`, and `ITEM_SETTLED` is queued after its group (what
went with it in the same commit, or with it when its type was first lent: its file links and links), naming the
group's files, so it waits for their bytes and their derivations through `DeliveryScope`, with no counting anywhere.
On the target, a copy arriving for the first time with `arriving` is withheld; `ITEM_SETTLED` shows it (as does its
reclaim). A source that doesn't mark it gets its copies shown at once, so none waits for what won't come; renditions
made later aren't in the group, and appear as they arrive. The target's Peering screen says, per relationship, how
many items are arriving and since when. Not done, and recorded here: a target older than this refuses `ITEM_SETTLED`
as `UNKNOWN_MESSAGE` (peers don't yet say which version they run, so the source can't hold it back); the target says
how many are arriving, not what each waits for (the source has that, as its problem); counts outside searches
(schema usage counts, say) still include withheld items. Tests: `TransfersTest` (the overall, per-peer and small-file
limits); `PeeringContentOutboxTest` (queued once, claimed by one sender, held or waiting its time when refused, small
only when that's the slot, a rendition after its original); `DeliveryScopeTest` (a file link waits for its bytes; an
item settles only after its group, its file's bytes and their derivations); `PeeringOutboxTest` (`ITEM_SETTLED`
names its group's files); in `PeeringIntegrationTest`, a peer that takes connections and never answers holds up
nothing sent to another, and a withheld item isn't found or followed to until shown, but is read by its id. Copies
(the target holding them) aren't in the core's tests; they were checked live: a product's cover image and its three
renditions sent as four transfers, and the copies withheld at the warehouse until all of each had arrived.

**Built (2026-12-20): step 6.** Each relationship on the Peering screen carries a pointer to its problems
(`PeeringAdminController.ProblemsPointer`: how many alerts and notices, and the first alert's summary), worked out from
`PeeringProblems.current()` by the problem's peer, so pre-emption holds here as on the Problems card. The screen says
only alerts: on a relationship sent to, "Changes held up: <summary> (and N more). See it on Operations"; on one
received from, "Changes refused here: …". Where the delivery line already says what's wrong (the peer can't be
reached, or doesn't recognise this domain), it adds only the link; a notice (down for maintenance) is said by the
delivery line and isn't pointed to. The link opens Operations with `?peer=<relationship>`, and the Problems card marks
that relationship's problems and scrolls to the first. Tests: in `PeeringIntegrationTest`, the name clash's pointer on
both sides, and none once it's cleared; in `ProblemsUiTest`, a relationship's problems marked when pointed at, others
not (a test kind bound to a peer, `TestProblems.PeerHeld`).

Each step leaves peering working. Step 3 handles the most common case (a peer down); step 4, the worst (a fault
blocking everything, unseen); step 5, the slowest (a large file holding up everyone).
