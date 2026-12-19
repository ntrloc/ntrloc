# ntrloc — Binary Space: Inventory and Refactor Plan

Summary for downstream modules (DAM, peering): `docs/ntrloc-binary-space-changes.md`.

> **DRAFT (2026-12-14).** This plan came out of the first binary tracers in the commercial DAM work: cover renditions,
> derivatives in projections, video playback, keyframes and transcripts. Those tracers showed that binary content
> is richer and more independent of items than the current model assumes. This plan brings binaries into line
> with how items and links work: types, traits, links, link properties and projections. It is written for the
> `feature/arch-refactor` branch and follows `ntrloc-architecture-rationalization.md` (stores and services as each
> component's surface area).
>
> **Focus for now (2026-12-14): the infrastructure later work depends on.** That means:
> - binary types, links and link properties;
> - binary projections aligned with item projections;
> - a settled, maintainable surface for the binary subsystem (§4).
>
> Better recognition, configured derivatives, content search and binary links made by people come later.

---

## 1. Goal, and what this isn't

**Goal:** binaries get the *right kind* of commonality with items. That means the same concepts (types, traits,
properties, links, link properties) and the same projection contract, so binary content is an equal participant
in projections. Each side keeps its own storage and internals behind its own store and service.

**Not:**
- **A change to items or links.** Item and link tables, queries and behavior stay as they are, except where §9
  records a decision: phase 6 replaces binary properties with binary links (§5.3) and renames the link tables.
  If a step would need any other item-side change, it stops and is discussed first (§9).
- **The same code inside.** Shared code is welcome where it's cheap. What's required is shared *contracts* (§4).
- **Binaries as items.** Binaries never go into the item register or item inventory. Item read performance must
  not depend on how many binaries exist.
- **Bound by the tracers.** The tracers' choices (derivatives reached only through their root, names as identity,
  `UNIQUE(root, name)`) are things we learned, not constraints.

---

## 2. Principles this rests on

1. **Type vs context** (foundational principle 10, there called "nature vs role"). A binary's type is what its bytes are: image,
   video, text. The system *recognizes* binary types; nobody assigns them. An item gives content a context (cover, promo, data). Rules,
   rights, workflow and meaning attach to that context, so they stay with items.
2. **Commonality at the surface.** Stores and services are each component's surface area. A binary service whose
   `project(...)` behaves like the item one is the goal; matching internals is not.
3. **Observed, not authored.** Item properties are declared in advance and written by people. Binary properties
   are observed by extractors: some known in advance for a binary type, the rest discovered per file. They have
   provenance (which tool, which version, when), and re-extraction can change them.
4. **Possible vs wanted.** The system defines what a binary type *can* have: which properties, which kinds of
   derivative. A deployment configures what it *wants*: which derivatives, with which parameters.
5. **Rights come through items.** A binary has no context of its own, so it has no rights of its own. It is visible only through
   an item the caller can see.
6. **Index for the questions asked.** Per-type tables keep each index homogeneous. Search gets purpose-built
   indexes (full text, entities, vectors), not a generic scheme.

---

## 3. Target model

```
 ITEM SPACE (unchanged)                                     BINARY SPACE
 schema_item ─► register_item ─► register_item_<type>        binary type registry ─► binary register ─► per-binary-type tables
 schema_link ─► register_link ─► register_link_<type>        binary link registry ─► binary link register ─► per-link-type tables
                     │
                     └─ register_item_binary_link (item → binary; the binary link = context) ──► binary register
```

Phase 6 renames the link tables after what's at each end (§5.3): `register_item_item_link`,
`register_item_binary_link`, `register_binary_binary_link`.

### 3.1 Binary types

**Binary types are to binaries what item types are to items (the term "nature" is retired, 2026-12-14).**

- A **binary type registry**: its own schema tables, parallel to `schema_item` and not shared with it (decision B,
  decided 2026-12-14). Each entry has a name, description, supertype, and whether it is abstract. Binary types form
  a hierarchy: `text → subtitles`, `image → raster | vector`.
- **Declared through a registrar (decided 2026-12-14).** The core and modules (for example, the DAM module adding
  a 3D binary type) declare them in code, and the registrar writes the registry at startup. Administrators don't
  define them for now. The registry may become editable later; seeding it from code is the start, not a limit.
  A binary type declaration lists:
  - how it is recognized (mime types, detection rules);
  - its **known properties**, declared like item properties (types, groups such as `exif`);
  - its **traits**;
  - which **binary link types** it can take part in.
- **Binary traits**, parallel to `schema_trait`: `dimensions` (image, video), `duration` (audio, video), `timed`
  (subtitles). Projections can be rooted at a trait as well as a binary type.
- **A fallback binary type** (generic or unknown), so uploading something unrecognized never fails.

#### 3.1a Families

**The test for a family:** it changes what properties can be known and what derivatives are possible. Formats that
share both are one family; their differences are a subtype or a trait.

**Core families:**

| Family | Subtypes | Known properties (examples) | Possible derivatives |
|---|---|---|---|
| **image** | raster (JPEG, PNG, TIFF, WebP, HEIC); raw (camera formats, which need a "develop" step); vector (SVG, EPS, AI) | dimensions, color space, density (raster), bit depth | renditions, crops, thumbnails |
| **video** | none yet | dimensions, duration, frame rate, codecs, audio tracks | playback renditions, proxies, keyframes, poster frames, extracted audio, transcripts |
| **audio** | none yet | duration, sample rate, channels, codec | playback renditions, waveform images, transcripts |
| **text** | plain; subtitles (SRT, VTT: timed cues); structured (JSON, CSV, XML) | encoding, language, character/word count; cue count (subtitles) | format conversions (SRT → VTT), entity extraction |
| **document** | PDF; office documents (word processing, presentations, spreadsheets) | page count, page size, title/author, fonts used | page renders (document → image), extracted text (document → text), PDF from office formats |
| **unknown** (fallback) | none | size, hash, mime type only | none, until something recognizes it |

A document isn't text: it is laid out and paged, and it's processed differently. Extracting text from a document
produces a *text* binary linked to it.

**Core traits:** `dimensions` (image, video, document pages), `duration` (video, audio, animated images), `timed`
(subtitles), `paged` or multi-frame (PDF, multi-page TIFF, HEIC).

**Later, probably as modules:** **archive** (ZIP and similar: entry count; a "contains" link to member binaries; bulk
uploads and delivery packages), **3D model** (glTF, USDZ, OBJ, FBX: bounding box, polygon count; rendered previews),
**font** (OTF, TTF, WOFF: family, style, glyph coverage; a specimen image).

**Edge cases that test the model:**
- **Recognize the content, not the container.** An MP4 with no video stream is audio. Recognition inspects streams;
  it doesn't trust the mime type. This is the same lesson as the tracer's `video/quicktime` mislabelling, which it
  fixed by reading the `ftyp` brand. That fix was removed with the tracer and isn't part of this plan's first
  phases (§7).
- **Animated GIF or WebP:** an image with the `duration` trait, not a video. Traits do this better than hierarchy.
- **EPS:** vector, even when it embeds a raster preview. The preview could be a derivative.
- **HEIC, multi-page TIFF, PDF:** several images or pages in one file. The `paged` trait, with per-page derivatives,
  covers all three.

### 3.2 Binary register

- **The core binary register is `binary_content`, evolved and renamed `register_binary`**, matching
  `register_item`. It is already the spine: id, sha256, md5, length, mime type, created. It gains a binary type column
  and **provenance**.
- **Provenance answers "where did this binary come from?"** It is a fact about the binary, not about any link to it:
  | Made by | Records | Can be redone? |
  |---|---|---|
  | **the system** | which tool and version, and the **profile** and parameters that asked for it (the tracer's derivative names, e.g. a thumbnail size, become profiles) | yes |
  | **a person** | who uploaded it, and when | no |

  It answers the practical questions: which transcripts can be redone with a better model (only system-made ones),
  and why a rendition looks the way it does. *How* the system made something (generated, extracted from inside the
  source, computed) is part of the tool record, not a separate kind.
- **Provenance is set once, by whoever first created the binary (decided 2026-12-14).** Roots (binaries made from
  nothing: uploads, seeded or imported content) are identified by their content. Later uploads of the same bytes
  reuse the binary and don't change its provenance. Who attached it to an item, and when, is already on the item side.
- **Only roots are shared by content (decided 2026-12-14).** Each binary the system makes from another is its own,
  even when its bytes match one already stored (a black keyframe, an empty transcript). Otherwise one binary would
  be the keyframe of two videos, and perspective limits like `keyframeOf` 0..1 couldn't hold. Records can share a
  stored file; the storage layer keeps one per content. `made_from` is a column, so a root is `made_from IS NULL`.
- **Provenance doesn't decide what may be deleted or replaced. Usage does.** A binary the system made can later be
  uploaded by a person as an item's content. Its provenance still says "system", but an item now holds it.
  Regenerating or removing a binary first checks `linkedItems` (§5.3).
- **Naming follows the item side:** `register_binary` / `register_binary_<type>`, and `register_binary_link` /
  `register_binary_link_<type>`, alongside `register_item` / `register_item_<type>` and `register_link` /
  `register_link_<type>`.
- **Ids are kept.** `register_item_binary_property.binary_id` already holds them and has no foreign key, so the item
  side needs no change.
- **One table per binary type** (`register_binary_<type>`), created on demand like item type tables, holding the
  binary type's known properties (decided 2026-12-14). This follows item types: a binary of a subtype has one
  record, in its own type's table. A projection rooted at a supertype or trait reads a `UNION ALL` of the
  matching types' tables, as cross-type item queries do (`RegisterQueryExecutor`).
- **Discovered properties** stay a document on the binary (today's `metadata`), cataloged by
  `binary_dynamic_property`. **Promoting** a discovered property to a known one is a binary type revision, with a
  re-extraction pass as its backfill.

### 3.3 Binary links

Binary links **work like item links wherever reasonable (decided 2026-12-14)**, so there's one mental model and
projections can share their logic (§5.1). A link type is only an id; it has one perspective if it's symmetric, else
two. Each perspective belongs to the binary type or trait on its side, as item perspectives belong to an item type or
trait, and carries that side's name and cardinality. Link properties belong to the link. Limits are said with types
and traits too: "a conversion stays in its family" is `convertedFrom` on `image` facing `imageConversions` on
`convertibleToImage`, not a separate rule. The differences that remain are listed in §3.3a.

- A **binary link type registry** (parallel to `schema_link` and its perspectives), a **binary link register**
  (spine), and **per-link-type tables** for link properties.
- **Link types carry meaning** (keyframe, conversion, transcript), not a generic "derivative" with a kind property.
  That would put every kind's properties in one table: the same heterogeneity problem, one level down.
- **Link tables are per link type, not per pair of binary types (decided 2026-12-14).** There's one table for
  keyframes (`register_binary_link_<link type id>`, as item link tables are named), one for transcripts, and so on.
  A "video-image" table would mix keyframes, poster frames and waveforms. Item link tables work the same way: their
  perspectives can be on traits, so their tables belong to the link type.
- **Link types are system-defined**, with the binary types they connect: what's possible. Which ones a deployment
  produces is configuration, i.e. what's wanted (tracer #6, "defining derivatives").
- **Links replace the tracer's derivatives.** The tracer's generic `binary_derivative` isn't in core, so there is
  nothing to migrate. Each kind of derivative it made becomes a link type. Its derivative names (e.g. a thumbnail
  size) become the derived binary's *profile*, part of its provenance (§3.2). Keyframe offsets become link
  properties.
- **Only the system makes binary links, for now (decided 2026-12-14).** Links people make (a vendor's transcript,
  a chosen poster frame) would need their own rights model, since a binary can be shared by items the person
  can't see. They're deferred until there's a proven need. Until then, a person's choice is an item's context: an item binary
  property.

#### 3.3a How binary links differ from item links

| | Item links | Binary links |
|---|---|---|
| Who defines the types | administrators | the system and modules |
| How links come to exist | people, through mutations | the system only, for now (§3.3) |
| What every link records | created/updated by and date | when the system created it. Where the *content* came from is the binary's provenance (§3.2), not the link's. |
| Endpoint rules | item type or trait per perspective | the same: binary type or trait per perspective |
| Cardinality | min/max per perspective | min/max per perspective. The max is enforced when a link is written; the min isn't, since a binary always exists before its links. **Keyed** limits ("one transcript per language") are noted, not enforced (§3.3b). |
| Identity of the ends | items by id | roots by content, everything the system makes by id (§3.2) |
| Change | links are edited | links aren't edited; regenerating replaces them |
| States, permissions, categories, conformance | yes | none. They belong to an item's context, so they stay with items. |
| Validity over time | judged against schema revisions | also re-judged when a binary's type is re-recognized (§3.3b) |
| Always stored? | yes | not necessarily: similarity may live only in a vector index |

#### 3.3b Governance

- **Each perspective declares the binary types or traits it accepts**, as item perspectives declare item types or traits.
  Binary types include their subtypes. Traits allow "anything with an audio track" or "anything paged".
- **No relative rules.** A conversion staying in its family is said with traits: one link per family, from
  `convertibleToImage` (`imageConversions`) to `image` (`convertedFrom`), and so on.
- **Cardinality:** min/max per perspective. Keyed limits ("one transcript per language", "one caption track per
  language and kind") are noted for later and not enforced: the processing that writes those links keeps to them.
- **A binary can't be linked to itself.**
- **Enforced by Binary Write when the link is written**, so an invalid link never exists. With only the system
  making links, this catches mistakes in modules and processing: an audio file can't become a video's keyframe.
- **Governance depends on recognition.** If recognition improves and a binary's type changes, its links are
  re-validated, and invalid ones are flagged, not silently removed. `unknown` binaries take part in no typed links
  until something recognizes them.

#### 3.3c Link properties: what belongs on the link

**Rule: facts about the target's own bytes belong to the target binary. Facts about the relationship belong to the
link.** A keyframe's dimensions are the image's. Its position in the video is the link's. A rendition's actual size
is the rendition's; the size that was *asked for* is the rendition's provenance (profile, parameters).

Mostly, link properties say **where in the source** (an anchor: time, time range, page, region, track) or **in what
sense** (language, kind of captions).

#### 3.3d Starting inventory

Cardinality is written source-side / target-side. `paged` is a trait (§3.1a); "audible" means video or audio with an
audio track.

Each perspective is on a binary type or trait, as written `name` on `type or trait` (cardinality).

| Link | Perspectives | Link properties |
|---|---|---|
| **conversion** (one per family) | `imageConversions` on `convertibleToImage` (0..n) / `convertedFrom` on `image` (0..1); likewise video, audio, text, document. Format conversions (SRT→VTT, office→PDF, EPS→PNG) and size changes alike. | none (requested size and format are the conversion's provenance) |
| **keyframe** | `keyframes` on `video` (0..n) / `keyframeOf` on `raster` (0..1) | `offsetMs` (required), `sceneScore` |
| **poster frame** | `posterFrame` on `video` (0..1) / `posterFrameOf` on `raster` (0..1) | `offsetMs` (when taken from the video). The system's default. A person's choice is an item binary property (§3.3). |
| **transcript** | `transcripts` on `transcribable` (video, audio) (0..n) / `transcriptOf` on `text` (0..1) | `language` (required) |
| **captions** | `captions` on `video` (0..n) / `captionsFor` on `subtitles` (0..1) | `language` (required), `kind` (subtitles, SDH) |
| **page render** | `pageRenders` on `paged` (0..n) / `pageRenderOf` on `raster` (0..1) | `page` (required) |
| **audio track** | `audioTracks` on `video` (0..n) / `audioTrackOf` on `audio` (0..1) | `track` (required), `language` |
| **crop** | `crops` on `image` (0..n) / `cropOf` on `raster` (0..1) | `x`, `y`, `width`, `height` (required, fractions of the source) |
| *clip (not yet)* | needs a trait per family, as conversion has | `startMs`, `endMs` |
| *extracted text (not yet)* | `text` on `document` and images (OCR): needs a trait | `pages` (if partial) |
| *waveform (not yet)* | on video and audio: `transcribable` doesn't fit, so needs its own trait | none |
| *contains (later, with archive)* | `contents` / `containedIn` | `path` (archive entry), `index` |
| *similar (later)* | `similar` (one perspective, symmetric) on `image` | `score` |
| *alternate (later)* | symmetric, per family | `language`, `reason` |

Settled in phase 4: transcript and captions are separate links; `language` is on the link (asserted) as well as on
the text binary (detected). The tracers' outputs land as: cover renditions → image conversion; MP4 → video
conversion (profile "playback"); keyframes → keyframe; SRT → transcript.

#### 3.3e Links point at the original (decided 2026-12-14)

**A link expresses meaning, and provenance records the actual input.** When a derived binary was made from an
intermediate (keyframes and transcripts made from the playback MP4, not the original MOV), the link goes from the
**original**: "these are the keyframes of this video." The binary's provenance says it was made from the MP4.

- That's what people expect: the original *is* the video, and the MP4 is only a playback copy.
- Replacing or regenerating an intermediate doesn't disturb the links people navigate.
- Projections reach everything about a video directly from it, without going through a rendition.

#### 3.3f Worked example: the video tracer

Item side (unchanged): Video item V; `register_item_binary_property`: V, property `data` → binary A.

| Binary | Type | Provenance |
|---|---|---|
| A (MOV) | video | a person: uploaded by (user), (date) |
| B (MP4) | video | the system: ffmpeg, profile `playback`, made from A |
| K1–K3 (PNG) | image / raster | the system: ffmpeg scene detection, profile `keyframes`, made from B |
| T (SRT) | text / subtitles | the system: whisper-cli `small.en`, made from B |

Known properties go to `register_binary_video` (A, B: dimensions, duration, frame rate, codecs), `register_binary_image`
(K1–K3) and `register_binary_text` (T: encoding, detected language, cue count).

| Link | Type | Source → target | Link properties |
|---|---|---|---|
| L1 | video conversion | A → B | none |
| L2–L4 | keyframe | A → K1, K2, K3 | `offsetMs` 3937, 15349, 26760 |
| L5 | transcript | A → T | `language` en |

An item projection follows `data` into binary space:

```
Video V
└ data → A  (video, duration, dimensions, url)
   ├ videoConversions:  B
   ├ keyframes:   K1 @3937 ms, K2 @15349 ms, K3 @26760 ms   (sorted by offsetMs)
   └ transcripts: T (en)
```

In reverse, from K2 (say, an image search hit): `keyframeOf` → A at 15349 ms, then `linkedItems` → V in the context `data`,
visible only if the caller can see V.

Compared with the tracer's `binary_derivative`: names (`mp4Rendition`, `keyframe_n`, `transcript`) become link types plus
profiles; `offsetMs` moves from metadata to the keyframe link; `{format, cues}` become T's own properties;
`derivedFrom` becomes provenance.

### 3.4 What a binary is not

**Anchored facts** (transcript cues, detected objects, faces, entity mentions) aren't new content. Each is a fact
about a binary at an anchor (a time, a region). They belong in narrow, purpose-built tables with their own
indexes, not in the binary register. Whether some of them should also be projectable like links is open (§10).

---

## 4. Surface: services and stores

**Today** `BinaryStore` is a concrete class that seven components outside the binary package call directly:

| Caller | Uses |
|---|---|
| `BinaryController` | `store`, `retrieve` |
| `ExtractBinaryMetadataDelegate` | `getBinaryProperty`, `retrieve`, `updateMetadata` |
| `PropertyValidator`, `BinaryAttachmentReconciler` | `getBinaryProperty` |
| `ProjectionEngine` | `getBinaryProperties`, `metadataFieldText` (a SQL fragment for sorting and filtering on binary metadata) |
| `DisplayBinaries` | `getBinaryProperties` |
| `DomainInitializer` | passed to `initData` for seeding |

**Target.** Nothing outside the binary subsystem uses Binary Store. Callers use these services:

| Component | Responsibility | Change |
|---|---|---|
| **Binary Store** | Bytes, the binary register, per-binary-type tables, binary link register. CRUD, no logic. **Internal to the subsystem.** | Grows from today's `BinaryStore`. Split into reader and writer interfaces (rationalization rule 7). |
| **Binary Schema** | Binary types, traits, link types, known properties. Answers "what can this binary type have?" | New. Lean: its own service, not part of item Schema (decision B, §10). |
| **Binary Read** (`BinaryReadService`) | Binary projections: compiles specs against the binary schema and assembles results. Also single lookups (does this binary exist, what is its binary type), content streams, and the SQL fragments item queries need to filter and sort on binary properties (rule 6). Doesn't know about rights: it is given a scope (§5.3). | New. Revises rationalization §4 ("There is no BinaryService"). |
| **Binary Write** (`BinaryWriteService`) | Stores content (setting provenance on first creation), records observations, writes links (governance, §3.3b). Used by the upload path, extraction and derivation. | New. Callers switch to it from the store. |
| **Entity Read** (`EntityReadService`) | Item projections, as today. Also the **composer** for projections that cross spaces: it decides which binaries are reachable through visible items and hands only those to Binary Read. | Gains the hand-off. Rights stay here. |

- **Rationalization rule 6 applies.** Binary Store's SQL touches only binary tables. When a binary query needs
  item visibility, Entity Read or the Register store supplies it as a SQL fragment.
- **No ledger, and none in the surface (decided 2026-12-14).** Binary facts don't go through `ledger_entry`.
  Whether the subsystem ever keeps a history of its own is internal to it. Binary Read and Binary Write expose
  current facts only: no ledger ids, no history.

---

## 5. Projections

### 5.1 The common core: properties and links

Item and binary projections share **properties and links**, and little else:

- rooting at a type or trait (an item type or a binary type);
- property selection;
- filter predicates (and/or/not, value, existence), sort, offset/limit, facets;
- nested link traversal through perspectives, with link properties in the results;
- the result shape (a list, totals, facets).

**Item-only** (they belong to an item's context): display label, display binary, states and state machine facets,
categories, permissions, conformance, proxies.

**Binary-only** (they come from binary types): content URL, provenance, discovered properties, and possibly a "how far
behind processing" indicator (the binary counterpart of conformance) later.

Whether the shared core becomes a shared spec type, a shared interface, or two parallel spec families with the
same shape is open (§10). The contract has to be the same; the classes don't.

### 5.2 New in binary projections

1. **Scope.** A binary projection is never "all images". It is scoped to ids handed across the bridge, to
   binaries reachable from visible items, or to search hits (§5.3).
2. **Controls at each link level.** Filter, sort and limit per traversal: keyframes sorted by `offsetMs`, the
   first five, those between 10 s and 20 s. `LinkProjectionSpec` has none of these today.
3. **Anchor predicates.** Range and overlap comparisons for times and regions.
4. **Discovered properties.** These can be selected by path, even if no schema declares them. Phase 5 selects them
   only. **Filtering on them is a definite later need (user, 2026-12-14), and sorting possibly**: it needs indexing
   (or a bounded scope) first, since nothing indexes the discovered document today.
5. **Content addressing.** Results carry a content URL, and for time-based media possibly a fragment.

Later, not in this plan: content predicates (full text in a transcript), relevance ordering (similarity).

Items 2 and later relevance ordering could be useful for items too. That's a separate decision, made later.

### 5.3 Crossing spaces: binary links (decided 2026-12-15, phase 6)

**An item has properties, item links and binary links.** Binaries stop being a property type. A binary isn't a
scalar, and what a caller asks of one (which binaries, which of their properties, which further links) is what
they ask of a link. Binary links are a third sibling, not a kind of item link, but they work mechanically like item
links wherever that fits.

**Naming is by what's at the other end, seen from where you stand.**

| Seen from | item link | binary link |
|---|---|---|
| an item | to another item | to a binary |
| a binary | to an item (the reverse of an item's binary link) | to another binary |

There are only three pairings, always written item before binary: item–item, item–binary, binary–binary. There's
no binary–item table: a binary's item links are a reverse lookup on the item–binary one. Code and tables, which
have no viewpoint, use both ends' names:

| Pairing | Register | Per-link-type tables |
|---|---|---|
| item–item | `register_item_item_link`, `register_item_item_link_perspective` (from `register_link`, `register_item_link_perspective`) | as today, renamed to match |
| item–binary | `register_item_binary_link` (replaces `register_item_binary_property`), indexed on the binary id | `register_item_binary_link_<uuid>` |
| binary–binary | `register_binary_binary_link`, `register_binary_binary_link_perspective` (from phase 4's `register_binary_link…`) | `register_binary_binary_link_<32 hex>`: the uuid without hyphens, to stay under Postgres's 63 characters |

Schema tables are renamed the same way.

**Item–binary links share nothing with item–item links (decided 2026-12-15).** They're a peer of properties and
item links, so they have their own schema definitions, perspectives, grants, register tables and projection
levels. They follow the same *patterns* as item links (perspectives with cardinalities, link properties, grants
anchored at the item's categories), never the same tables or code paths.

**An item–binary link type follows the pattern of an item link type** (admin-defined, in its own schema tables). The link has
no name. Only the item end is a perspective (decided 2026-12-15):
- **the item end**, on an item type or trait: the item's context for the binary (`cover`, `attachments`), with how
  many binaries the item may hold through it (`0..1`, `1..1`, `0..n`), which a binary property couldn't, and the
  binary type or trait it accepts (`cover` takes `image`; `recording` takes anything `transcribable`);
- **the binary end is generic**: every binary sees all its item–binary links the same way, from any item type,
  with no limit. This deviates from item links on purpose: a binary has no context of its own (§2), and since roots
  are shared by content, a limit on how many items hold a binary would be wrong anyway. `linkedItems` can still be
  narrowed by item type or by item-end perspective.
- the link's own properties: what belongs to the binary *as this item holds it* (original filename, caption, page
  order).

**Item–binary links are written as item changes.** Attaching or detaching a binary changes the item, so item–binary
links go through mutations, the ledger, staging and commit, as item–item links do. Binary–binary links stay
system-made, with no ledger (§3.3).

**Projected like item links.** Item projection specs gain `binaries` beside `links`. Each entry is a link level:
filter, sort and limit on the binary link's properties, which binaries' properties to return, and further
binary–binary links (phase 5's levels). The binary's own properties come from Binary Read, given as scope only
the binaries reached through binary links the caller may read.

**A binary's item links (`linkedItems`, decided 2026-12-15).** The items holding a binary, each with the binary link it's held through,
filtered by the caller's rights in SQL and paged (one logo, thousands of items). Only roots are held by items;
from a derived binary, the way back is its binary–binary links to the root.

**Rights live in Entity Read, the composer.** Binary Read is given scope, never asked to check access. Item–binary
links get grants of their own (attach, see, detach, and on their properties), in their own tables, anchored at the
item's categories as item link grants are. Fetching content moves to
"item → binary link → binary" addresses (rationalization §5.4) as its own step, 6d.

**Filtering and sorting across links** (items by a linked binary's or item's properties, for to-one links) is one
later feature covering item links and binary links alike. Until it exists, today's `File.content.metadata.*`
search columns have no replacement (open, §10).

---

## 6. Inventory of changes

### 6.1 Tables

| Table | Change |
|---|---|
| `binary_content` | Renamed `register_binary`, the core binary register. Add binary type and provenance. Keep ids. |
| binary type registry, traits, known properties | New, parallel to `schema_item`, `schema_trait`, `schema_property` (decision B, §10). |
| binary link type registry and perspectives | New, parallel to `schema_link`, `schema_entity_link_perspective`. |
| `register_binary_<type>` | New, created on demand. |
| binary link register and `register_binary_link_<type>` | New. |
| `binary_dynamic_property`, `binary_property_dynamic_property` | Kept: the discovered-property tier. |
| `register_item_binary_property` | Replaced by `register_item_binary_link` (phase 6, §5.3), indexed on the binary id for `linkedItems`. |
| Anchored facts (cues, detections) | Not in this plan. They come with content search. |

### 6.2 Code (core)

| Area | Change |
|---|---|
| `db/partition/binary` | Binary Store grows: register, per-binary-type tables, links. Reader/writer split. Becomes internal to the subsystem. |
| Binary Read, Binary Write | New services (§4). The seven callers of `BinaryStore` move to them. |
| Type recognition | New, minimal at first: mime type → binary type, using the registry, with the fallback binary type for the rest. Content inspection (streams, `ftyp` brands) comes later. |
| Binary schema | New: binary type, trait, link type and property declarations; a registrar for core and module declarations; table creation on registration. |
| `projection` | Common core for properties and links (§5.1). `binaries` levels in item projections; `linkedItems` on binaries. |
| `db/EntityReadService` | Composition and hand-off (§5.3). |
| `db/coordinator/BinaryAttachmentReconciler` | Uses Binary Read. Later it may also trigger "what's wanted" processing. |
| `BinaryController` (`/api/binary`) | Uses Binary Read and Binary Write. Reads go through item and property (rationalization §5.4); Range support. |
| Migrations | Rename `binary_content` to `register_binary` and evolve it; create registries and the link register. |

### 6.3 Downstream (DAM module, commercial repo)

- Cover and video renditions write links of declared types through Binary Write, instead of
  `storeDerivative(root, name, …)`.
- `offsetMs` becomes a property of the keyframe link. Transcript metadata (format, cue count) becomes properties
  of the text binary type or the transcript link.
- The DAM module declares any binary types and link types it adds.

---

## 7. Plan

Each phase ends with the full test suite green and item behavior unchanged. Phases 1–3 are invisible to callers.

| Phase | Work | Done when |
|---|---|---|
| **0. Decide** | Settle the decisions in §10 marked *before phase 1*. | Written down here. |
| **1. Surface** | Binary Read and Binary Write (§4) as they are needed today. Every caller outside the subsystem moves off `BinaryStore`, and the store's reader/writer split follows. No behavior change. | Nothing outside the binary subsystem uses `BinaryStore`. |
| **2. Binary types** | Registry, traits, known properties, minimal recognition, fallback binary type. Core families: image, video, audio, text, document, unknown (§3.1a), and core traits. | Every existing binary has a binary type. New uploads get one. |
| **3. Binary register** | Rename `binary_content` to `register_binary` and evolve it: binary type, provenance. Per-binary-type tables. Known properties written at extraction. Discovered properties stay as they are. | Existing binaries backfilled. Extraction writes both tiers. |
| **4. Binary links** | Link type registry, link register, link tables, governance in Binary Write. | Links of the starting types can be written and read through the services. |
| **5. Binary projections** | Binary Read with the common core plus scope and per-level link controls. | A binary-rooted projection with scope returns properties and links. |
| **6a. Binary links: schema and register** | Table renames (§5.3). Item–binary link schema (own tables, perspectives on item and binary types or traits) and grants; `register_item_binary_link` and its per-link-type tables; writes through mutations, ledger and commit. | Binaries can be attached through binary links and read back. |
| **6b. Projections across spaces** | `binaries` levels in item projections, nesting into binary–binary links; a binary's item links; rights in the composer. | Item → binary → links and binary → items, both with rights enforced. |
| **6c. Callers move over** | Mutations, pipelines and decisions, display binaries, `BinaryAttachmentReconciler`, peering, the React UI; the BINARY property type is retired. | No binary properties remain. DAM module switched over. |
| **6d. Content by path** | Content fetched as item → binary link → binary (and on through binary–binary links), with rights; the open `/api/binary/{id}` goes. | Shape agreed first. |
| **7. Performance gate** | Seed at DAM scale: 10,000 videos × 10 derivatives (6 keyframes, a poster frame, 3 conversions), bulk SQL, no content files, in the projection benchmark (decided 2026-12-16). Measure item projection latency (unchanged) and binary traversal latency (flat: each binary scenario's median at full scale within 2× of a 100-video run). | Numbers recorded here. |
| **Later** | Re-recognizing existing binaries when types or recognition change, recognition by content inspection, anchor predicates, content search (cues, entities), relevance, configured derivatives (tracer #6), similarity, links made by people. | Separate plans. |

- **The surface comes first** so that each later phase lands behind it, and callers don't change twice.
- The performance gate can move earlier, after phase 4, if the link tables are the main risk.

---

## 7a. Progress

- **Phase 1, Surface: done 2026-12-14.**
  - `BinaryReadService` (`binary`, `binaries`, `content`, `metadataFieldText`) and `BinaryWriteService`
    (`store`, `writeProperties`) are the subsystem's surface.
  - `BinaryStore` implements `BinaryStoreReader` and `BinaryStoreWriter`. All three are package-private, so
    the compiler keeps outside code off them.
  - `BinaryPropertyObject` is renamed `BinaryRecord`.
  - `DomainInitializer.initData` takes `BinaryWriteService`.
  - The seven outside callers and their tests use the services. Store-level tests stay in the binary package.
  - No behavior change, so no benchmark.
  - Downstream: the DAM module must switch from `BinaryStore` to the services.
- **Phase 2, Binary types: done 2026-12-14.**
  - **Tables** (baseline migration): `schema_binary_type`, `schema_binary_trait`, `schema_binary_type_trait`,
    `schema_binary_type_mime` and `schema_binary_property`. `binary_content.binary_type_id` is required.
  - **Declarations:** modules implement `BinaryTypeDeclarations`; the core's are `CoreBinaryTypes`.
  - **Registration:** `BinaryTypeRegistrar` runs once all beans exist, before any content can be stored.
    - It checks every declaration first: unique names, declared supertypes and traits, no cycles, one type per
      mime type, no mime types on abstract types, no property name reached twice. Any mistake stops startup.
    - It then writes the registry, matching entries by name and holding an advisory lock.
    - Mime types, type traits and known properties are replaced by what's declared. Undeclared types and traits
      are kept.
  - **Reading the registry:** `BinarySchemaService` returns a `BinarySchema` snapshot that answers lineage,
    `isA`, traits and properties (own, inherited and from traits), and `recognize`.
  - **Recognition:** an exact mime type, then a wildcard, then `unknown`. `BinaryWriteService.store` sets the
    type of new content; content stored again keeps its type. `BinaryRecord` carries `binaryTypeId`.
  - **Not done, by decision:**
    - property groups: extracted metadata is expected to stay mostly dynamic;
    - re-recognizing existing binaries (when a module adds a type, or recognition improves): later, see §7;
    - showing types in projections: phase 6.
- **Phase 3, Binary register: done 2026-12-14.**
  - **Renames:** `binary_content` is now `register_binary`, and `register_binary_property` is now
    `register_item_binary_property`.
  - **Provenance:** `register_binary` has `origin` (`PERSON` or `SYSTEM`), `created_by` (a person's) and
    `production` (the system's: tool, version, profile, parameters, made from). Constraints make each origin carry
    exactly its own fields. In Java this is `BinaryProvenance` (`UploadedBy`, `MadeBySystem`):
    - `BinaryWriteService.store(provenance, content)` takes it;
    - an upload is the uploader's, or with On-Behalf-Of, the user acted for;
    - storing the same bytes again keeps the first provenance;
    - `BinaryRecord` carries it, with `createdAt`.
  - **Per-type tables:** each binary type has `register_binary_<type id>` (`register_binary_id`, `properties`
    JSONB keyed by property id, GIN index), created by the registrar through `BinaryTypeTables`. A new binary's
    record there is inserted in the same statement as its register record.
  - **Known properties:** `writeProperties(binaryId, known, extracted, derived)` takes values by name.
    `BinaryWriteService` checks each against the binary's type (name and value type), and a mismatch throws.
    They replace what was recorded before. `BinaryReadService.knownProperties` reads them back by name.
  - **Image extraction:** maps ImageMagick's `geometry.width`/`height`, `colorspace` and `depth` to `width`,
    `height`, `colorSpace` and `bitDepth`. Extracted and derived values stay dynamic, as before.
  - **No backfill:** the local database was reset, so no existing binaries needed one.
  - **Downstream:** `DomainInitializer` implementations and the DAM module must pass a provenance to `store`.
- **Phase 4, Binary links: done 2026-12-14.**
  - **Shaped like item links:** `schema_binary_link` (an id), `schema_binary_link_perspective` (`entity_id` of the
    binary type or trait on its side, name, min/max), and link properties in `schema_binary_property` with a third
    parent, `parent_link_id`, and a `usage` (only link properties can be `REQUIRED`).
  - **Register:** `register_binary_link` (link type, created at), `register_binary_link_perspective` (each end: the
    binary and the perspective it sees the link through), and `register_binary_link_<link type id>` for properties.
    `BinaryLinkStore` (reader and writer, package-private) owns them.
  - **Declarations:** `BinaryTypeDeclarations.links()` returns `Link(perspectives, properties)`, each
    `Perspective(on, name, description, min, max)`. A link has no name; the registrar finds a registered link by its
    perspectives (type or trait, and name). It checks: one or two perspectives, declared owners, possible
    cardinalities, no perspective name reached twice by a type, none named like one of its properties.
  - **Core links:** conversion (five, one per family, through new `convertibleTo…` traits), keyframe, poster frame,
    transcript (through a new `transcribable` trait on video and audio), captions, page render, audio track, crop.
  - **`BinaryWriteService`:** `link(binary, perspective, other, properties)`, `replaceLinks(binary, perspective,
    [LinkTo])` (all or none) and `unlink(linkId)`. It checks the other end's type or trait, link properties (known,
    typed, required present), each end's max, and refuses self-links. Both binaries are locked while it checks, so
    concurrent writers can't break a limit.
  - **`BinaryReadService.links(binary, perspective)`** returns `BinaryLinkRecord`s (the other binary, properties by
    name, created at), oldest first.
  - **Only roots are deduplicated:** `register_binary.made_from` is a column (out of `production`), and the unique
    content index is partial (`WHERE made_from IS NULL`).
  - **Not done, by decision:** keyed limits; enforcing minimums; clip, extracted text and waveform links (they need
    traits chosen); symmetric links are supported by the shape but no core link uses one yet.
  - No item behavior changed, so no benchmark. The local database was reset.
  - **Downstream:** the DAM module writes links with `link`/`replaceLinks`, and stores derivatives with a
    `madeFrom`, so they're never deduplicated.
- **Phase 5, Binary projections: done 2026-12-14.**
  - **Shape, parallel to items:** `BinaryProjectionSpec` (by name) → `BinaryProjectionEngine` resolves it into an
    `ExplicitBinaryProjection` (by id) → `BinaryQueryExecutor` (SQL over `register_binary`, the type tables, and the
    link register) → `BinaryProjectionRecords` → assembled into `BinaryProjectionResult` / `ProjectedBinary` /
    `ProjectedBinaryLink`. The engine and executor are package-private; `BinaryReadService.project(scope, spec,
    baseUrl)` is the entry.
  - **Rooting:** a binary type (with subtypes) or a trait, a `UNION ALL` over the matching type tables. Filter and
    sort resolve against the root's properties; selection may name any property the root's types have.
  - **Scope:** the binary ids the caller hands over; only those are returned at the top level. Links lead out of
    scope (derivatives are reachable from what's visible). No HTTP endpoint yet (phase 6).
  - **Controls at each link level:** `BinaryLinkProjectionSpec` (filter and sort on link properties, limit per binary
    by `ROW_NUMBER`, the target's property selection, nested links). With no links named, every link is followed one
    level, as for items.
  - **Comparisons are typed:** a filter on an INTEGER compares as a number (900 < 950 < 1000), unlike item range
    predicates, which still compare text. Values are checked against the property's type first.
  - **Results:** type, mime type, length, URL (`/api/binary/{id}`, as item results), provenance (a person's: origin
    only; the system's: tool, version, profile, parameters, `madeFrom`), known properties by name, discovered
    properties by path when asked for.
  - **Shared with items:** package `db.partition.query`: `SqlFragment`, `Comparison`, `ValueType`, `Page`, and
    `JsonbProperties` (exists, typed compare, list compare, join, casts), which `RegisterQueryExecutor` now uses for
    its property conditions and sort casts; `Operator.comparison()` replaces the engine's own mapping. Item SQL is
    unchanged.
  - **Not done, by decision:** facets; filtering or sorting on discovered properties (filtering definitely later,
    sorting possibly); filtering a link level on the target's properties.
  - **Benchmark:** `binary-phase5-after` vs `binary-phase5-before`: every scenario within ±12% (the largest,
    "with permissions / admin", +11.5%; most are slightly faster), under the 15% threshold, as expected for SQL that
    didn't change. Build green, 1,968.
- **Phase 6a, step 1, link table renames: done 2026-12-15.** Tables only (columns kept): `register_link` →
  `register_item_item_link` (and its perspective and conformance tables, per-link-type tables
  `register_item_item_link_<uuid>`), `schema_link` / `schema_entity_link_perspective` → `schema_item_item_link` /
  `schema_item_item_link_perspective`, `category_grant_link_*` → `category_grant_item_item_link_*`,
  `authorization_role_link*` → `authorization_role_item_item_link*`, `link_conformance_promotion` →
  `item_item_link_conformance_promotion`, and phase 4's binary tables → `…binary_binary_link…`, whose per-link-type
  tables now use the uuid without hyphens (63-character limit). DB reset. Module tests green (1,763, UI skipped).
  **Benchmark:** `binary-6a-renames` vs `binary-phase5-after`: all within ±11% (largest +9.0% "with links / admin",
  −10.7% "with permissions / admin"), noise for an unchanged query plan.
- **Phase 6a, step 2, item–item names in code: done 2026-12-15.** `LinkMutation`, `Link{Create,Update,Delete}Mutation`,
  `LinkMutationResult`, `LinkEndpointResolver`, `Link{Create,Update,Delete}Entry` and `LinkEndpoint` → `ItemLink…`;
  ledger `LINK_*` → `ITEM_LINK_*`; `MutationRequest.links` / `MutationResponse.links` → `itemLinks`, and refusal paths
  `links[i]` → `itemLinks[i]`. Both UIs send `itemLinks`. Not renamed: roles (`links` in role bodies, `LINK_LIST`),
  conformance axes (`LINK_COUNT`, `LINK_TYPE`) and grant scopes (`LINK_PERSPECTIVE`), which are other concepts. DB reset.
- **Phase 6a, step 3, item–binary link schema: done 2026-12-15.** Tables `schema_item_binary_link` and
  `schema_item_binary_link_perspective` (`entity_id`, limits, `accepts_id`, null for any binary); link properties and
  groups under a new `parent_binary_link_id`. `PropertyContainerKind.LINK` → `ITEM_LINK`, plus `BINARY_LINK`; ledger
  target type `LINK` → `ITEM_LINK`. Definition mutations `CREATE_BINARY_LINK`, `UPDATE_BINARY_LINK_PERSPECTIVE`,
  `DELETE_BINARY_LINK` (`BinaryLinkMutationApplier`); `accepts` is a binary type or trait name, or absent for any binary,
  since the core binary types have no common root. Their perspective names are a namespace of their own, checked
  across traits and supertypes as item link perspectives are. Admin schema: `binaryLinks` on item types (own, traits',
  supertypes', with `definedIn`) and traits, and `binaryLinks` (their properties) on the schema. Removed with their item
  type or trait, restorable (`binary-link`), in schema history. Not yet: conformance and going-forward limits; until
  then, tightening checks come with the register (step 5). `BinaryLinkSchemaIntegrationTest` (8) and the schema
  suites green.
- **Phase 6a, step 4, roles and grants for item–binary links: done 2026-12-15** (back end; the role editor's UI comes in
  6c, as agreed). `Role.binaryLinks` (`RoleBinaryLink`: perspective, add/edit/remove, properties, add-properties; no far
  categories), table `authorization_role_item_binary_link`, its properties in `authorization_role_property` under
  `role_binary_link_id`; role API `binaryLinks` (`BinaryLinkBody`). Validated as item link lists are (shared wording,
  "binary link"), and a schema change that would leave a role's binary link invalid is refused, naming it. Compiled to
  `category_grant_item_binary_link_perspective` (create, read, delete) and `category_grant_item_binary_link_property`;
  `UserGrantsView.binaryLinks()` with `mayCreate/Read/DeleteBinaryLink` and `mayRead/WriteBinaryLinkProperty`; grant areas
  `binaryLink`, `binaryLinkProperty`. `BinaryLinkRoleIntegrationTest` (5) and the role and grant suites green.
  Until 6c, the role editor doesn't know `binaryLinks`, so saving a role from it drops them.
  Not yet: access overview facts and role warnings for binary links (with the role editor, 6c).
- **Phase 6a, step 5, item–binary link writes and register: done 2026-12-15.**
  - **Register:** `register_item_binary_link` (link id and version, link type, perspective, the item's register record,
    `binary_id` → `register_binary`, state, transaction, commit, audit; indexed on the item and perspective, and on the
    binary for committed links), properties in `register_item_binary_link_<id without hyphens>` (created on the new
    `SchemaChangeEvent.BinaryLinkTypeCreated`). `BinaryLinkRegister` (reader and writer) stages, commits, deletes and
    aborts as item links are; `RegisterStore.commitItem` moves an item's binary links to its new record.
  - **Ledger:** `BINARY_LINK_CREATE` (link, link type, perspective, item, binary, properties), `BINARY_LINK_UPDATE`,
    `BINARY_LINK_DELETE`, target type `BINARY_LINK`. Deleting an item deletes its binary links (the cascade expander);
    the binaries stay. No-op creates (a to-one already holding that binary), updates and deletes are dropped.
  - **Mutations:** `MutationRequest.binaryLinks` (`CREATE` {item, perspectiveName, binaryId, properties}, `UPDATE`
    {linkId, properties}, `DELETE` {linkId}); `MutationResponse.binaryLinks`. Checked (`BinaryLinkMutations`): the binary
    exists, is a root, and is of the type or trait the binary link accepts; link properties typed and required ones
    present; the cardinality each item is left with (and a new item's minimums); non-admins under roles, an editor's
    binary link for changes to existing items (`RoleChecks.checkBinaryLinkChange`) and a creator's for new ones (the
    create proposal now carries binary links; guidance names them with `Subject.binaryLink`).
  - **Schema:** a binary link's minimum, maximum or what it accepts changes only where every item already meets it, and
    a new one with a minimum only where its items could (no conformance or going-forward limits for these yet).
  - **Open, as before binary links:** any binary id can be attached; nothing checks the caller could see the binary.
  - `BinaryLinkMutationIntegrationTest` (8) green. Full build green (1,989, UI tests included).
  - **Benchmark:** `binary-6a-after` vs `binary-phase5-after`: every scenario within ±10% (largest +5.9% "with links /
    admin", −9.5% "with permissions / admin"); item reads are unchanged.
- **Phase 6a: done 2026-12-15.**
- **Phase 6b, projections across spaces: built 2026-12-15.** Decided with the user: `binaries` absent means every binary
  link one hop (change later if it costs too much); binary–binary links are never followed unless named, in binary-rooted
  projections too (phase 5's "every perspective one level" default is gone); `linkedItems` as a service and endpoint for
  now; the item-side result is `ProjectedItemBinaryLink`.
  - **Spec:** `binaries` on `ItemProjectionSpec` and `CollectionProjectionSpec`, by binary link name, each an
    `ItemBinaryLinkProjectionSpec` (filter and sort on the link's properties, typed; limit per item; the binary's
    `properties`; binary–binary `links`, phase 5's levels). A name on none of the queried types is a 400.
  - **Result:** `ProjectedItem.binaries`: per binary link, `{linkId, properties, createdDate, binary}` with the link
    properties the caller may read and phase 5's `ProjectedBinary`. Top-level items only; proxies have none.
  - **Rights (`ItemBinaries`, in Entity Read):** a binary link appears where the caller may read it on one of the item's
    categories; its properties as their read grants allow; a non-admin filters or sorts only by link properties some grant
    lets them read. Binary Read projects only the binaries so reached (`BinaryReadService.each`, any binary type).
  - **Queries:** per binary link, one register query for the page (`BinaryLinkRegisterReader.follow`, `ROW_NUMBER` per
    item), then one binary projection.
  - **`linkedItems`:** `EntityReadService.linkedItems` and `POST /api/projection/binary/linked-items` ({binaryId,
    binaryLink?, itemTypeName?, offset, limit ≤ 200}): items of readable types, through a binary link readable on one of
    their categories, both in SQL, with a total; each with its type, display label (one item read each, for now),
    binary link and link id.
  - **Not yet:** binaries on items reached through item links; `createdBy` on binary links; an inline "also held by".
  - `ItemBinariesProjectionIntegrationTest` (6) green; `BinaryProjectionIntegrationTest` updated for opt-in links.
  - Full build green (1,995, UI tests included). **Benchmark:** `binary-6b-after` vs `binary-6a-after`: all within +12%
    (largest +11.9% "with permissions / admin", the scenario that swings ±10% run to run). The dataset has no binary
    links, so this measures only the cost for types without them; a scenario with binary links belongs to the
    performance gate (phase 7).
- **Phase 6b: done 2026-12-15.** Next: 6c, callers move off BINARY properties (and the role editor's binary links).
- **Phase 6c, in progress (decisions in §10, 2026-12-16).** Steps:
  1. `filename` on item–binary links.
  2. The display binary names a binary-link perspective (max 1); peering's source sends the display binary itself.
  3. Discovered binary properties counted per binary type at extraction; `BinaryAttachmentReconciler`, the
     per-property counts and the binary search columns go.
  4. The BINARY property type is retired: validation, register (`register_item_binary_property`), projections,
     schema views, history, transitions, tests.
  5. The React UI: binary-link perspectives in the schema editor, the display binary chooser, binary links in the
     item pane (upload, attach, detach), the role editor's binary links; the static admin UI drops BINARY.
  Downstream: the DAM and peering modules switch over.
  - **Steps 1–4 done 2026-12-16**, with the role editor's binary links and the display binary chooser from step 5.
    - `filename` is set only when the link is made (it's the name the file arrived under); projected on
      `ProjectedItemBinaryLink`.
    - `schema_item.display_binary_perspective_id`; `SetDisplayBinaryMutation(itemTypeId, perspectiveId)`.
      `DisplayBinaryCheck` refuses a link not on the type, one allowing more than one binary, and removing it while
      in use. `DisplayBinaries` reads through the binary link register, one query per display binary link, shown
      where the caller may read that link; no more widening of requested properties.
    - `ProxyResolver.ResolvedItem`/`ReachedItem.displayBinary` is a `DisplayBinary`, not a property name.
    - `binary_type_dynamic_property` replaces `binary_property_dynamic_property`; `BinaryStore` counts in the same
      transaction as the insert and as `updateMetadata`. `BinaryReadService.discoveredProperties(type)`.
      `CorrelatedSql`, `metadataFieldText` and binary sort keys are gone.
    - Item pane: the Preview tab shows the first previewable binary the item holds; binary editing and uploads on
      save are gone (item pane and Inventory).
    - Benchmark `binary-6c-after` against `binary-6b-after`: every scenario within ±11%, most faster.
  - Step 5's rest, agreed 2026-12-16 (to be reviewed in the running UI): a Binary links card on the item type's and
    trait's Structure tab, its edits in the same Edit → Save batch as properties and item links; a Binaries tab in
    the item pane listing each binary link's binaries, and while editing, upload into a binary link (attach, with
    the filename), detach, and link properties, sent with the item's own changes.
  - **Revised 2026-12-16:** the built-in `filename` is removed (see §10); the picker lists newest first without a
    filter; an item's binaries project binary-first with `link` beside (`ProjectedItemBinaryLink`, `@JsonUnwrapped`).
    Build 1,977 green. Benchmark `binary-shape-a-2` against `binary-phase7-3`: no regressions (the first run,
    `binary-shape-a`, flagged products deep page / admin +43% and attachable / admin +19%; both back within ±8% on
    the rerun); binary traversal flat (largest 1.72x).
  - **Step 5's rest built 2026-12-16**, checked in the running UI (awaiting the user's review):
    - `GET /api/admin/binary-schema/acceptable` lists binary types and traits for the "Accepts" choice.
    - Schema editor: `BinaryLinkModel`; `SchemaEditing` holds new, edited and deleted binary links, their conflicts,
      and their mutations (`CREATE_BINARY_LINK`, `UPDATE_BINARY_LINK_PERSPECTIVE`, `DELETE_BINARY_LINK`,
      `ADD_PROPERTY` under `BINARY_LINK`); the Binary links card reuses the link views; `BinaryLinkEditDialog`.
    - Item pane: a Binaries tab (`ItemPaneBinaries`, `ItemPaneBinariesModel`): thumbnails, filenames, link
      properties; while editing, attach (upload on save, filename kept), detach, edit link properties; sent with the
      item's own changes in one mutation request.
    - Edit rights: `ItemEdit.binaryLinks` says, per binary link the reader sees, whether they may attach, detach, and
      which link properties they may change; the item pane's Edit shows for anyone who may change the item's
      properties or binaries, and the Binaries tab offers only what those rights allow (2026-12-16).
    - Attaching a stored binary: `POST /api/projection/binary/attachable` (`EntityReadService.attachableBinaries`)
      lists the binaries the caller could attach through a binary link -- held by items where they may see them, or
      uploaded by them -- of the type the link accepts, newest first, by filename; rights in SQL. The Binaries tab's
      "Choose a stored binary" picker uses it (2026-12-16).
    - Labels (2026-12-16): the schema editor's item-item card is "Item links"; the item pane's tab is "Linked items".
    - Role warnings name unseen binary links and binary link properties (`BINARY_LINK`, `BINARY_LINK_PROPERTY`);
      access facts say who sees, attaches and detaches a type's binary links (changeset impact).

- **Phase 6d, content by path: built 2026-12-16** (decisions in §10).
  - `ItemBinaryContentController`: `GET /api/items/{itemId}/binary-links/{linkId}/content` and
    `.../binaries/{binaryId}/content`; `EntityReadService.binaryContent` checks the item type, the item's categories and
    the binary link's read grant, and for a derived binary `BinaryReadService.reaches` (binary links walked from the
    root through binaries made from another only). Not found alike for missing and unseen.
  - `BinaryController`: `GET /api/binary/{id}` removed; `GET /api/binary/uploads/{id}/content` for the uploader (or an
    admin). `BinaryResponses`: ETag, `private, no-cache`.
  - Binary Read no longer builds urls; `ProjectedBinary.withUrls` lets the composer set them (`BinaryAddresses`):
    item binaries and what's nested under them, display binaries, the stored-binary picker (uploads by the upload path).
  - `ProjectionEngine` no longer takes a base url.
  - Full build 1,977 green; benchmark `binary-6d-after` against `binary-6c-after`: every scenario within +10%. Checked in
    the running UI: the item pane's preview loads through the item path; 304 on a repeat with the ETag.
  - Not yet: Range requests; the DAM module's and peering's routes (their repos).
- **Phase 7, performance gate: first run 2026-12-16** (`binary-phase7`; 10,000 videos × 10 derivatives, against 100
  videos; medians in ms, admin / reader):

  | Scenario | 100 videos | 10,000 videos | Ratio |
  |---|---|---|---|
  | video: keyframes | 3.61 / 3.79 | 4.72 / 5.00 | 1.3× (flat) |
  | binary: linked items | 1.13 / 1.10 | 1.25 / 1.13 | 1.1× (flat) |
  | videos: page with binaries | 4.14 / 4.41 | 14.01 / 12.93 | 3.4× / 2.9× |
  | binary: attachable | 2.28 / 2.17 | 34.54 / 21.84 | 15× / 10× |

  Existing scenarios unchanged against `binary-6d-after` (within +8%). The page's growth matches a page of 10,000
  products (14.6 ms): the item page's own count, not binaries. The stored-binary picker grows with every binary
  held or uploaded (it counts and groups them all). Gate not yet passed; next steps to agree.
- **Phase 7: passed 2026-12-16** (`binary-phase7-3`), after three changes:
  - The page scenario is timed with and without binaries; the gate holds what binaries add to it (the page's own cost,
    sorting every item by name to find the first 50, is the item projection's and grows as a page of products does).
    A difference under 1 ms counts as 1 ms.
  - The stored-binary list reads newest first, a chunk at a time, keeping each binary once, until the page is full;
    `more` replaces an exact total. Indexes: `register_item_binary_link (created_date DESC, id DESC)` (committed),
    `register_binary (created_by, created_at DESC, id DESC)` (uploads).
  - `register_item (item_id)`: item lookups by id (a page's binary links and categories, staging, commits) scanned the
    whole table, an older gap the reader's page paid twice.

  | Scenario (admin / reader) | 100 videos | 10,000 videos | Ratio |
  |---|---|---|---|
  | video: keyframes | 3.84 / 4.02 | 3.84 / 4.03 | 1.0× |
  | binary: linked items | 1.13 / 1.18 | 1.21 / 1.13 | 1.1× / 1.0× |
  | binary: attachable | 2.01 / 1.62 | 1.75 / 2.41 | 0.9× / 1.5× |
  | what binaries add to a page | 2.01 / 1.52 | 2.98 / 0.40 | 1.5× / 0.3× |

  Existing scenarios within ±11% of the previous run. The reader's page without binaries showed +16% (8.70 → 10.08 ms)
  against a page with binaries that got faster (12.46 → 10.48): run-to-run noise between two single runs, to watch.
- **Sonar cleanup, 2026-12-18:** the pushed branch's 66 issues and 78.8% new-code coverage (gate 80%). Fixed: a possible
  NPE reading a system binary's provenance, duplicated literals, complexity splits (`BinaryAssembly` out of
  `BinaryProjectionEngine`, `ItemBinaryLinkEdit` out of `ItemEditReader`), and `RoleChecks.checkBinaryLinkChange` now
  takes a `ProposedBinaryLinkChange`, as `checkLinkChange` takes a `ProposedLinkChange`. Left open on purpose: the two
  `<track>` warnings on the inspector's video/audio, until captions are loaded with binary–binary links. New UI tests:
  `ItemPaneBinariesUiTest` and binary-link editing in `SchemaEditingUiTest`; the canvas binaries stay untested while
  they're a prototype. Refactors only, so no benchmark.
- **Peering merged into the starter, 2026-12-19:** `ntrloc-peering` now lives in `domain-graph-starter`
  (`org.ntrloc.peering`, package kept for `ntrloc-peering-copies`); its tables are in the baseline migration, and its
  controllers carry the same `ntrloc.peering.domain` condition as its auto-configuration, since runtimes scan `org.ntrloc`.
  Coverage: `PeeringIntegrationTest` runs two whole domains side by side (`PeeringDomain`), and `PeeringUiTest` drives
  the Peering screen in both; copy-holding paths stay with `ntrloc-peering-copies`. The 72 peering Sonar issues were
  fixed by extraction and constants. Behaviour changes: the content push checks length and SHA-256, not MD5 (storing
  recomputes every hash), and `Dialog` is capped at the window height with a scrolling body. Found, not fixed: renaming
  a lent type at its source stops it being lent, since lends name types by name.
---

## 8. Standing rules

- No commits from tooling. The user commits.
- No company names in notes or docs.
- Item and link tables, queries and behavior stay unchanged (§9).

---

## 9. The item side: what this may touch

Each of these needs an explicit decision before it happens:

- **Binary links replace binary properties, and link tables are renamed by both ends: decided (2026-12-15).** See
  §5.3. Benchmarked after the rename, which should change nothing.
- **Renaming `register_binary_property` to `register_item_binary_property`: decided and done (2026-12-14, phase 3).**
- **Generalizing projection code: decided (2026-12-14).** The projection classes (`ProjectionEngine`,
  `RegisterQueryExecutor`, spec and result records) are refactored into what items and binaries share (properties,
  links, predicates, facets, sorting and paging, result shape) and what is item-only or binary-only (§5.1). Item
  behavior stays unchanged, and the projection benchmark is checked against a baseline after each step.
- **Per-level link controls for items**, if we want them once binaries have them.

---

## 10. Open questions

**Decided (2026-12-14)**
- **A. No ledger** for binary facts, and whether there's any binary history is internal to the subsystem (§4).
  Versioning observations is an internal choice too.
- **Provenance** is set once, by whoever first created the binary (§3.2).
- **Binary links are made only by the system** for now (§3.3), with one table per link type.
- **"Binary type"**, not "nature" (§3.1).
- **B. Separate schema tables** for binary types, traits, link types and properties, parallel to the item ones.
- **Binary types are declared through a registrar**, seeded from code; editable later if needed (§3.1).
- **One table per binary type**, as item types have (§3.2).
- **Binary links mirror item links** (§3.3): no link name, perspectives on a type or trait with their own cardinality,
  limits said with traits. Keyed limits are noted, not enforced.
- **Only roots are shared by content**; everything the system makes is its own binary (§3.2).
- **"Conversion" covers size changes too** (a thumbnail); the term may change later.

- **Item–binary links are separate from item–item links** throughout: schema, grants, register, projections
  (2026-12-15, §5.3). Item–item grant tables are renamed to match (`category_grant_item_item_link_…`).
- **Binary-link perspective names are their own namespace** per item type, as item-link perspectives are; a name may
  repeat a property's or an item-link perspective's (2026-12-15).
- **Names in code:** item–item mutation and ledger types are `ItemLink…` / `ITEM_LINK_*`, leaving `BinaryLink…` /
  `BINARY_LINK_*` for item–binary ones; `BinaryLink…` inside the binary package keeps meaning binary–binary
  (2026-12-15).
- **Only the item end of an item–binary link is a perspective**; it names the accepted binary type or trait. The
  binary end is generic (2026-12-15, §5.3).
- **Binary links** (2026-12-15): binaries are a third sibling of properties and item links, named by the other end
  from where you stand; three pairings, item before binary; tables renamed to match (§5.3).

- **The display binary** is one of the item type's own or inherited binary-link perspectives with a maximum of 1
  (`0..1` or `1..1`); the binary held through it represents the item (2026-12-16).
- **Discovered binary properties are counted on the binaries**, per binary type, as metadata is extracted; never from
  an item's side. Attaching and detaching don't touch them, so `BinaryAttachmentReconciler` and the per-property
  counts go. The `File.content.metadata.*` search columns go too: finding items by a linked binary's discovered
  properties comes back with filtering across links, a later phase (2026-12-16).
- **No built-in filename (revised 2026-12-16):** `filename` is an ordinary link property, declared only on the binary
  links that want one; nothing fills it in. The earlier built-in field (column, mutation field, picker filter) is gone.
- **An item's binaries project as the binaries themselves (2026-12-16):** each entry under `binaries.<link>` is the
  `ProjectedBinary`'s fields, with `link: {linkId, properties}` beside them; no attach date. Binary–binary links keep
  the link-first shape. Every projected binary carries `hash: {sha256, md5}`; empty `properties` and `links` are left
  out.
- **6d, content by path (2026-12-16):** `GET /api/items/{itemId}/binary-links/{linkId}/content` serves the binary an item
  holds; `.../binaries/{binaryId}/content` one reached from it through binary–binary links (checked reachable). The
  caller must read the item and that binary link on one of its categories; derived binaries carry their root's rights.
  `GET /api/binary/{id}` goes; uploads stay, and `GET /api/binary/uploads/{id}/content` serves an upload to its
  uploader only. Projected URLs (display binary, item binaries, the stored-binary picker) are these paths, built where
  the item and link are known; `ProjectionEngine` loses its unused base URL. Responses: ETag, `private, no-cache`.
  Internal readers keep reading by id. The DAM module's and peering's routes move in their repos.
- **Who uploaded a binary is shown (2026-12-17):** a person's upload projects `provenance.uploadedBy: {email}`, resolved
  as an item's `createdBy` is (`ProjectedUserInfoEnricher.enrichBinaries`).
- **Item–binary link events (2026-12-17):** `ItemBinaryLinkEvent.Created`/`Deleted` (item, item type, perspective,
  link, binary), published by the ledger coordinator inside the committing transaction: for a link committed, detached,
  or gone with its item. Never for staged, aborted or previewed changes; none for link property changes. Peering proxies
  hold no binary links yet; whether lent ones publish is decided with lending.
- **Byte ranges on the content routes (2026-12-17):** one range is 206 with `Content-Range`; several ranges, an unreadable
  `Range`, or an `If-Range` other than the ETag get the whole content (200); a range starting past the end is 416
  (`Content-Range: bytes */length`). Every 200 says `Accept-Ranges: bytes` (`BinaryResponses`). Build 1,978 green; benchmark
  `binary-ranges` against `binary-phase7-3`: no regressions, binary traversal flat (largest 1.42x).
- **New items with binaries; binary properties as one tree (2026-12-17):** the create schema lists the binary links a
  creator may fill (required ones, those a creator role includes; all for an admin), and the inventory's new-item
  inspector uploads files for them, sent with the item in one request. A binary's `properties` are its declared ones
  beside the `extracted` and `calculated` groups, all by default (see §10); the Binaries tab shows them as a tree.
  Build 1,975 green; benchmark `binary-properties-tree` against `binary-phase7-3`: no regressions (largest +9.1%).
- **Binaries on the inventory canvas, read-only (2026-12-17):** binaries are nodes of their own (thumbnails for images),
  item–binary and binary–binary links dashed lines. An item's expand menu adds its binary links; a binary's, its binary
  type's binary links (`GET /api/admin/binary-schema/types/{name}/perspectives`) and, for a root, `linkedItems`. Each
  binary node remembers the item and binary link it was reached through, plus the hops since, and reads its content
  and further links through that path (the item projection, followed by name). The inspector shows a binary's content,
  facts, provenance and properties tree, and a binary link's properties. The inventory's item inspector drops the
  Binaries tab; the search item pane keeps it. Editing on the canvas (attach by drawing, detach, upload node) is next.
- **Peering in 6c carries only the display binary:** the source sends it (id, mime type, url) instead of naming a
  property. Lending binary links to peers comes in a later phase (2026-12-16).

**Before phase 1**
- None left.

**Before phase 3**
- **The original filename.** It differs per upload, and provenance records only the first, so it belongs to the
  context: a property of the binary link (§5.3). Confirm.
- **Removing binaries vs item history** (deferred to binary removal, 2026-12-17). Item ledger entries hold binary ids. If a binary nothing uses any more is
  ever removed, an earlier item revision or a replay can point at a missing binary. Either `linkedItems` counts the
  ledger as well as the register, or item history accepts that. This touches the item side (§9).

**Decided before phase 5 (2026-12-14)**
- **Parallel families over shared parts** (§9): binary and item specs, explicit projections and executors stay
  separate; the predicate types, comparisons, value types, paging and the JSONB condition and cast SQL are shared.
- **Scope** is a set of binary ids the caller hands `BinaryReadService.project`; no HTTP endpoint until phase 6,
  when Entity Read works it out from visible items. An SQL-condition scope can follow if the performance gate needs it.
- **Provenance in results:** the system's tool, version, profile, parameters and `madeFrom`; for a person's upload,
  only that a person did. Whether to name them is decided with phase 6's rights.
- **No facets for binaries yet**; added when something needs them.
- **A binary's properties are one tree, as an item's properties and groups are** (2026-12-17, replacing a flat
  `discovered` map of selected paths): declared properties at the root, beside the groups `extracted` and
  `calculated` as extraction recorded them (stored under those keys; `extracted` was `metadata`). All of them by
  default; a list names declared properties, groups or paths, returned nested. Binary types can't declare those two
  names. Filtering on discovered properties comes later (definitely), sorting possibly (§5.2).

**Later**
- Anchored facts: always their own tables, or also projectable as links?
- Sandboxes and peering: binaries are global, so how do sandbox items and proxies reach them?

---

## 11. Reference: the tracers

- **Use cases** explored in the tracers, and how each looks in this model: `ntrloc-binary-use-cases.md`.
- **The tracer code** was removed from core on 2026-12-14 (core reverted to `1f7492a4`, except
  `media_processor.proto`, which the media processor is built against). It's kept, with a patch that reproduces it,
  in `~/Documents/Projects/ntrloc-snapshots/2026-12-14-binary-tracer/` (see its README).
- **Databases** that ran the tracer migration (`V1_0_0_2__binary_derivative.sql`) still have `binary_derivative` and
  its Flyway history row. Clean them up or reset them before running the reverted core.
- **The DAM module** (experimental repo) still calls the tracer's derivative API. It's brought in line after the
  core refactor.
