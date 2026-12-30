# org.ntrloc.graph.configuration.schema.view.admin

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## AdminItemLinkPerspectiveView

### `AdminItemLinkPerspectiveView`

References: docs/ntrloc-schema-evolution-plan.md

## AdminPropertyDefinitionView

### `AdminPropertyDefinitionView#usableAsFacet()`

Facetable is an explicit admin declaration (schema_property.facetable), not inferred purely
from shape -- see SchemaMutationValidation.requireFacetableEligible's own comment on why.
The structural check stays here too, not just at mutation time: it's what keeps an admin's
"facetable" flag from ever being treated as usable before a controlled-list-backed
property's list is actually attached (a real, normal sequencing gap in the admin workflow --
attaching a list requires the property to already have an id), rather than rejecting that
sequencing outright the way mutation-time validation does for combinations that could never
be valid. Not restricted to STRING -- any type a controlled list can back (see the admin
UI's own CONTROLLED_LIST_TYPES) is eligible once one is actually attached; BOOLEAN is the
one type that's facetable without a controlled list at all, since true/false is already a
closed set.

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
