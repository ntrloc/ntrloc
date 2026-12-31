# ntrloc-admin-ui/src

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../README.md).

## App.jsx

### `App.jsx#ViewGate`

Every top-level view stays mounted forever once first activated -- visibility (not mounting)
is what tracks the current route after that, via a plain CSS display toggle. Using
<Routes>/<Route> here instead would unmount whichever view isn't current, destroying its
component state (open search panes, the schema editor's selected item type, ...) every time the
user navigates away and back.

Mounting is still deferred until a view's first activation, rather than mounting every view
upfront -- so e.g. SchemaView's initial schema fetch only fires once the user actually visits
it, not for every view (including admin UI extensions) at app startup regardless of whether
it's ever opened.

## extension-api.js

### `extension-api.js`

The admin UI's public API for extensions: what an extension bundle may use from the host page, exposed as
window.NtrlocAdminUI by main.jsx and imported by extensions as '@ntrloc/admin-ui' (externalized to that global in
their Vite build, like react -- see runtimes/domain-1/admin-ui-extensions/example/vite.config.js).

A contract, not a convenience re-export: extensions outside this repo (commercial modules, users' own) build against
it, so it is curated -- generic controls and hooks only, nothing tied to one view's internals -- and VERSION goes up
whenever something here changes incompatibly. Everything not listed stays free to change. The controls' CSS ships in
the host bundle already, so an extension using them looks native without carrying styles of its own.

## index.css

### `index.css`

Dark is the base. Light applies when chosen (AccountView's switch, see useTheme: data-theme on <html>) or, with no
choice, when the system prefers light; an explicit dark choice wins over a system preferring light. The default UI and
the server's login and error pages follow the same rule from the same localStorage key ('theme').

## main.jsx

### `main.jsx#resolveBasename`

Read off the <base> tag's own href (see vite.config.js's injectBaseHrefPlaceholder), not
import.meta.env.BASE_URL -- that's frozen at build time to the literal relative string ('./'),
not the real mount path a server resolves the placeholder to at serve time. The trailing slash
<base href> uses is stripped: BrowserRouter's own basename convention has none (and an
unstripped one on "/" alone would otherwise reduce to "", not "/").
