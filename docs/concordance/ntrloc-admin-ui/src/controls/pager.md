# ntrloc-admin-ui/src/controls/pager

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## Pager.jsx

### `Pager.jsx#Pager`

Binds to any object implementing the Pageable contract (duck-typed, not enforced by the
language -- there's no TypeScript here):
  currentPage(): number       -- 1-based
  totalPages(): number
  moveToPreviousPage(): void
  moveToNextPage(): void
  moveToPage(page: number): void
No subscription of its own -- Pager just calls these during render and trusts whatever re-renders
it (its parent) to hand it fresh values whenever the underlying data changes.
