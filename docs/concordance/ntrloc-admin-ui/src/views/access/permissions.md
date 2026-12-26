# ntrloc-admin-ui/src/views/access/permissions

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## grantModel.js

### `grantModel.js#groupHierarchy`

Pure logic over permissions and groups. A principal's grants are a list of permissions (the grants
API's shape), each described by:
  { kind: 'itemType', itemTypeId, op }                     op: 'read' | 'create'
  { kind: 'category', categoryId, area: 'item', op }           op: 'read' | 'delete'
  { kind: 'category', categoryId, area: 'property', targetId, op }     op: 'read' | 'write'
  { kind: 'category', categoryId, area: 'linkProperty', targetId, op } op: 'read' | 'write'
  { kind: 'category', categoryId, area: 'perspective', targetId, op }  op: 'read' | 'create' | 'delete'
  { kind: 'category', categoryId, area: 'transition', targetId }
  { kind: 'category', categoryId, area: 'start', targetId }

## useGrantChanges.js

### `useGrantChanges.js#useGrantChanges`

References: docs/ntrloc-roles-plan.md A.4
