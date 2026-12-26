# ntrloc-admin-ui/src/views/peering

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## PeeringModel.js

### `PeeringModel.js#OBSERVED`

References: docs/ntrloc-operational-problems-design.md §3.3

### `PeeringModel.js#pointerFor`

References: §3.9

### `PeeringModel.js#lookupsFor`

References: §11.9, §11.12

### `PeeringModel.js#describeLends`

References: §11.12

### `PeeringModel.js#grantRows`

A relationship's grants as table rows: per type, what's sent of its items and whether they can be seen. One asked for
before §11.12 (no send) sent its type as placeholders, seen, and named links to follow.

### `PeeringModel.js#proposalFor`

References: §11.13

### `PeeringModel.js#sendOptions`

References: §11.12

### `PeeringModel.js#describeChoice`

References: §9.7

### `PeeringModel.js#lendProblems`

References: §9.7

## PeeringView.css

### `PeeringView.css`

References: §3.3

## PeeringView.jsx

### `PeeringView.jsx#ProblemsPointer`

Peering (docs/domain-peering-design-summary.md §2, §11.7, §11.9): the relationships this domain sends over and
receives over. Each is asked for by the domain that will send, and accepted or rejected by the one that will receive;
the sender chooses, per type, what it sends and what the receiver may see live (§11.12) -- each side then has a key, and
a fingerprint. What's lent changes the same way (§11.13): the sender proposes, the receiver decides.
What's wrong with a relationship, said briefly, and where to see it and act on it: the Problems card on Operations.

### `PeeringView.jsx#PeeringView`

References: docs/ntrloc-operational-problems-design.md §3.3

### `PeeringView.jsx#PeeringView`

References: §11.13

### `PeeringView.jsx#PeeringView`

References: §9.8

## PeeringViewModel.js

### `PeeringViewModel.js#peerOf`

References: §11.13

### `PeeringViewModel.js#usePeeringViewModel`

References: §11.12
