# org.ntrloc.graph.configuration.schema.view (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## UserSchemaIntegrationTest

### `UserSchemaIntegrationTest`

GET /api/schema/projection and /api/schema/create as different users (docs/ntrloc-schema-evolution-plan.md step
5.4): each sees only the types, properties and links their roles reach, by name and without ids -- what may appear on
what they can read, and what they may set and link when creating. Real users, real tokens, real roles.

The fixture: Products (name, required; medium, from a list; secret; a "dims" group with width) with
Covers (title, note, format from the same list), linked Cover "product" (exactly one) to Product
"covers" with link properties active (required), remark and internal; and Hiddens, linked from
Products as "hidden", which nobody but an admin can see.
