# ntrloc-default-ui

The default UI for a domain's users (not its admins, who have `ntrloc-admin-ui` at `/admin`). Built by
domain-graph-starter into its jar and mounted at `/ui`; `/` redirects there. A runtime with a UI of its own mounts it at
`/ui` instead (`graph.ui.mounts`), and this one isn't served.

`npm run dev` serves it at http://localhost:5174, proxying the API to a domain on :9090.
