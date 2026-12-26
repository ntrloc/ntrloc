# org.ntrloc.graph.inventory.binary.storage

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## BlockDeviceBinaryStorageAdapter

### `BlockDeviceBinaryStorageAdapter#permanentRelativePath(String, String, long)`

Keyed on all three of sha256, md5 and length -- matching register_binary's own compound
UNIQUE(sha256, md5, length) constraint -- so the two layers can't disagree about what counts
as "the same content." Package-private (not private) so BlockDeviceBinaryStorageAdapterTest can
assert directly that two different lengths produce two different paths even when both hashes
happen to match, a case a real upload can't be made to exercise (that would require an actual
hash collision).
