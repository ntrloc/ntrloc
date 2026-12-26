# org.ntrloc.graph.inventory.binary

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## BinaryContentEvent

### `BinaryContentEvent`

Published by BinaryStore whenever a register_binary row is genuinely inserted for
the first time -- never on a dedup hit (two uploads of identical bytes only ever publish this
once, since Postgres's row lock during the upsert only lets one of them observe the fresh insert).
Deliberately bound to the content, not to any item that later references it: extraction is a fact
about the bytes, computed once per sha256/md5/length regardless of how many items point at them.

## BinaryController

### `BinaryController#upload(HttpServletRequest, Authentication, String)`

Spring MVC has no multipart handling that doesn't fully parse the request (via
request.getParts()) before this method runs -- spring.servlet.multipart.enabled=false
(application.yml) turns that off entirely, so this gets the raw, still-unconsumed
HttpServletRequest instead. JakartaServletFileUpload's *streaming* API
(getItemIterator, not parseRequest) reads bytes directly off the request body as they
arrive, one FileItemInput at a time -- the servlet-world equivalent of what
Flux<PartEvent> gave under WebFlux, and the reason this library is here at all rather
than just MultipartFile. The returned iterator is single-pass: each item's stream must be
consumed (or at least advanced past) before the next item becomes available, since both
read directly off the one underlying request stream.

## BinaryDescribed

### `BinaryDescribed`

References: materialized-proxies-design §9.10

## BinaryDynamicPropertyRegistrar

### `BinaryDynamicPropertyRegistrar`

References: docs/ntrloc-dynamic-properties-design-notes.md §10, §10

## BinaryLinked

### `BinaryLinked`

References: materialized-proxies-design §9.11

## BinaryProvenance

### `BinaryProvenance`

References: docs/ntrloc-binary-space-plan.md §3.2

## BinaryReadService

### `BinaryReadService`

References: docs/ntrloc-binary-space-plan.md §4

### `BinaryReadService#project(Set, BinaryProjectionSpec)`

References: docs/ntrloc-binary-space-plan.md §5

## BinaryStore

### `BinaryStore`

References: docs/ntrloc-binary-space-plan.md §4

### `BinaryStore#READ_BUFFER_SIZE`

Plain blocking read/write loop: content.read(buffer) only returns once the servlet
container has bytes ready, and writer.write(...) only returns once they're flushed to the
underlying storage adapter's own stream -- the chunk size here is just a read buffer size,
not a memory ceiling, since nothing is retained once written beyond the first
ContentTypeDetector.HEAD_BYTES, kept to tell what the content is. This has the same
memory-bounded property the old reactive version built by hand (publishOn(..., 1) +
doOnNext), for free, because a blocking read naturally can't race ahead of the write it's
feeding.

### `BinaryStore.InsertResult`

(xmax = 0) is Postgres's own idiom for "did this INSERT actually insert, or hit the ON CONFLICT
branch" -- xmax is unset (0) on a freshly inserted row, non-zero on one touched by the UPDATE.
BinaryContentEvent.Created only fires on a genuine fresh insert, never on a dedup hit: two
uploads of identical bytes racing each other still only let one of them observe xmax = 0,
since Postgres locks the row during the upsert -- the same guarantee a bespoke job-tracking
check would otherwise need to provide. Nothing transactional calls this method, so the insert's own
transaction has committed by the time the event is published.
A dedup hit on content with no extracted metadata yet publishes BinaryContentEvent.Reused instead, so uploading the
same file again gives it another chance at extraction.

Only roots are shared by content (the partial unique index covers made_from IS NULL): a binary made from another
is always inserted. A new binary's record in its type's table is inserted by the same statement, so the two can't
disagree. A dedup hit inserts nothing there, and keeps its type and provenance.

### `BinaryStore#fields(BinaryContentInfo)`

Mirrors sha256/md5/length/mimeType into the binary's own fields document (alongside, once
extracted, the "extracted"/"calculated" groups updateMetadata below writes) so filter/sort/facet
resolution has one uniform mechanism for every intrinsic binary fact, real-column-backed or not
-- see docs/ntrloc-dynamic-properties-design-notes.md section 8. Safe to write once, here,
alongside the real columns: these four values are write-once, and register_binary rows are never
updated after this insert (except by updateMetadata's own later, narrower field replacement).

### `BinaryStore#updateMetadata(UUID, Map, Map, Map)`

Replaces (not merges) the "extracted"/"calculated" groups of a binary's stored fields with a
freshly (re-)extracted result -- extracted is what the media processor read directly off the
file, derived is what it worked out from that (stored as "calculated"). Diffs the change against what was
there before, and reconciles the dynamic-property registry accordingly -- see
docs/ntrloc-dynamic-properties-design-notes.md section 10. The one write path for both first
extraction and any future re-extraction; there is no separate "first time" method, since the
diff against an empty prior value already behaves correctly as "everything is newly added."
No-op if the binary content row doesn't exist.

FOR UPDATE locks the row for the rest of this transaction -- two concurrent re-extractions of
the same shared register_binary row (the actual race design-notes section 8 left as an open
"cache vs. record" question) at least can't interleave their own read-diff-write sequence here;
the second waits for the first's transaction to commit before reading. That's a narrower
guarantee than a real answer to the cache-vs-record question -- it just stops one specific,
avoidable lost-update within a single call, not the broader "which extraction result should
win" policy question.

The known properties replace the binary's record in its type's table the same way.

## BinaryStoreWriter

### `BinaryStoreWriter#storeQuietly(BinaryProvenance, InputStream, Function)`

References: materialized-proxies-design §9.10

## BinaryUploadMultipartEnvironmentPostProcessor

### `BinaryUploadMultipartEnvironmentPostProcessor`

BinaryController.upload reads the raw, unconsumed HttpServletRequest body itself (via
JakartaServletFileUpload's streaming API -- see that dependency's own comment in pom.xml),
which is fundamentally incompatible with Spring's own multipart resolution also trying to
parse the same body: whichever runs first consumes the stream, leaving nothing for the other,
and with multipart resolution left enabled (Spring Boot's own default), an upload larger than
its default size limits (1MB file / 10MB request) gets rejected with a 413 before this
controller ever sees it. Every application built on domain-graph-starter needs
spring.servlet.multipart.enabled=false for binary upload to work AT ALL -- not a preference a
consuming application might reasonably want to override, a hard requirement of how this is
implemented here. Confirmed via a real production gap: ntrloc-dam's own uploads 413'ing because
nothing told it to set this, since it's a per-application Spring Boot property that doesn't
travel with this jar dependency on its own.

Runs as an EnvironmentPostProcessor (registered in META-INF/spring.factories), same mechanism
and same reasoning as NtrlocTelemetryEnvironmentPostProcessor: this has to win *before* Spring
Boot's own MultipartAutoConfiguration reads this property while deciding whether to create a
MultipartResolver bean at all -- an ordinary @Configuration bean (even one this module already
registers) runs far too late in the startup sequence to influence that decision. addFirst gives
this property source the highest precedence, so a consuming application can't silently break
upload by setting this to true somewhere in its own configuration, by accident or otherwise.

## BinaryWriteService

### `BinaryWriteService`

References: docs/ntrloc-binary-space-plan.md §4, §3.3

### `BinaryWriteService#PEERING_TOOL`

References: materialized-proxies-design §9.10

### `BinaryWriteService#RECEIVED_SOURCE`

References: §9.10, §9.11

### `BinaryWriteService#receivedFrom(String, UUID, String, String, String, Map, UUID)`

References: §9.11

### `BinaryWriteService#receive(BinaryProvenance, InputStream, Description)`

References: §9.10

## ContentTypeDetector

### `ContentTypeDetector`

What content is, from its first bytes: Tika's magic-number detection, which never reads past the start of a file.
BinaryStore keeps that much of each upload as it streams past (HEAD_BYTES) and asks here once it's all stored, so
detection needs nothing from where the bytes end up -- a local disk, S3 or anything else a storage adapter writes to.
Without a file name to go on (stored content has none), the bytes alone decide.

Tika's own signatures are extended by custom-mimetypes.xml, at the root of the classpath, where Tika 3 looks for it:
MP4 video and audio under the generic ISO base media brands (isom, mp42, ...) rather than QuickTime.
