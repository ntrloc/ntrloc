# Binary space: changes for downstream modules

A summary of the binary-space refactor (2026-12-16/17, branch `feature/arch-refactor`) for modules that read or write
binaries, such as the DAM and peering modules. Full plan, decisions and progress: `docs/ntrloc-binary-space-plan.md`
(§10 decisions, §7a progress). The baseline migration changed: reset any local database.

## Model
- Binaries are no longer a property type. `PropertyType.BINARY` is retired, along with `register_item_binary_property`,
  `BinaryAttachmentReconciler` and the `File.content.metadata.*` search columns.
- An item type has properties, **item links** and **binary links**. A binary link is a sibling of item links, with:
  - a cardinality;
  - the binary type or trait it accepts (optional: any binary);
  - optional link properties;
  - its own grants.
- Only the item end of a binary link is a perspective. A binary sees every item holding it generically, as `linkedItems`.
- Binary–binary links (keyframes, conversions, crops, …) are separate and have link properties (e.g. `offsetMs`).
  Derived binaries carry `made_from`.
- **Display binary:** a binary-link perspective, own or inherited, that allows at most 1 binary. It is set with
  `SetDisplayBinaryMutation(itemTypeId, perspectiveId)`.
- **No built-in filename.** A binary link that wants one declares `filename` as an ordinary link property. Nothing fills
  it in automatically.
- `BinarySchema.fallbackType()` (was `unknown()`) is the binary type for what isn't recognized.
- **Discovered binary properties** are counted on the binaries, per binary type, at extraction; never from an item's
  side.

## Writes
- `POST /api/mutation`: `MutationRequest { items, itemLinks, binaryLinks, commit }`. Each `binaryLinks` entry is one of:
  - `{type: "CREATE", item: {type: "EXISTING", itemId} | {type: "NEW", refId}, perspectiveName, binary: {type: "ID", id} | {type: "FILE", name}, properties}`:
    a `FILE` is a file yet to be uploaded; `/api/mutation/validate` counts it toward the binary link's cardinality,
    `/api/mutation` refuses it
  - `{type: "UPDATE", linkId, properties}`
  - `{type: "DELETE", linkId}`
- A non-admin may attach only a binary they could see held through a readable binary link, or one they uploaded.
  Otherwise the error is "Unknown binary".
- Upload: `POST /api/binary/upload` (multipart). The response's `Location` is `/api/binary/uploads/{id}/content`.
- A new item can be created holding binaries: `binaryLinks` CREATE entries with `item: {type: "NEW", refId}` in the same
  request. One with a required binary link (min ≥ 1) must be.
- `GET /api/schema/create`: each type has `binaryLinks`, by name: `{description, accepts, min, max, properties,
  groups}`. Listed are the required ones, those a creator role includes, and, for an admin, all of them. Properties are
  what may be set on the link when creating.
- Schema mutations: `CREATE_BINARY_LINK`, `UPDATE_BINARY_LINK_PERSPECTIVE`, `DELETE_BINARY_LINK`, and `ADD_PROPERTY` with
  `parentKind: BINARY_LINK`.
- `GET /api/admin/binary-schema/acceptable` lists the binary types and traits a binary link can accept.
- `GET /api/admin/binary-schema/types/{name}/perspectives` lists a binary type's binary links (own, inherited and from
  traits): `[{name, description, target, max}]`.

## Content by path (`/api/binary/{id}` is removed)
- `GET /api/items/{itemId}/binary-links/{linkId}/content`: the binary the item holds.
- `GET /api/items/{itemId}/binary-links/{linkId}/binaries/{binaryId}/content`: a binary reached from it through
  binary–binary links, with the root's rights.
- `GET /api/binary/uploads/{id}/content`: an upload, to its uploader or an admin only.
- Rights: the caller must be able to read the item and the binary link. Anything else is 404, alike for what isn't
  there and what the caller may not read.
- Headers:
  - `ETag` is the sha256; `Cache-Control: private, no-cache`; `If-None-Match` gives 304.
  - `Accept-Ranges: bytes`. One `Range` gives 206 with `Content-Range`. Several ranges, an unreadable `Range`, or an
    `If-Range` other than the ETag give the whole content (200). A range starting past the end gives 416.

## Projections
- `POST /api/projection/item` and `/api/projection/collection` take an optional `binaries` spec:
  - omitted: every binary link is followed one hop;
  - `{}`: no binaries;
  - by name, e.g. `{"cover": {filter, sortField, sortDirection, limit, properties, links: {"imageConversions": {…}}}}`.
  - Binary–binary links are followed only when named.
- Each entry is the binary itself, with the link it's held through beside its own fields:

  ```json
  "binaries": { "cover": [ {
      "binaryId": "…", "binaryType": "raster", "mimeType": "image/png", "length": 179,
      "hash": { "sha256": "…", "md5": "…" },
      "url": "…/api/items/{itemId}/binary-links/{linkId}/content",
      "provenance": { "origin": "PERSON", "uploadedBy": { "email": "…" } },
      "createdAt": "…",
      "properties": { "width": 1920, "extracted": { "exif": { "Make": "…" } }, "calculated": { … } },
      "links": { "crops": [ { "linkId": "…", "properties": { "x": 0.25 }, "createdAt": "…", "binary": { … } } ] },
      "link": { "linkId": "…", "properties": { "caption": "First edition" } }
  } ] }
  ```

  - A binary's `properties` are shaped like an item's properties and groups. The properties its binary type declares
    are at the root. Beside them are two groups as extraction recorded them, nesting and lists included: `extracted`
    (read off the content) and `calculated` (worked out from that). A binary type can't declare a property named
    either.
  - By default all of them are returned. A `properties` list names what to return instead: a declared property
    (`width`), a whole group (`extracted`) or a path in one (`extracted.exif.Make`). Named paths come back nested in the
    same shape. Filters and sorts still use declared properties only.
  - The stored key for extracted values is now `extracted` (it was `metadata`), as are the discovered-property paths
    (`extracted.exif.Make`). There is no separate `discovered` map any more.
  - Empty `properties` and `links` are left out.
  - A system-made binary's provenance is `{origin: "SYSTEM", tool, version, profile, parameters, madeFrom}`.
  - Binary–binary links keep the link-first shape: `linkId`, `properties`, `createdAt`, then the `binary`.
- `"includeDisplayBinary": true` adds `displayBinary: {id, mimeType, url}`.
- `POST /api/projection/binary/linked-items {binaryId, …}`: the items holding a binary, as far as the caller may see.
- `POST /api/projection/binary/attachable {itemTypeName, binaryLink, offset, limit}` returns
  `{binaries: [ProjectedBinary], more}`: binaries the caller sees held, and their own uploads, of the type the link
  accepts, newest first. There is no filename filter.
- An item projection's `edit.binaryLinks.<name>` is `{attach, detach, properties: […]}`, the caller's rights on that
  binary link.

## Events
- `ItemBinaryLinkEvent` (`db/partition/register/event`): `Created` and `Deleted`, each
  `(itemId, itemTypeId, perspectiveId, linkId, binaryId)`. `ItemBinaryLinkListener` is alongside.
- `LedgerRegisterCoordinatorImpl.commit` publishes them inside the committing transaction, at commit only: never for a
  staged, aborted or previewed change.
  - `Created`: each item–binary link committed.
  - `Deleted`: each one deleted, by a detach or by deleting the item.
- A listener that writes (e.g. starts a process) commits or rolls back with the change. One that should see only
  committed changes uses `@TransactionalEventListener(phase = AFTER_COMMIT)`.
- Changing a link's properties publishes nothing. Peering proxies hold no binary links yet, so they publish nothing;
  decide when binary links are lent.
- This replaces the old `BinaryAttachmentEvent` (`Attached`/`Detached`), which `BinaryAttachmentReconciler` fired.

## Roles and grants
- `RoleChecks.checkBinaryLinkChange(userId, groupIds, ProposedBinaryLinkChange, itemCategoryIds)`: the change is one
  record, `(change, itemId, itemTypeId, perspectiveId, linkTypeId, properties)`.
- Roles carry `binaryLinks`, one per perspective: see, attach and detach, plus reading and writing link properties.
- `UserGrantsView` provides `mayReadBinaryLink`, `mayCreateBinaryLink`, `mayDeleteBinaryLink`,
  `mayRead/WriteBinaryLinkProperty` and `binaryLinkReadThrough()`.

## Peering
- The source sends the display binary itself, `{id, mimeType, url}`, not a property name.
- Lending binary links to peers comes later.
- Peering is part of `domain-graph-starter` (`org.ntrloc.peering`); runtimes drop their `ntrloc-peering` dependency.
  Its tables are in the starter's baseline migration, so an existing database is recreated.
- A pushed copy's content is checked by length and SHA-256 only.

## Later
- Searching items by their linked binaries' discovered properties.
- Indexes for sorting by property.
- A way for the stored-binary picker to reach older binaries.
- Binary removal, and what it means for item history.
- The DAM and peering modules (their own repos) move to the content routes and projection shape above.
