# runtimes/domain-1/admin-ui-extensions/example/src

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## index.js

### `index.js#ExampleExtensionView`

Uses useState (not just a static element) so a working build genuinely proves hooks work against
the host page's own React instance -- a duplicate-React bundling mistake would surface here as an
"Invalid hook call" error, not silently render. The button is the admin UI's own Button, from its extension API
('@ntrloc/admin-ui', resolved to window.NtrlocAdminUI like react to window.React): proves an extension gets the host's
controls, styled as they are everywhere else, without bundling or styling them itself.
