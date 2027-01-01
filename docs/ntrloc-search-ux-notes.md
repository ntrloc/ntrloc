# ntrloc Search UX — Working Notes

Status: working notes, started 2026-12-27, written up as the discussion goes. Expect revision.

Related: `ntrloc-projection-summary-2.md` and `ntrloc-projection-traversal-summary.md` (what the backend can answer),
`ntrloc-faceting-refinements.md`, `ui-development-goals.md`.

Each point is marked **Agreed**, **Proposed** (raised, not yet settled) or **Open**.

---

## 1. Why this matters most

**Agreed.** In every comparable system (digital asset management systems especially, but not only those), the most
visible failure was not the backend, though those backends weren't good either. It was how a user searches, refines,
reads results and moves between related items. Users retrieve far more often than they create or edit, so search is,
in practice, what they experience as the product. ntrloc has to be the best at it.

## 2. The pattern to avoid: search as a linear process

**Agreed.** The root objection: traditional search is **too linear** — search, review results, view one item, follow
a link — and people don't think that way. (Neither the user nor the users at their previous employer did.) Information
science says the same: in Marcia Bates's "berrypicking" model (1989), the question changes as results come in, people
collect useful items all along the way rather than from one final result set, and they move between searching,
browsing and following references in whatever order the material suggests. A linear design treats each such move as
a step back. Changing your mind isn't the exception; it's most of the process. Following a link is often the start of
a new search ("what else is this contributor credited on?"), not just a look at details.

The usual design is four separate screens, each replacing the last:

```
search criteria  --go-->  results  --click one-->  one item's details  --follow a link-->  a related item's details
                 <--------         <------------                        <----------------
                              every step back: "the user changes their mind"
```

What it costs:

1. **Changing your mind is always a round trip.** Each step back goes back to an earlier screen, often to a reset
   scroll position or a re-run search. The most common move, adjusting the criteria a little and looking again, goes
   through the most expensive transition.
2. **You only ever see one stage.** Criteria are hidden while reading results; results are hidden while reading an
   item. So you can't tell which criterion produced what you're looking at, or compare an item with the others it
   was found among.
3. **The criteria screen asks for everything up front.** You have to guess which filters matter before seeing a
   result, rather than narrowing based on what comes back.
4. **Following links builds an invisible path.** Item, then related item, then *its* related item leaves only the
   browser's Back button: no view of how you got there, no quick way back to the third step.
5. **It treats items as a list with details hanging off them.** Related items are links to elsewhere, never part of
   what you search, even when the link itself means something (a contributor's role on a product, whether a cover
   is approved).

## 3. Precedent: berrypicking and exploratory search

**Background** (worth citing in ntrloc's own documentation). Summarized from memory: check against the sources before
quoting them.

Bates (1989) argued that search interfaces of the day offered one technique, a directed query against an index,
while researchers actually use many, and that an interface should support all of them as first-class moves and let
people switch between them freely, keeping what they've gathered as they go. The techniques she listed, and what each
means in ntrloc:

| Technique | What it is | In ntrloc |
|---|---|---|
| Footnote chasing (backward chaining) | Follow an item's references to what it cites | Follow a link from one side |
| Citation searching (forward chaining) | Find what cites an item | Follow the same link from the other side; links are two-sided (a product's `contributors`, a contributor's `products`) |
| Journal run | Read through a related run once you've found a good source | Browse the set an item belongs to: all products of a contributor, all items sharing a property value |
| Area scanning | Browse what's shelved nearby | Browse items *near* one: sharing its type, property values or links, without writing a query |
| Subject searching | Search bibliographies and indexes by subject | Filter by properties and facets |
| Author searching | "What else has this person written?" | A search that starts from a link: "what else is this contributor credited on?" |

The clearest single guideline against §2's linear pattern: **switching technique must not lose what the user has
gathered.**

Bates (1990) distinguished levels of search activity (moves, tactics, stratagems, strategies) and degrees of system
involvement, from none to fully automatic, and argued many users want the system to suggest and assist at each level
rather than take over.

Later work in the same direction: Pirolli and Card's information foraging theory, and Marchionini's exploratory
search, which separates looking something up from learning and investigating, the latter needing iterative, browsable
interfaces.

**Anomalous state of knowledge** (Belkin, Oddy and Brooks). People search because their knowledge has a gap, and
by definition they can't fully describe what would fill it; systems built on "specify your need" rest on a
contradiction. Berrypicking describes the same thing as a process. §10 builds on it.

**Information scent** (Pirolli and Card). Searchers forage like animals: they judge from cues whether a path is worth
following, follow the strongest scent, and leave a patch when it stops paying off compared with moving to another.
*Scent* is those cues: what a label, a snippet or a thumbnail says about what lies down a path *before* the user
commits to it. Two corollaries: scent **fades** when a page fills with weak matches, and the user gives up or moves
on; and the **cost of switching patches** shapes behaviour: the cheaper it is to leave and come back, the more freely
people explore. How the prototype already gives off scent is in §12.

Part of why it fits (the user, partly pinned down): other systems *have* scent, but only as a hint that *maybe*
there's a trail, behind several disconnected screens (the linear pattern of §2), and the user has to follow it by hand,
which is extremely time-consuming. Users have lavished praise for cutting three clicks to one; cutting them to zero is
the goal. ntrloc's projections can bring the end of the trail onto the result itself. **Open:** the rest of what the
term captures for the user, still to pin down.

Sources:

- Bates, M. J. (1989). The design of browsing and berrypicking techniques for the online search interface. *Online
  Review*, 13(5), 407–424.
- Bates, M. J. (1990). Where should the person stop and the information search interface start? *Information
  Processing & Management*, 26(5), 575–591.
- Belkin, N. J., Oddy, R. N., & Brooks, H. M. (1982). ASK for information retrieval: Part I. Background and theory.
  *Journal of Documentation*, 38(2), 61–71.
- Pirolli, P., & Card, S. (1999). Information foraging. *Psychological Review*, 106(4), 643–675.
- Marchionini, G. (2006). Exploratory search: From finding to understanding. *Communications of the ACM*, 49(4),
  41–46.

## 4. Links are searchable, not just browsable

**Agreed; a marquee feature.** A user should be able to search *through* links, by what is linked and by the link's
own properties: "products where a contributor is credited as Translator", "covers whose product is embargoed",
"contributors with a product published this year". This is one of the most obvious things a user wants, and no system
the user has seen does it. At a previous employer, the DAM's inability to do this forced a separate sidecar
system and UI just to simulate it, and its users despised the DAM for that reason.

The backend already goes some of the way (the projection engine searches across links and across types); the UI
has to make it as direct as filtering on an item's own properties. **Filtering** through links isn't there yet: see
§15 (2026-12-31).

## 5. What the UI needs from the backend

**Proposed.** Fixing search is not only front-end work. The interactions that avoid §2 need the server to support:

- **Cheap refinement.** If changing one filter means a slow round trip, the UI has to discourage it and the
  criteria-then-results pattern comes back. Live refinement needs fast queries and counts for each filter value,
  recomputed as filters change.
- **Stable result sets.** Comparing, going back, and opening several items only work if a result set and its order
  don't shift underneath.
- **Searching through links** (§4), at the same speed as searching an item's own properties.
- **Access filtering without slowing anything.** Every read is filtered by access; that can't make refinement sluggish
  or let counts disagree with the results.

As the design develops, check each interaction against what the projection API can answer cheaply.

## 6. Anatomy of a search

**Agreed** (2026-12-27). One search is one container, its parts held together (§10's second principle):

```
+--------------------------------------------------------------------+
|  WHAT I'M LOOKING FOR                                              |
|    Filtering criteria            |  Faceting criteria              |
|    (known in advance)            |  (decided in the moment)        |
|--------------------------------------------------------------------|
|  WHAT I NEED TO SEE                                                |
|    Projected fields / linked items                                 |
|--------------------------------------------------------------------|
|  THE ACTUAL RESULTS                                                |
|    [result]  [result]  [result]  ...                               |
+--------------------------------------------------------------------+
```

- **What I'm looking for**, split by *when the user decides*:
  - **Filtering criteria are known in advance**: the intent the user brings ("Hardcovers", "products by Daniel Reyes").
  - **Faceting criteria are decided in the moment**: refinements chosen after seeing what came back ("two of these are
    embargoed; drop those").

  That split is berrypicking (§3) in miniature: the filter is the question the user arrived with, the facets are how the
  question changes as results come in. A linear design has only the first kind, so every in-the-moment refinement
  means going back to the criteria.

  **The split describes the user's mind, not the screen.** To the user, filters and facets aren't two separate things
  but complementary actions that together make up "here's my search criteria". So the UI presents **one set of
  criteria**: each criterion can be typed in when the value is known, or picked from its values *with counts* when
  the user would rather see what's there. Never two modes ("search", then "add facets"). See §7.
- **What I need to see**: projected fields and linked items, the shape of each result. Which properties show, and
  which linked items show *on the result itself*, with their link properties: "Kitchen Garden Year — Mei Lin Zhou
  (Author), Jonas Weber (Photographer); cover approved", without opening or expanding anything. This is part of the
  search, not a display setting; it answers both case studies' gaps (fields dumped wholesale in §8, links without
  their meaning in §9). The projection engine already returns linked items with a result.
- **The actual results.**

**Agreed:** a criterion's values show counts ("Format: Hardcover (4) · Paperback (2) · Ebook (1) · Audiobook (1)"),
recomputed as the other criteria change. **Settled:** there is no filter/facet line in the UI to promote or demote
across (above).

**Agreed: criteria reach through links** (products by their contributors' role or nationality, by whether their
cover is approved): §4 applied to the criteria. The 2012 system (§7) never needed this because its data was
denormalized ("publication" was simply a field on every article); avoiding that denormalization is exactly what
ntrloc's linked items and projections are for, so criteria must follow links at query time.

**Proposed** starting points (the design itself is **Open**: no picture of it yet):

- **A criterion's subject can be a path**, not just one of the item's own properties. The category pipeline editor's
  subject picker already does this for admins ("linked item: contributors → property: name", "link: contributors →
  link property: role"): the idea is proven, though search needs its own, everyday-user UI.
- **Many-valued links need a quantifier**: "contributor role is Translator" most likely means *at least one*
  contributor; "all" and "at least N" exist in the pipeline vocabulary too. To settle.
- **Counts count results, not links**: "Translator (1)" is one product, however many translators it has.
- **The path shouldn't feel like a path.** Users think "role" or "contributor's nationality", not "step into a link,
  then a property" (§7's lesson: don't let the mechanism get in the way).
- **Counts through links are §5's hardest case** (cheap refinement, recomputed as criteria change): check early what
  the projection engine can answer.

## 7. Case study: a design that worked (c. 2012)

**Agreed** (2026-12-27). An article-search system the user built around 2010–2012, as tech lead for digital asset
management in magazine publishing. Its users were mostly internal researchers finding the company's previously
published articles on a range of topics: much the population Bates studied (§3). They held it in extremely high
regard, and it went out of its way to streamline search. The interface before it
split searching into "search with specific, known criteria" and "then append further facets and filters"; the user's
view was that those are not two things to a user but complementary actions that together make up the search criteria.
The goal: stop the UI getting in people's way and let them get to the point.

What it did:

1. **Criteria as rows, added as needed.** "All Text: business", then "Publication: …", with **Add row** and a remove
   button per row, instead of a form of every field.
2. **One kind of criterion, typed or picked.** A row's values could be picked from a list showing how many results
   each would give *within the current search*. The facet lived inside the criteria row: no separate faceting step.
3. **Criteria, results and the open item on one screen.** Criteria at top left, the results list directly beneath,
   the selected article in full on the right. Reading an item didn't replace the results; the current one was just
   highlighted in the list. §2's four screens became one.
4. **No "simple search" vs "advanced search".** It was just search (§10.6).

What it didn't need, and ntrloc does: choosing what each result shows (§6's "what I need to see"; results were
fixed to title, publication and date), and links: it searched one kind of thing.

## 8. Case study: the admin UI's search screen

**Agreed** (2026-12-27). The admin UI's Search screen was built as a stopgap, and it falls into most of §2's traps
anyway: a measure of how easy they are to fall into. As seen on the seed data (Product / Contributor / Cover):

1. **Type first, as a wall.** A pane shows one item type, chosen before anything else. "Everything related to *The
   Salt Road*" can't be asked without three panes and joining them up in your head.
2. **Criteria, then Search.** Type, properties, sort, filter and page size are chosen first; nothing happens until
   **Search** is pressed. The criteria screen, shrunk to a toolbar.
3. **One filter, on the item's own fields only.** A single property / operator / value, from the type's own
   properties. Nothing through links ("products with a Translator", "products whose cover isn't approved") although
   the backend can answer it.
4. **No sense of the shape of the results.** No counts or facets.
5. **Fields, not relationships.** Each card lists every property (`embargoed false` included) and gives no hint of
   the item's cover, contributors or sibling editions; those appear only on opening the item.
6. **Opening an item goes a step deeper**, and following a link from there goes deeper still.
7. **Destructive actions among the results** (a delete button on every card): a list of records to manage, not a
   space to explore.

8. **Criteria can disagree with the results.** Editing a criterion without pressing Search leaves the toolbar
   showing criteria that didn't produce the results below (seen: "format Equals Hardcover" over all eight products,
   Paperback, Ebook and Audiobook included), with nothing marking the mismatch.

What it got right, conceptually, and should be kept (§10):

- **Many searches at once.** Not one search, as most systems have, but as many as the user wants, each its own pane,
  side by side.
- **Each search's criteria sit with its results**, in the same pane.

Each pane is still a small linear search, though (points 1–6).

## 9. Case study: the Inventory canvas

**Agreed** (2026-12-27). The user loves the canvas, though it isn't where it needs to be yet. Where it shines:

1. **Showing relationships visually.** Items on the canvas, joined by labelled links (seen: *Kitchen Garden Year*
   with its two contributors).
2. **Gathering and linking**, which is supremely useful for create/edit. Not the focus here yet, but the reference
   point for when that discussion comes.

Why that works, against §2 and §3:

- **The path is visible.** Following links leaves a picture rather than an invisible path.
- **Following a link doesn't go anywhere.** "Show what's linked" adds the related items beside the item: Bates's
  footnote chasing, in place.
- **It's a place to gather.** Items stay on the canvas while the user keeps searching: berrypicking's "collect as you go".

**Proposed** gaps, as far as search goes:

- **The search feeding it is the same linear search** as the Search screen (type first, one filter, press Search).
- **Links show their name, not their meaning.** Both edges read "contributors"; that one contributor is the Author and
  the other the Photographer shows only on inspecting each link.
- **The canvas can't itself be searched or filtered**, and doesn't keep how items got there (which search, which link).
- **Expanding a link adds every linked item at once**: fine for two contributors, a flood for a contributor with
  hundreds of products.

## 10. Principles

**The thread through all of them** (agreed 2026-12-27): it's the unknown that poses the greatest barrier to discovery,
or rather a system that makes the user state the unknown before it will help. People search *because* their
knowledge has a gap, so they can't describe what fills it (Belkin's anomalous state of knowledge, §3). The design job:
**let users move from what they know toward what they don't, one visible step at a time, never asking them to state
the unknown up front.** Each principle below turns something the user doesn't know into something they can see:

| What the user doesn't know | What turns it into something they can see |
|---|---|
| Which values exist, and how many items have each | Counts beside values (§6, §7) |
| What's down a path | Scent: colours, images, linked mini-tiles (§3, §12) |
| The thing's name, though they know its neighbour | Links, followed by hand or used as criteria (principle 8) |
| Which approach will work | Many searches side by side, nothing thrown away (principles 1, 4) |
| Whether these results still match what they asked for | Stale results marked (principle 2) |
| What they're looking at, without opening it | Zero clicks: the trail on the tile (principle 5) |

**Agreed.**

1. **Many searches at once.** A user can create and run as many searches as they want, side by side, never one search
   that each new query replaces.
2. **Never separate search results from search criteria.** A search's criteria and its results are held together
   "with super glue": always shown together, never a criteria screen left behind for a results screen. (And what's
   shown as the criteria should be what produced the results on screen: see §8, point 8.)
3. **One set of criteria, never modes.** Criteria known in advance and refinements decided in the moment are
   complementary parts of one search, entered the same way (typed, or picked from values with counts), never a
   "search" step followed by a separate "refine" step (§6, §7).
4. **The canvas is the workspace; each search holds its own context.** The canvas organizes nothing on the user's
   behalf: it's room to work in. Everything about a search lives in its node: type, criteria, display choices, sort,
   page size, page, so several searches, even of the same type, can each be shaped differently without affecting
   the others. (Seen in the prototype, §12.)
5. **Bring the trail to the user: zero clicks.** Where a result hints that something worth knowing lies down a link,
   show it on the result rather than making the user go and look. Every click saved is felt: three to one earns
   praise; three to zero is the goal (§3, information scent).
6. **Keep the simple stuff simple; make the hard stuff possible.** Searches range from a straightforward lookup to a
   convoluted investigation (§3's lookup vs exploratory search), and all of them have a goal. The hard cases must not
   tax the easy ones. Proposed: one UI that grows with the search, a lookup being an investigation with fewer rows,
   never a separate "simple" and "advanced" search (that would be a mode, against principle 3); the 2012 system
   (§7) had no such split. The prototype makes the simplest lookups a little heavy today; that's noted, not yet a
   concern: there are several ways to make easy things fast, such as search templates (§13). A maximized search
   (§12, lesson 17) is the familiar single-view search page, with the canvas still there for when it's needed: the
   same search, not a separate screen or mode.
7. **Not complex by construction: few, simple building blocks.** The system offers building blocks through which
   complex things can be achieved, but the blocks themselves are neither complex nor many, and each serves a clear,
   understandable purpose. Complexity is organic: it grows for an individual user, in an individual context, as
   their needs require. Proposed test for anything new: can it be made from the blocks already there before adding
   another? (In the prototype the blocks are a search node, a criterion row, a display choice, a link; criteria
   through links, templates and following a trail may all turn out to be compositions of them.)
8. **The way in is rarely the goal: users start from what they know.** The user's own example, in the prototype: the
   goal was to do something with a contributor, but nobody could give their name, only that they had illustrated a
   certain product. So: search products, find the product, find its illustrator among its linked contributors, pull
   them out, and carry on. The search was of products; the goal was a contributor; the route went through a link
   because the information was incomplete, which it usually is. The UI must make the route cheap whichever type the
   user has to start from, and let them arrive at the type they actually want without starting over. Two routes for
   this case: following the trail by hand (pulling out the linked contributor, §12 lesson 15, built), and criteria
   through links ("contributors who illustrated a product whose title contains …", §6, still open).
9. **Economy of motion** (a drumming term the user brought in). Every stroke with the least movement: sticks low, the
   rebound doing the return, nothing moving that needn't. The result is speed, endurance and control, and playing
   relaxed. In the UI, a stroke is a click, a drag, a screen change, or a line the eye has to trace. Zero clicks
   (principle 5) is economy of motion for the hands; grouping a link's items behind one line is economy for the eyes
   (§12); collapse and restore are the rebound: the system brings the user back, they don't rebuild. Wasted motion
   tires users the way it tires drummers: small each time, heavy over a day of searching. A test for any design choice:
   what's the least motion that gets this done?
10. **Power must be harnessed.** What the canvas exposes is some of the system's *real* power, but a UI can be
    completely accurate and immensely powerful and still leave a negative impression if the power costs ease of use:
    then it's more annoying than helpful. Power is only effective when harnessed (principles 6, 7, 9).

## 11. Item type colours

**Agreed** (2026-12-27): item types get color-coded labels. Users value these colors and labels far more than the user would
have believed without seeing it first-hand. After a little use, colour is read faster than text: a coloured type
label lets someone spot "that's a Cover" across a screen of results without reading it.

- **One colour per type, the same everywhere**: search cards, result tiles, linked items, the admin canvas. The value
  is in the consistency.
- **Colour with the label, never instead of it**: the type name stays on the coloured label (colour-blind users, and
  before the colours are learned).

**Proposed:** an automatic, stable colour per type by default, which an admin can override in the schema. **Open:**
whether to do both, or only one.

## 12. Prototype: the search canvas (tracer bullet)

**Status** (2026-12-27): a quick-and-dirty experiment in the default UI (`ntrloc-default-ui/src/views/search-canvas/`),
built to try ideas by feel before settling the right way. No tests and not official; lessons are pinned down here,
then made official. The user's verdict so far: "already feeling very compelling".

**The idea.** The same kind of infinite canvas as the admin Inventory screen, with searches as nodes in their own right
(for now). "+ New search" adds a card holding only its criteria; **Go** widens the same card to the right and the
results fill it, the criteria staying as its left column. Criteria and results are physically one object (§10.2).

What it established, each **Agreed** in the session unless marked:

1. **Many searches side by side work** as cards on a canvas: dragged by their title bars, brought to the front on
   click, closed independently.
2. **Criteria rows with value counts** (§7's lesson) work over the projection API's facets: clicking a row's value
   lists the property's values with counts under the other criteria ("Hardcover 4, Paperback 2…"); type or pick.
   **Picking is a checklist, and it runs straight away** (2026-12-29): each tick or untick re-runs the search, no Go
   needed, and the list stays open for more, until a click outside the row or Escape (never closed by losing focus,
   which a re-run can cause). **Several picked values mean any of them** ("format is Ebook or
   Audiobook"; with "is not", none of them), shown as chips in the row, each with a ✕ that also re-runs. A typed value
   still waits for Go (the user may not be done typing) and replaces any picks; booleans run on selection too.
3. **Stale results are marked, not hidden.** Editing criteria after Go dims the results under "The criteria have
   changed: press Go to see their results", so a card never presents criteria that didn't produce its results (§8,
   point 8).
4. **Type colours on result tiles and linked items, not on search cards.** A tile has a header band in its type's
   colour; each linked item's mini-tile has its own. Search cards keep a plain title bar (the user's call: the colour
   belongs to the items, not the search). Automatic colours for now (§11).
5. **Tiles share the criteria panel's background**, so a card reads as one object.
6. **"What I need to see" is a Display menu** above the results: a checkbox tree of the type's properties, then each
   link with, nested under it, the link's own properties (marked "link") and the linked items' properties, plus an
   "image" toggle at each level. **It applies instantly, without Go**: it changes how results look, not which items
   match, so criteria and results stay in step.
7. **A result tile:** its type band, its image, its label, its properties as label/value rows, then each link's
   items as **nested mini-tiles**, each with its own type band, image, label (or chosen properties), and the link's
   own properties in the accent colour ("role Translator", "approved true"): what the link says, kept visibly apart
   from what the item is.
8. **Uniform columns, sized by the widest tile.** Columns are as wide as the widest tile's natural width, as many as
   fit, with leftover space shared; rows are as tall as their tallest tile. The natural width counts only up to about
   380px, and values wrap at about 26em, so a long biography or a row of linked items wraps rather than widening every
   column. (Measured in the browser: CSS alone can't size wrapping columns from their content.)
9. **The card is resizable** by a corner grip; tiles reflow as it changes.
10. **The wheel scrolls a card only once it's selected:** clicking a card selects it (outlined), and over it the wheel
    scrolls its results; clicking the background deselects it, and the wheel pans the canvas everywhere again.
    Scrolling whatever happened to be under the pointer made panning across a canvas full of results erratic.
    Dropdowns scroll themselves; Ctrl/⌘+wheel zooms everywhere.
11. **Paging lives inside the card:** a fixed toolbar (Display, page size, sort) and a fixed pager ("‹ Page [n] of N ›"),
    with only the tiles scrolling between them. **Paging and page size reuse the criteria the results came from**, never
    edits not yet run: they change which slice of the same results is shown, not the search. **Sort** is one property
    plus ascending/descending, or the default order; changing it reloads from page 1, and a new Go of the same type
    keeps it.
12. **Images matter.** Display images (generated cover artwork and stylised headshots, as each type's display binary)
    on result tiles and inside linked mini-tiles make a result recognisable at a glance: a Product tile shows its
    cover and its people without opening anything.
13. **Every value list gives its counts**, booleans included ("true (1)", "false (7)"); a list without counts
    felt wrong straight away.
14. **Much of what worked is information scent** (§3): cues that say what's down a path before taking it. Counts beside
    values say how much lies behind each and warn off empty ones; type colours and images say what a thing is at a
    glance; linked mini-tiles ("Mei Lin Zhou, Author", with her face) show the next trail worth following. **The gap:**
    the tiles show trails the user can't yet *follow*: there's no way to go from a linked item into a new search (this
    contributor → their other products) as a new card, which is Bates's berrypicking move. And the canvas keeps the
    cost of switching patches low: an old search stays where it was left. (Partly closed by 15–16: a trail can now be
    followed item by item; following one into a new *search* is still to come.)
15. **Any tile can be pulled out onto the canvas** by drag and drop: a result, or a linked item inside one, becomes an
    **item node** of its own where it's dropped, with its own Display menu. A result keeps the way its search showed
    it; a linked item (one hop deep inside a result, so without links of its own) loads in full and starts from its
    type's default display. Tiles in item nodes can be pulled out too, so a trail can be followed as far as it goes:
    contributor → their product → its cover, each a node, nothing left behind. Pulling copies; an item node is a
    snapshot. Made of existing blocks (node frame, tile, Display menu): only the drag and the drop were new (§10.7).
16. **It feels natural, and that matters.** The user's reaction: "as a user, I feel like I should be able to do this.
    Since I can, I have a viscerally positive response." Pulling a linked item out is what users expect to be able to
    do with something they can see; the user admits bias but takes the response as a good sign. Worth confirming
    with other users when there are some to ask.
17. **A search can be maximized** from its title bar (icon, or double-click), like a window: it covers the canvas's
    viewport at full scale whatever the zoom, the canvas holds still (no pan, no zoom), and the wheel scrolls its
    results. Restore returns it exactly to its place and size on the canvas, which maximizing never changed. For when
    one search needs the room, without leaving the workspace.
18. **Collapsed and expanded: two forms of the same item** (the user's mockup, 2026-12-29; an experiment, details still
    open). A broken-out item node has an expand/collapse icon in its header. **Expand** breaks the links its Display
    shows out onto the canvas: each linked item a node of its own (movable, with its own Display, expandable in turn),
    joined by a line labelled at each end with the link's name from that end ("contributors" / "products") and, midway,
    with the **link's properties** ("role: Translator"): they belong to the link, so on the line is the only place
    they make sense once the linked item is a node of its own (one contributor may have a different role on each
    product). **Expanding from there adds only what isn't already shown:** a linked item already on the canvas is joined
    to, not repeated, and a link already drawn isn't drawn again. **Collapse** gathers back what the expansion broke out,
    including anything those nodes in turn broke out, and the nested tiles return. New nodes stack in a column to the
    right by their real heights, until moved by hand. The lines are also the answer to "where did this node come
    from?" (lesson 15's open question).
19. **Expanding groups by link** (the user's second mockup, 2026-12-29): one line per *link*, not per linked item. A
    link's linked items not yet on the canvas break out together as one **group** node, moving as one, behind a single
    line labelled only with the link's two names; each tile in it is one link, so its link properties ("role:
    Translator") sit on the tile again, as when nested. A link that would give a group of one breaks out as a plain
    item node instead, its properties on its line ("a group of one has no value", for now). Fewer lines to trace:
    economy of motion (§10.9). Tiles in a group can be pulled out as nodes of their own; expanding from within a
    group is for later. A group has **its own Display menu** (image, the link's properties, the linked items'
    properties), starting from what the expanded item showed of that link, so the user can adjust what the linked
    items present a step at a time, **including the linked items' own links** (a contributor's products, each with
    its role), nested in each tile as in a search result; the group loads its items in full the first time one is
    chosen. A group also behaves like a search's results: **uniform columns** sized by its widest tile, a **resize
    grip**, and **select-to-scroll** (lesson 10). It opens wide enough for up to three columns and as tall as needed up
    to a limit. **Closing an expanded item removes what it broke out**, groups included, as collapsing would.
    **Open:** what happens to a linked item already on the canvas (for now: left out of the group
    and joined by its own line), so a pulled-out tile can appear both in its group and as a node.

20. **An item node is one frame, its type colour as its title bar** (the user's mockup, 2026-12-29): the type band is
    the header and drag handle, with expand/collapse and close on a translucent black panel so they stay visible on
    any type colour; the item's label sits beside its Display menu on the first row, then its image, properties and
    links, with no tile nested inside the node. Groups keep their black frame (a group isn't an item); search nodes are
    unchanged. And all canvas text is the browser's default size, for consistency, at least to start with.

**Proposed / not yet tried:** whether an item node should show where it came from (a line back to its source node); criteria through links (§6, still open); persisting the canvas; placing new cards so
they don't overlap; OR as well as AND; paging past 50 results; a leaner default Display (a fully shown tile is tall);
signing back in when a session expires (today the calls just fail).

## 13. Still to come

**Open.** "There's a lot more to it than that": the discussion continues, with screenshots, from here.

**Creates: a create node** (discussion opened 2026-12-29; less settled than reads, explored by feel). Creates are for
any user. Like a search node, a create node is a container, not an item: it holds in-flight items, submitted together
as one mutation request (all or nothing), so several items can eventually be created at once. Links to existing items
are made by dropping a search result or linked item onto a draft: the existing item joins the node as a reference tile
(option (b); not lines out to the canvas), so the request and everything it touches stay together, as criteria and
results do. Guidance from `/api/mutation/validate` shows beside each field and link what's still needed. **Why a node
of its own:** a user in the middle of a complicated create, interrupted with a request to create something else "really
quick", opens another create node, makes the quick item, and returns to the first with nothing lost. **Open:** whether
the same container later holds edits too (which would suggest a more general name), and what happens after Create.

**Tracer bullet built** (2026-12-29): "+ New item" opens a create node: a type, then one draft (a tile in its type's
colour marked "(new)") with each property as a shared-control field (text, number, date, list, switch) and, for each
link, a dashed drop zone. Dropping a search result or linked item of an accepted type adds it as a reference tile with
the link's own properties as fields. The draft is checked after each pause in editing; each requirement's reason shows
beside its field or link ("'title' is required for a Cover", "a Cover needs exactly 1 through 'product'"), and Create
stays disabled until the request is ready. Create sends one request; the new item appears on the canvas beside the
node, loaded in full, and the node empties, ready for the next (one answer to "what happens after Create", to try).
Several create nodes keep their drafts apart, so an interruption costs nothing.

**Several items, linked: a canvas within the canvas** (worked out from the user's wireframes, 2026-12-30). The create
node becomes a canvas of its own. "+ Add item" adds a new item as a tile, its type chosen in its header; existing items
are dragged in from a search or the canvas and become tiles too. Items are *exploded*, not grouped: one tile per item
and one line per link, so nothing shows twice (grouping would show a product inside its cover and the cover inside the
product). A link is made by clicking "+ Link contributors" on a tile: an arrow follows the pointer, the tiles that
could be its far end light up and the rest dim, and a click on one makes the link (Escape cancels). Rejected for
making links: ports on tiles (an admin-tool idiom) and dragging one tile onto another (it moves things, and it isn't
obvious). Each link's properties are edited in a box on its line, where it's also removed: the property belongs to the
link, not to either end. **Why this matters beyond creates:** once existing items sit beside new ones, a create is just
the case where every item is new; the same node, the same gestures and the line-box are how links between existing
items would be edited. The node is really a workspace for one change, sent as the difference from how things are
(open: which existing links to show, how pending changes look, and noticing someone else's change meanwhile).
**Tracer bullet built** (2026-12-30): as above; reasons show on the tile they're about; making a link pushes tiles
apart until every link's box fits between its ends; existing items keep what they showed and get their own Display
menu. After Create the node goes and only the *new* items go onto the canvas where it was, collapsed, what they're linked
to nested in them (expanding breaks it out as usual): existing items aren't shown again, since they weren't what was
made.

**Keep the change set, drop the container** (2026-12-30). The create node works for creates but not for edits, nor for
creating and editing together: an existing item already has a place (the canvas, a search, a group), and making the
user move it into a box before changing it is backwards. What the create node got right is the *change set*: the
totality of what's being changed (this is new, that is new, they're linked, this new thing is linked to that existing
one, that one's title is corrected) is visible, and it's all saved or all cancelled. So the change set belongs to the
canvas, not to a node: items are edited where they're seen, new items appear on the canvas as draft nodes, links are
made between any nodes with the same click-to-link gesture, every pending change is marked where it is, and one quiet
summary (only while something's pending: "3 changes · Save · Discard") saves them all as one mutation. **The change set
is implicit:** editing one property on one item and saving it must not demand any handling of a change set; the user
mostly never notices one. Handling it directly is rare, and amounts to **suspend edit / resume edit**: set everything
pending aside (an interruption gets a clean canvas), and bring it back later. Another case of keeping the simple stuff
simple and the hard stuff possible, without the hard stuff getting in the way. Open: where suspended changes live
(the browser for now; on the server they'd meet drafts and sandboxes), and whether search results are editable in place
too. **Tracer bullet built** (2026-12-30), replacing the create node: ✎ on an item node turns its properties into
fields, each change marked and the node outlined as pending; "+ New item" puts a dashed draft node on the canvas; a
draft's "Link …" lights the nodes that could be the far end, and the link is a dashed line through a box of its
properties, with room made for it; the summary ("n changes · Save · Discard") appears only while something's pending,
Save stays disabled until the change is ready, and Save sends one mutation (creates, updates and links together), after
which drafts become item nodes where they were and every item changed or linked loads again. Not yet: suspend/resume,
removing existing links, editing an existing link's properties. Ideas noted:
suggested links where a rule leaves one answer (a cover needing exactly one product, with one product in the node).

Links between existing items (2026-12-30): ✎ opens an item's links as well as its properties, so an item node in edit
mode has the same "Link {name}" buttons as a draft, and linking works the same from there. Items it's already linked to
through that link, from either end, aren't lit. Next, proposed: in edit mode, nested links become rows with their
property fields and an unlink button; a line's box becomes editable while either end is in edit mode; a removed link
stays visible (struck through, or a red dashed line) with an undo until the change is saved.

Binaries on new items (2026-12-30): drafts read the create schema (`/api/schema/create`: the types the user may create,
the properties they may fill, their binary links), and each binary link is a slot on the draft: choose a file or drop one
on it, shown from the local file, up to the link's max. Files are uploaded only on Save, then attached in the same one
mutation (`binaryLinks`), so a discard leaves nothing behind. Validation sees each as `binary: {type: "FILE", name}`
(an uploaded one is `{type: "ID", id}`): it counts toward the binary link's limits, so a required one is met by a file
not yet uploaded, and the server stays the only judge of readiness; a write refuses a FILE. Not yet:
attaching an existing binary (`/api/projection/binary/attachable`), binary link properties, binaries on existing items.

The link box (2026-12-30): a link's own properties are kept apart from the item it links to, in a box of their own, the
same wherever the link is shown: above the linked item's nested tile (in item nodes, groups and search results), and
midway along a line between expanded nodes, which keeps its end labels. The box shows the link properties the Display
menu picks; with none to show it isn't drawn. In edit mode (✎ on the node holding the nested tile, or on either end of
a line) the box's properties are fields and it has ✕ to remove the link; a link with no properties gets a box with just
the ✕. A removed link stays shown until saved: its box struck through with ↺ to keep it, its tile dimmed, its line red
and dashed. Changes are kept by link id, so every place the link shows agrees. The server's reasons about an existing
item (such as removing a cover's only product) show on its node. Edit mode now belongs to the canvas (node.editing), so
lines know it. Not yet: editing links in groups (their tiles are links, but a group has no ✎), binary links on existing
items.

Deleting an item (2026-12-30): a trash icon in an item node's header marks it deleted, as part of the pending change; it
becomes a restore icon, to keep it. Marked, the node has a red dashed outline and a dimmed body, its lines and its tiles in
other items read as removed, and the rest of the change leaves it alone (its edits, its link changes and new links to or
from it wait, and come back if it's kept); the server takes its links with it. Saved, it leaves the canvas, and every
item node loads again (the items it was linked to aren't all known to the canvas).

An item the change leaves short of something, with no node of its own (a cover a product's delete would leave without
its product), is brought out beside an item on the canvas it's linked to, joined by that link's line, so it shows the
reason itself and offers the server's ways out as buttons ("Link product", which starts linking as usual; "Delete this
Cover"). Brought out and left alone, it goes again once nothing's needed of it (the delete undone); moved, changed, linked
or deleted, it stays. Only the affected items come out, not all of the deleted item's links: a first case of breaking out
specific links. One not linked to anything on the canvas has its reason in the summary. Other ways (a new item, unlink,
steps) aren't offered yet.

Grouped and multi-valued properties (2026-12-30, the first of the admin Search/Inventory features moved to the default
UI): a property group reads as a block (its name, its properties indented under it, a group within a group again) and
edits the same way, in drafts and in edit mode; the Display menu shows the groups as a tree, a group's box picking or
unpicking everything in it. A property holding several values reads comma-separated and edits as a checklist (with a
list of values) or as values typed in one by one (✕ each, "+ Add value"). Values are held by dot-path and sent nested;
search criteria and sorting offer nested properties as "group › property". Found along the way and fixed in the
server: property criteria compared as text (30.0 didn't equal 30; "9" came above "10"); they now compare as the
property's type.

Binaries on existing items (2026-12-30, the second admin-only feature moved over): an item node shows, per binary
link, what the item holds, each binary a tile (a thumbnail, or its kind and size) under its link's own box, and clicked,
shows it over the canvas (a picture, a PDF or text in a viewer, audio or video in a player; always "Open in a new tab").
In edit mode each held binary's box edits its properties and detaches it (struck through, ↺ to keep it), and while the
binary link has room (counting what's pending) more are attached: a file chosen or dropped (uploaded on save), or a
stored binary picked ("Choose stored…"); drafts take stored binaries and binary link properties too. What a user may do
is the item's own edit rights; what the binary links are (what each takes, how many, its properties) comes from the
search schema, which gained `binaryLinks` for this. An item pulled out of a search now loads in full, binaries and all.

States, categories and conformance (2026-12-30, the third to fifth moved over): an item node's Display menu offers
"states" (per state machine, the state it's in, or —) and "categories" (with "Recalculate categories" for an admin; search results offer both too),
both shown by default. An item behind its type says so whatever the display ("At revision 1 of its type; the latest is
2", with what it lacks, and the same for link counts): lag can't be hidden. In edit mode the fields are the item's own
edit's (each property as its revision defines it; one the user may not change shows its value, not a field), and an
item behind its type can be edited towards a newer revision, whose definitions the fields take; filling what it lacks
moves it up.

Sandboxes (2026-12-30, the sixth moved over): the header offers where the tab works, "Live" or each sandbox the user
can work in (only when there's one). In a sandbox everything is read through it (schema, searches, items) and nothing
offers to change items (no New item, ✎ or delete; a band under the toolbar says so). Switching keeps the canvas: searches
run again and items load again from where the tab now works ("Not in this workspace" for one that isn't there). A
pending change keeps the tab where it was made until it's saved or discarded. Held per tab, kept across a reload.

Acting as someone else (2026-12-30, the seventh moved over): who's signed in is always a menu in the header, with Sign
out; an admin's also lists the users who aren't admins, to act as one. Acting, the menu's button says "Acting as {name}"
and everything is as that user: every request says so (On-Behalf-Of), so the canvas shows what they see (their
sandboxes in the chooser too), and changes are theirs, recorded as made on their behalf. Stop from the same menu. Like
the workspace: kept per tab across a reload, the canvas reads again on a change, and a pending change keeps it as is.

Binaries on the canvas (2026-12-30, the eighth moved over): a held binary's tile dragged out onto empty canvas (or
"Show on canvas" in its preview) becomes a binary node, read-only: its content (clicked: the preview), what it is (MIME
type, size, created, uploaded by or made by, sha256), its properties, and "held by": the items holding it, as far as the
user may see, each draggable out as an item node, 20 at a time. ⤢ breaks them out, joining any already on the canvas, a
line each, named by the binary link. Binaries linked to it (crops, conversions…) show by link, each previewable or
draggable out as a binary node of its own; they're read through the path the node was reached by (holder, binary link,
links followed), as binaries are only read through items. For that the search schema now lists binaryTypes, shaped as
item types are (properties, groups, supertype, abstractType, links as ProjectionLinkView: targets, reverse, properties).
Expanding an item breaks out its held binaries too (shown binary links), as binary nodes joined by a line per binary
link; a binary already on the canvas is joined, whichever end expands.

Admin Search and Inventory removed (2026-12-30), with their tests, the admin's "Impersonate" (acting as a user is the
default UI's now) and the user schema cache that only they read; the admin UI's "/" goes to /schema.

**Ideas noted, not yet pursued:**

- **Search templates.** Users run the same *style* of search again and again, changing only the values. Let them save
  a search as a template, then start a new search from it and fill in today's values. The user has built this before;
  the most demanding researchers sent the team fruit baskets in thanks.

## 14. Aggregates: when the data itself isn't what's wanted

> [!CAUTION]
> **⚠️ BEFORE ANY AGGREGATE IS BUILT: INDEX `register_item_item_link_perspective`. ⚠️**
>
> **As of 2026-12-31 this table has NO index** (checked: the baseline migration and every later one). Every link count
> filters it on `(register_item_id, perspective_id)`: the aggregates here, and the cardinality checks that already run
> today (`RegisterStore.countLinksForPerspective`). Without an index, **every count scans the whole table**, and as a
> criterion or sort a count runs **for every candidate item**, not just a page's worth.
>
> - **Add, in a new migration:** `(register_item_id, perspective_id)`, and `register_link_id` for the join back to the
>   link. `EXPLAIN` on realistic data first, to confirm nothing else covers it.
> - **Benchmark before and after** (the projection benchmark, plus a high fan-out link).
> - **This is step zero of the first slice. It is not optional and not "later".**

**Discussion opened** (2026-12-31). Sometimes what the user wants is a number about the data, not the data: "products
with at least 2 contributors", "contributors credited as author on at least 5 products", "this product, but just how
many genres it has, not the genres". Aggregates over an item's links and its multi-valued properties, used two ways:

| | Over links | Over a multi-valued property |
|---|---|---|
| **As a criterion** (which items) | products with ≥ 2 contributors | products with ≥ 3 genres |
| **As a result** (what comes back) | this product's contributor count, not its contributors | how many genres, not which |

- **Counting only some links.** "Contributors credited as author on ≥ 5 products" counts only the links whose own
  properties match (`role` = author): a count with a condition on the link (and, in time, on the linked item).
- **More than counts.** Sum, average, min and max over linked items' properties or list values ("a contributor's
  average product price").
- **Sorting by one.** Contributors by how many products they're on.
- **Load buttons** (where this came up, 2026-12-31). On the canvas, linked items needn't be fetched up front: an item
  could come with a count per link and nothing else, and offer "Load contributors (10)" only for links that have any,
  fetching that link's items when clicked. The simplest aggregate as a result.

**The rule for all of it: visibility.** An aggregate counts only what the user could see: links they may read through
the item's categories, whose target type and target item they may read (the projection's own link access). A filter
reveals as much as a result: "products with ≥ 2 contributors" counting hidden links would leak that they exist.

**What exists** (2026-12-31):

- Search's filter (`inventory.lang.Predicate`) has AND/OR/NOT, property value, property exists and state: no
  aggregates, and no link predicates at all, so not yet "products linked to this contributor" either (§4).
- The pipeline and marker condition language (`configuration/access/lang/predicate`) already has the vocabulary:
  `LINK_COUNT`, `LINK_IS_PRESENT`, list size/sum/avg/min/max, `COUNTED`. It evaluates in memory, an item at a time;
  search needs the same ideas as SQL, so the shapes can be shared, not the evaluator.
- The register counts links per item and perspective, in bulk (cardinality checks), but every committed link, not
  just those the caller may see.
- A projection can name the links to fetch (`links: { contributors: {} }`; none with `{}`), which is how a link's items
  would load on demand.

**Proposed first slice:** **step zero, the index on `register_item_item_link_perspective` (see the warning at the top of
§14)**; then per-link counts as a result (an item fetched with counts, not links) and link count as a search criterion,
both on one count query that applies the projection's link access.

**Agreed: typed aggregates** (2027-01-01, the user). Each aggregate carries a `type`, as search's predicates do, and
takes only that type's arguments; anything else, or an unknown type, is a 400. Where each type may be used is a fact
about the type. This replaces the untyped `{ count: "contributors" }` in the examples below:

```json
"aggregates": { "linkCounts":       { "type": "GROUPED_LINK_COUNT" } }
"aggregates": { "contributorCount": { "type": "LINK_COUNT", "link": "contributors" } }
```

Sorting is left until aggregates have been seen working: the user leans towards one structured sort across everything
sortable.

**Progress** (2027-01-01):

- **Step zero: built.** The baseline migration now indexes `(register_item_id, perspective_id)` and
  `(register_link_id)` (first a migration of its own, folded into the baseline the same day). Before it, the single-item link count's plan scanned the whole table twice (20,000 rows,
  benchmark data). Benchmark: `aggregates-baseline` (before) against `link-perspective-index` (after). The benchmark's
  facets scenario was dropped: it asked for string and number facets, which facets no longer allow.
- **`GROUPED_LINK_COUNT`: built**, on single-item projections only (`ItemProjectionSpec.aggregates`). The item comes back
  with `aggregates: { <name>: { <link>: n } }`, counting the links a projection of them would return (the same link
  access, withheld targets left out); a link with none is left out. Not on proxies. Tested in
  `LinkCountAggregateIntegrationTest`.
- **`GROUPED_BINARY_LINK_COUNT`: built** (the user: binary links are different things, so a sibling type, not one
  answer for both). Binary links the caller may read, counted by name. Tested in `ItemBinariesProjectionIntegrationTest`.
- **Canvas, as the user's mockup (2027-01-01):** no load buttons. Every link and binary link an item node has is a
  section, "contributors (2)", with what its items are as type chips at the right, once per section rather than a type
  band on every tile (tiles name their type only when a section mixes types). A node reads what its display shows to
  start with; everything else is a folded section, as if already loaded, and opening it reads it. Editing, or starting
  a link, opens what's needed. Search results' sections have the same header, for the links the search fetched.

- **Sort by aggregate: built** (2027-01-01, round 3). Agreed with the user: one structured, typed sort replaces
  `sortField`/`sortDirection` on collection projections (binary specs and the peering protocol keep theirs for now; a
  peer search takes one property or system key). `sort` is a list of `{type: PROPERTY, property}`, `{type: SYSTEM,
  field}` or `{type: AGGREGATE, aggregate}`, each with `direction`; later keys break ties, the item id any left.
  `LINK_COUNT` (`link`, optional `predicate` with the link as subject, any predicate valid inside a `LINK`) is allowed in
  collections and single items; `GROUPED_*` stay single-item only (400). Each count is a correlated `COUNT(*)` column
  (`agg_n`) that `ORDER BY` names, and every item comes back with its counts. The user: never fetch counts nobody asked
  for; a search asks for one only when sorting by it. Tested in `LinkCountSortIntegrationTest`. Benchmark
  `aggregate-sort`: "products: by link count" 59 ms admin (all 10,000 counted), 30 ms user. Run it **last**: placed
  before "assets: cross-type" it left that scenario ~20% slower (checked: back to baseline once moved). Canvas: "sort by
  number of contributors", each result showing its count.

**Shape: leaning, not decided** (2026-12-31; deserves further consideration). A projection asks for properties, links,
aggregates, or any combination: aggregates a part of their own, beside the other two.

- **Set aside: aggregates as pseudo-properties** (`properties: [name, count(covers), dateCreated]`, the user's first
  thought). It mixes stored values with computed ones in one namespace, and everything reading `properties` would have
  to tell them apart.
- **Named by the client.** `aggregates: { contributorCount: { count: "contributors" }, authorCount: { count:
  "contributors", where: role = author }, genreCount: { count: "genres" } }`; each item comes back with `aggregates: {
  contributorCount: 10, authorCount: 3, genreCount: 4 }`. Names let two counts of one link under different conditions
  sit side by side, and never collide with properties.
- **One definition, three uses, by name** (the user's refinement): a result, a criterion, a sort key. Defined once in
  the request, an aggregate is referred to by its name wherever else it's used, as SQL names a computed column:

  ```json
  {
    "itemTypeName": "Product",
    "aggregates": { "contributorCount": { "count": "contributors" } },
    "filter": { "type": "AGGREGATE", "aggregate": "contributorCount", "operator": "GT", "value": 3 },
    "sort": { "aggregate": "contributorCount", "direction": "DESC" }
  }
  ```

  The number shown is the number filtered and sorted on; a template can say "contributorCount more than ___"; a
  condition (`authorCount`: contributors where role = author) is written once. To work out:
  - *Namespaces kept apart.* Sorting today is `sortField: "<property path>"`; a sort or filter on an aggregate says so
    (`{ aggregate: … }`), so one named like a property is never taken for it.
  - *Every defined aggregate comes back,* even one used only to filter: nearly free, and what's seen is what was
    filtered.
  - *Names belong to their level.* A link spec's own aggregates are referred to within it; filtering or sorting linked
    items by them, later.
  - *Cost.* Sorting or filtering by one computes it for every matching item before paging, not just a page's worth: a
    grouped count given an index on the link's source and perspective, but the part to benchmark at scale.
  - *Facets on aggregates* would follow ("how many products have 1, 2, 3+ contributors").
  - *Aliases are the engine's own.* A client's name never goes into SQL (injection, quoting): the engine gives each
    aggregate a safe alias (`agg_0`, …) and maps names to it. And as `WHERE` can't see a `SELECT` alias, each aggregate
    is computed a level down (a `LEFT JOIN LATERAL` subquery, or a CTE), `coalesce`d to 0 so items with no links stay
    in, and the outer query filters, sorts and returns that one column:

    ```sql
    SELECT ri.item_id, coalesce(agg.agg_0, 0) AS agg_0
    FROM register_item ri
    LEFT JOIN LATERAL (
      SELECT count(*) AS agg_0
      FROM register_item_item_link_perspective rilp
      JOIN register_item_item_link rl ON rl.id = rilp.register_link_id
      WHERE rilp.register_item_id = ri.id AND rilp.perspective_id = :contributors
        AND rl.state = 'COMMITTED'   -- plus the projection's link access
    ) agg ON true
    WHERE ri.item_type_id = :product AND coalesce(agg.agg_0, 0) > 3
    ORDER BY agg_0 DESC
    LIMIT 25
    ```

    That subquery runs per candidate item: the reason for the index at the top of §14.
- **Nested as links are.** A link's spec can carry aggregates of its own, so linked items bring theirs (a product's
  contributors, each with their product count). The load buttons are then an item fetched with no links and per-link
  counts.
- **Not facets.** Facets aggregate the whole result set (how many results have each format); these are per item. The
  names and docs keep the two apart.
- **Visibility once:** every aggregate, whichever use, counts only what the caller could see.
- **Which aggregates where** (2026-12-31). Cost comes from the use, not the syntax:

  | Use | Work | Bounded by |
  |---|---|---|
  | A result, one item | one grouped query over its links | the item |
  | A result, a collection's page | one grouped query over the page | the page size (capped) |
  | A criterion or sort | every matching item, before paging | nothing but the data |

  1. **"Every link counted" only at the root of a single-item projection** (a canvas node's load buttons): not in a
     collection, and not nested in a link spec, where a link's items are a collection in disguise.
  2. **A collection names its aggregates,** and the server may cap how many.
  3. **Criteria and sorts use named aggregates only** (they refer by name anyway): the costly case, where the
     benchmarks and the index matter most.

  Rule 1 is about asking for what will be shown, not a hard limit: a collection could name every link. The real
  protection is the page cap, an aggregate cap, care with criteria and sorts, and the index. Rejected requests get a
  400 with the reason ("counts of every link are for a single item; name the links for a collection").
- **The cost:** three parallel parts make the request bigger; each stays simple.

**Downstream: category pipelines reading through projections** (2026-12-31; why now: the end-user UI keeps raising
these questions, and they're better answered before a real user finds the gaps). How pipelines are written stays as it
is; only how their execution fetches facts would change, once projections have aggregates.

- **Today.** `PrefetchedFacts` derives a pipeline's read paths (`ReadPaths.derive`) and walks them a step at a time
  with its own register queries (linked item ids per perspective for the whole batch, then properties per type), and
  every predicate is evaluated in memory. `LINK_COUNT` fetches every linked id to count them: 10,000 for a contributor
  on 10,000 products, to answer "at least 5?".
- **With aggregates.** A path ending in an aggregate (`LINK_COUNT`, a list size, a `COUNTED` whose test a projection
  can express) asks the projection engine for the number, a `count(*)`; anything projections can't express yet is
  fetched and evaluated in memory as now, so it moves over a predicate at a time. Later the walk itself (a nested link
  spec in all but name) could go through the engine too: query tuning in one place, not two.
- **To settle first:**
  - *Full visibility.* Pipelines see everything, so a category never depends on who triggered the decision: a system
    mode, tied to no user (the engine has `LinkAccess.Unrestricted`, for admins).
  - *Ids, not names.* Through the engine's internal layer (`ExplicitProjection`, perspective ids), not the JSON spec.
  - *Reading inside the write.* Decisions run as items change; the projection must read in the same transaction, to see
    the change being decided on. Not yet checked how the engine gets its connection: verify first.
  - *Package boundary.* `FactResolver` stays the seam (the language package never touches a database); only
    `PrefetchedFacts` calls the engine, a dependency the architecture rules must allow.
  - *Benchmarks* before and after: the projection benchmark, plus a pipeline over a high fan-out link.
- **Order:** projections get aggregates; `PrefetchedFacts` asks for counts where it can; its walk maybe later.

## 15. Filtering through links

**Discussion opened** (2026-12-31); makes §4 concrete. The canonical case: *covers linked to a product where
`product.embargoed = true`*. Also "products where a contributor is credited as Translator", "covers whose product has a
French contributor".

**What exists** (2026-12-31): nothing. Search's filter (`inventory.lang.Predicate`) becomes the engine's `Condition`
tree (`ItemProjectionEngine.toCondition`), which `RegisterStore` compiles to SQL: AND/OR/NOT, property exists, property
compare, in state — all on the item's own properties. §4's "the engine searches across links" holds for fetching
linked items, not for filtering by them.

> [!CAUTION]
> **The missing index at the top of §14 (`register_item_item_link_perspective`) hurts link filters exactly as much as
> aggregates:** every candidate item runs an `EXISTS` against that table. **Step zero here too.**

**Agreed: a predicate of its own, never a property filter in disguise** (the user, 2026-12-31). A link filter states a
fact about an item's *links*, not about its properties, and every client (the default UI included) has to say so
explicitly. No dotted property paths (`product.embargoed`) that quietly cross a link: properties and links stay
distinct in the language, as they are in projections' `properties` and `links` (and §14's `aggregates`).

**Agreed shape: composition, by changing subject** (the user, 2027-01-01; supersedes the fixed `linkWhere`/`item` slots
below). `LINK` takes one `predicate` whose subject is the link: property predicates in it test the link's own
properties, AND/OR/NOT combine as anywhere, and `LINKED_ITEM` moves the subject on to the item at the far end (its
properties, states, and `LINK` again for another hop). No predicate: any such link. Everything in one `LINK` is about
one link; facts about possibly different links are separate `LINK`s.

```json
{ "type": "LINK", "link": "contributors", "predicate": { "type": "AND", "predicates": [
  { "type": "PROPERTY_VALUE", "propertyName": "role", "operator": "EQUALS", "value": "Translator" },
  { "type": "LINKED_ITEM", "predicate": { "type": "PROPERTY_VALUE", "propertyName": "nationality", "operator": "EQUALS", "value": "French" } } ] } }
```

Each predicate is valid only about its own subject (`STATE_VALUE` and `LINK` about an item, `LINKED_ITEM` only inside a
`LINK`), refused with a 400 that says so. This is the decision language's `StepToLink` / `StepToItem`.

**Built** (2027-01-01): `LinkPredicate` / `LinkedItemPredicate` in `inventory.lang`; the engine resolves them per subject
(`LINKED_ITEM` per far item type: the link's targets, their subtypes, a target trait's implementers) into
`Condition.Link` / `Condition.LinkedItem`, which `RegisterQueryExecutor` compiles to correlated `EXISTS` with the
projection's link access. A link property needs link-property read in some category, a far property property read in
some category (as own properties: **the "to check" below is answered**, filtering is "readable in some category", not
per item). Guards, binary filters and peering lookups refuse `LINK`. Tested in `LinkFilterIntegrationTest`. Benchmark
`link-filters` against `aggregates-baseline`: "products: through a link" (supplier in North, 2,500 of 10,000 match)
21 ms as admin, 33 ms as the restricted user; nothing else over threshold. Canvas: a criterion's property list has a
group per link ("product ›": the linked item's properties, and the link's own marked "(link)"), one hop, not counted.

**Proposed shape (superseded above):** `LINK`: "has at least one link through this perspective such that…".

```json
{ "type": "LINK", "link": "product",
  "item": { "type": "PROPERTY_VALUE", "propertyName": "embargoed", "operator": "EQ", "value": "true" } }
```

with tests on the link's own properties beside those on the item at its far end (field names to settle):

```json
{ "type": "LINK", "link": "contributors",
  "linkWhere": { "type": "PROPERTY_VALUE", "propertyName": "role", "operator": "EQ", "value": "Translator" },
  "item": { "type": "PROPERTY_VALUE", "propertyName": "nationality", "operator": "EQ", "value": "French" } }
```

- **Both tests hold for the same link.** The second example is *a* contributor credited as Translator *and* French,
  not some Translator and, separately, some French contributor; that reading is two `LINK`s under AND. Easy to get
  wrong, so one `LINK` means one link.
- **It nests: many hops.** `item` is an ordinary filter, so it may hold another `LINK` ("covers whose product has a
  French contributor").
- **Quantifiers through NOT.** None: `NOT LINK` (covers with no embargoed product). All: `NOT LINK … NOT(…)` (covers
  whose products are all embargoed) — **open:** a cover with no products passes "all", logically true, rarely what's
  meant; decide whether "all" wants "and at least one". At least N: §14's aggregates, the same idea with a count.
- **The decision language's shape.** This is `StepToLink` / `StepToItem` plus a predicate in
  `configuration/access/lang`; if the two languages converge (§14), `LINK` is where they meet. Match its semantics now
  (one instance vs. any), while the API names links by perspective name and pipelines by id.

**SQL:** a correlated `EXISTS` per candidate: from the item's row in `register_item_item_link_perspective`, to the
committed link, to the item at the far end and its properties, with the visibility conditions joined in. Nested `LINK`s
nest `EXISTS`. Benchmark with a high fan-out link, before and after the index.

**Visibility, twice:**

- **The hop.** The link must be readable through the item's categories, and the far item's type and the far item
  readable: otherwise matching reveals links the user may not see.
- **The far property.** `embargoed` must be readable on the product: otherwise "covers whose product is embargoed" says
  something about products the user can't read. The engine checks own filtered properties with
  `requirePropertyReadableByAnyCategory`; **to check:** whether own-property filtering holds per item or only "readable
  in some category", which sets how strict the far end must be.

**UI:** a criterion row's property picker becomes a tree, like the Display menu: the item's own properties, then
"product ›" with the link's properties and the product's beneath it ("product › embargoed is true"). Picking across a
link is the same gesture as picking within a property group, but the row says it's a link ("product ›"), and the
request it makes is a `LINK`.
