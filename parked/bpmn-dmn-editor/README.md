# Parked: BPMN/DMN editor

A snapshot of the process (BPMN) and decision (DMN) editors from the retired vanilla-JS admin UI
(`domain-graph-starter/src/main/resources/static/admin-ui`, removed 2026-12-23 when the React admin UI
became the one served at `/admin`). Kept as reference for rebuilding them, or parts of them, in
`ntrloc-admin-ui`. Not built, served or tested.

## What's here

- `components/ntrloc-process-editor/`: the BPMN editor (`<ntrloc-process-editor>`): diagram-js with
  ntrloc's own renderer, palette, context pad and rules; collapsible subprocesses; the script editor
  (CodeMirror, JavaScript/Groovy); `bpmn-io.js` reads and writes BPMN XML via bpmn-moddle; Run dialog.
- `components/ntrloc-decision-table-editor/`: the DMN editor (`<ntrloc-decision-table-editor>`): the
  decision requirements diagram plus the decision table itself; `dmn-io.js` reads and writes DMN XML.
- `components/diagram-shared/`: what both diagrams share: connection routing around obstacles,
  arrowheads, centering, short ids.
- `components/ntrloc-processes/`: the Processes screen listing processes and decisions, opening each
  in `components/ntrloc-tab-workspace/` (tabs, dirty tracking).
- `vendor/`: the libraries they import, vendored as ES module source: diagram-js (and its small
  dependencies), bpmn-moddle (UMD, read as `window.BpmnModdle`), CodeMirror, and the Material web
  components (`md-*`) the dialogs and buttons use.
- `original-index.html`: the old admin UI's page, showing how it all was loaded (plain scripts first,
  bpmn-moddle as a global, the two editors as ES modules) and the CSS variables the canvases read.

All imports resolve within this folder; it won't run on its own without a page like the original.

## Server endpoints it used

All still exist (`ProcessAdminController`, `DecisionAdminController`, `TaskAdminController`,
`UserAdminController`):

- `GET /api/admin/process/definitions` (list; `?candidateKey=` checks a key), `GET …/xml?id=`,
  `POST …/definitions` (new), `POST …/definitions/{key}/versions` (save), `DELETE …/definitions/{key}`,
  `POST …/definitions/start?id=`, `GET /api/admin/process/groups`
- `GET /api/admin/dmn/decisions` (list; `?candidateKey=`), `GET …/xml?id=`, `POST …/decisions`,
  `POST …/decisions/{key}/versions`, `DELETE …/decisions/{key}`
- `GET /api/admin/users` (task assignees)

Writes now need the CSRF header (`X-XSRF-TOKEN`); the React UI's fetch wrapper adds it.
