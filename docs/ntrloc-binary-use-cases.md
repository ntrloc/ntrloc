# ntrloc — Binary Use Cases

> **Explored 2026-12-12 to 2026-12-14** in tracer bullets built in the commercial DAM work. These are concrete cases
> we've worked through end to end, kept as reference for `ntrloc-binary-space-plan.md`. Each one gives what was
> built, what it showed, and how it looks in the planned model. The tracer code was removed from core afterwards; a
> snapshot is kept outside the repos (see the plan's §11).

---

## UC1. Cover renditions from a print master

**The case.** A Cover item's `data` holds its print master, typically an EPS or a high-resolution TIFF, often in
CMYK. People rarely use the master directly. Day to day they need web-ready versions: a full-size sRGB JPEG, and
smaller sizes for listings and thumbnails.

**As built.** When content was attached to `Cover.data`, the system made, once per root:
- `fullSizeRendition`: an sRGB JPEG from the root;
- `500pxRendition` and `100pxRendition`, made from the full-size rendition.

Each rendition's metadata was extracted exactly like a root's (dimensions, color space, hash). The renditions were
returned by projections only when asked for, and served through the item, so the caller's rights applied.

**What it showed.**
- **Content is shared.** Two covers holding the same EPS reached the same root binary and the same renditions, and
  nothing new was made. Deleting the first cover left the second's renditions intact. Binaries are identified by
  their content, so one binary can appear in several contexts across items.
- **Recognition matters.** An EPS is detected as `application/postscript`, not `image/*`, so metadata extraction
  skipped it at first. What a file *is* has to be recognized from its content, not assumed from its mime type.
- **Print masters have no pixel size.** An EPS is measured in points. "Full size" depends on the density it's
  rendered at: 300 dpi gave 4999×7499, while the metadata reader's 72 dpi default reported 1199×1799. What "full
  size" means for a print master is a question for defining derivatives.
- **Derivatives are used as much as roots**, so projections must be able to return them, but only when asked.

**In the planned model.**

| Binary | Type | Provenance |
|---|---|---|
| M (EPS) | image / vector | a person: uploaded by (user), (date) |
| F (JPEG) | image / raster | the system: profile `fullSize` (sRGB, 300 dpi), made from M |
| R500, R100 (JPEG) | image / raster | the system: profiles `500px` and `100px`, made from F |

| Link | Type | Source → target | Link properties |
|---|---|---|---|
| | rendition | M → F | none |
| | rendition | M → R500 | none |
| | rendition | M → R100 | none |

All three link to the **original** M, though the smaller ones were made from F (plan §3.3e). Both covers'
`data` → M. From M, "used by" returns both covers, each only if the caller can see it.

---

## UC2. Video: playback, keyframes and transcript

**The case.** A Video item's content is whatever a person uploaded, here a 31-second, 60 MB iPhone MOV. People need
to play it in a browser, see its scenes at a glance, and read or search what's said in it. Searching what's said is
how people actually find video (`ntrloc-content-model.md` §12.4 in the experimental repo).

**As built.** When content was attached, the system made, once per root:
- `mp4Rendition`: H.264/AAC MP4 with the index first, the one format every browser plays (60 MB MOV → 42.7 MB in
  8 s);
- `keyframe_0001…`: PNG frames at scene changes, made from the MP4 so their offsets match what people watch (3
  frames at 3937, 15349 and 26760 ms), with each offset recorded;
- `transcript`: SRT subtitles from speech recognition (whisper), also made from the MP4 (5–6 cues).

The MP4 was served with byte ranges, so it plays and seeks in a browser.

**What it showed.**
- **Derivatives have meaning beyond "derived".** A keyframe has a position in the video, and a transcript has a
  language. A single generic derivative relationship had nowhere good to put those facts.
- **The same relationship can come from the system or a person.** A transcript could be machine-made or a vendor's
  professional SRT. Which one it is matters (a better model can redo the first, never the second), and it's a fact
  about the transcript, not about the link to it.
- **Recognition again.** Every MP4 was labelled `video/quicktime` until detection read the file's `ftyp` brand.
- **Quality depends on configuration.** The default speech model gave a rough transcript; a larger model was
  noticeably better and still fast.
- **Scene detection fires early.** Two of three keyframes were mid-dissolve.

**In the planned model.**

| Binary | Type | Provenance |
|---|---|---|
| A (MOV) | video | a person: uploaded by (user), (date) |
| B (MP4) | video | the system: ffmpeg, profile `playback`, made from A |
| K1–K3 (PNG) | image / raster | the system: ffmpeg scene detection, profile `keyframes`, made from B |
| T (SRT) | text / subtitles | the system: whisper-cli `small.en`, made from B |

| Link | Type | Source → target | Link properties |
|---|---|---|---|
| L1 | rendition | A → B | none |
| L2–L4 | keyframe | A → K1, K2, K3 | `offsetMs` 3937, 15349, 26760 |
| L5 | transcript | A → T | `language` en |

An item projection follows `data` into binary space:

```
Video V
└ data → A  (video, duration, dimensions, url)
   ├ renditions:  B
   ├ keyframes:   K1 @3937 ms, K2 @15349 ms, K3 @26760 ms   (sorted by offsetMs)
   └ transcripts: T (en)
```

In reverse, from K2 (say, an image search hit): `keyframeOf` → A at 15349 ms, then "used by" → V in the context `data`,
only if the caller can see V.

---

## Cases discussed but not built

- **Finding video by what's said in it**: full-text search over transcripts, and search by named entities. Validated
  in practice as the way people find video.
- **People and objects in images**: detected without names, identified later by a person, as in consumer photo apps.
- **Similar images**: vector-based similarity search, a long-standing request.
- **Supplied derivatives**: an agency's rendition or a vendor's transcript attached by a person. These can't be
  regenerated.
