# org.ntrloc.graph.inventory.binary (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## BinaryContentEventPublishingIntegrationTest

### `BinaryContentEventPublishingIntegrationTest`

Proves BinaryStore.insert()'s own fresh-insert detection ("publish Created once
per genuine insert, never on a dedup hit") directly at the event-publish boundary -- deliberately
NOT via job-table row counts of a process a listener starts (the wrong tool for this specific claim): any assertion that depends on comparing job
counts across two separate actions races Flowable's own already-running async job executor, which is
fast enough to sweep the first no-op job while the second store() call is still doing its own real
hashing/disk I/O -- confirmed empirically, and true regardless of how tightly the reads bracket each
action. This sidesteps that entirely: the listener is registered directly on the running
ApplicationContext (ConfigurableApplicationContext.addApplicationListener), not as a bean, so this
class keeps sharing the exact same cached Spring context every other AbstractIntegrationTest
subclass uses. A @TestConfiguration nested bean was tried first and rejected: it changes the bean
graph, which forks a *second*, separately-bootstrapped context (its own ProcessEngine, its own async
job executor thread) that ends up running concurrently against the same shared Postgres
testcontainer as every other test class -- two independent executors racing to claim rows out of one
process_job table, which is a strictly worse version of the exact cross-context race this whole file
exists to avoid. Registered listeners aren't beans, so publishEvent() delivers a raw POJO wrapped as
PayloadApplicationEvent -- unwrapped by hand below, same as @EventListener does automatically for a
BinaryContentListener bean's method.

## BinaryStoreIntegrationTest

### `BinaryStoreIntegrationTest`

Covers BinaryStore.store()/retrieve()/getBinary(ies)() end-to-end against
the real block-device storage adapter configured for tests (see application.yml's
binary.storage.block.location) -- store() and the storage adapter are tested together
deliberately, since store()'s own correctness (computing the right hash, writing through the
adapter, then keying the DB row on that hash) can't be verified without a real adapter round
trip. BinaryContentEvent.Created publishing -- once on a fresh insert, not at all on a dedup hit --
is instead covered by BinaryContentEventPublishingIntegrationTest, in this same package: a plain,
manually-registered listener bean, not @RecordApplicationEvents (which showed unexplained
cross-test pollution when tried inside this file's own 15-test class) and not job-table row counts
(which race Flowable's async job executor for any claim spanning two separate actions).

### `BinaryStoreIntegrationTest#getBinary_whenMetadataIsNotAJsonObject_returnsNullMetadataInsteadOfThrowing()`

parseMetadata()'s catch block has no real write path that reaches it -- store() always writes
a well-shaped object (see metadataJson()), so the only way to exercise the parse-failure branch
is to put a wrong-shape-but-syntactically-valid JSON value there directly, after the fact. A
JSON array, not literally invalid text: Postgres's jsonb column type rejects malformed JSON
outright at the SQL level, so "invalid JSON" here has to mean "valid JSON, wrong shape for
Map.class" instead. Exists as a defensive fallback, not a documented possibility.

### `BinaryStoreIntegrationTest#insertingBinaryContent_deduplicatesOnlyWhenSha256AndMd5AndLengthAllMatch()`

A real upload can't be made to produce two matching hashes with a different length -- that
would require an actual hash collision. This drives the constraint directly instead, proving
the roots' compound unique (sha256, md5, length) is genuinely three-column: a length mismatch is a
distinct row (the case the constraint exists to catch -- see the DDL's own comment), while an
exact repeat of all three is still deduplicated exactly as a single-column sha256 key would be.
