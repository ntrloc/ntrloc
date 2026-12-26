# org.ntrloc.graph.inventory.binary.storage (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## BlockDeviceBinaryStorageAdapterTest

### `BlockDeviceBinaryStorageAdapterTest`

permanentRelativePath is the storage layer's own notion of binary identity -- it has to key on all
three of sha256, md5 and length, matching register_binary's compound UNIQUE(sha256, md5, length)
constraint (see that table's own DDL comment), so the DB and the filesystem can't disagree about
what counts as "the same content." A real upload can't be made to exercise the "matching hashes,
different length" case -- that would require an actual hash collision -- so this asserts the
path-construction logic directly instead, package-private for exactly this reason.

## HashingBinaryDataWriterTest

### `HashingBinaryDataWriterTest`

HashingBinaryDataWriter.close() has no way to produce a hash except by reading the two
MessageDigest fields wrapped by DigestOutputStream in the constructor -- so a correct result here
is only possible if every write() actually flowed through those digests. This pins that down
directly: an independent MessageDigest, fed the exact bytes captured at the destination stream,
must agree with what close() reports, across many separate write() calls the way the real upload
path calls it once per network chunk.
