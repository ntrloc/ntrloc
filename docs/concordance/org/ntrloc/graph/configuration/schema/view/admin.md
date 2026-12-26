# org.ntrloc.graph.configuration.schema.view.admin

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## AdminItemLinkPerspectiveView

### `AdminItemLinkPerspectiveView`

References: docs/ntrloc-schema-evolution-plan.md

## AdminPropertyGroupView

### `AdminPropertyGroupView`

A property group is purely structural: it names a place in the tree (paths, name scoping) and
holds properties and further groups. It has no value and is never grantable. Properties and
groups are separate lists, not one mixed list, so the difference between the two kinds is carried
by the types rather than by an instanceof check in every consumer. definedIn, when set, is the
trait or supertype an item type got the group from.

## AdminSchemaView

### `AdminSchemaView`

References: docs/ntrloc-schema-evolution-plan.md step 1.2
