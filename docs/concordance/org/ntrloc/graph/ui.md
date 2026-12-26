# org.ntrloc.graph.ui

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## AdminUiExtensionScanner

### `AdminUiExtensionScanner`

Discovers admin UI extensions by classpath convention -- classpath*:/static/admin-ui-extensions/
<key>/manifest.json, one directory per extension, contributed by any JAR on the classpath (this
starter's own, a use-case-specific one like ntrloc-dam, or a user's own ad-hoc module) -- the
same "just show up on the classpath" discovery UiHostingProperties.ADMIN_UI_DEFAULT_LOCATION
already uses for the bundled admin-ui itself, just pluralized with classpath*: across every JAR
instead of one fixed classpath: location. No Java registration required: an extension author
drops a built bundle.js and a small manifest.json at the conventional path and it's found
automatically.

bundle.js is expected to be an IIFE build that expects react, react-dom and react-router-dom as
globals on window, set by the core admin UI's own bootstrap before any extension script loads --
avoids every extension bundling its own copy of React.

## MountBasePathResourceTransformer

### `MountBasePathResourceTransformer`

Vite can't know a mount's real runtime path at build time -- a UI's production build instead
bakes a literal placeholder into an injected <base href> tag (see ntrloc-admin-ui's own
vite.config.js), and this is the one place that gets replaced with the REAL configured mount
path, at serve time, for index.html specifically. Every relative asset reference and link in
that document resolves against whatever <base href> says, not the document's own request URL
-- which is what lets one build (never rebuilt per consumer, per mount) serve correctly at
whatever path a given runtime configures, including a deep client-side route served fresh via
SpaFallbackResourceResolver, where a plain relative path would otherwise resolve against the
wrong directory.

A no-op for any resource that doesn't actually contain the placeholder -- every non-HTML
asset, and any HTML not built with it. Safe to
register on every mount uniformly; this class doesn't need to know which mount(s) actually use
the mechanism.

### `MountBasePathResourceTransformer#transform(HttpServletRequest, Resource, ResourceTransformerChain)`
At `public long lastModified() {`

AbstractResource.lastModified()'s default delegates to getFile(), which
ByteArrayResource can't support (no backing file at all) and throws
FileNotFoundException instead -- ResourceHttpRequestHandler calls this for
Last-Modified/conditional-GET support on every resource it serves, turning that
into a real 500 for exactly this resource. There's no real file to report a
timestamp for, so treat it as modified right now, same as any other
freshly-computed response.

## MountWelcomePageFilter

### `MountWelcomePageFilter`

Spring's static resource handler rejects an empty resource path before the resolver chain
(and its SpaFallbackResourceResolver fallback) ever runs -- so a request for exactly a mount's
root (e.g. "/admin" or "/admin/") 404s instead of serving index.html, even though any non-empty
sub-path correctly falls back. This forwards the request to .../index.html for exactly the
trailing-slash root request, before resource handling sees it.

The slash-less root request (e.g. "/admin") gets a real redirect to the trailing-slash form
instead, rather than also being forwarded in place: index.html's own asset references are
relative (e.g. "vendor/alpinejs.min.js"), which only resolve correctly against the mount's own
directory as the browser's URL bar sees it. Serving index.html's bytes at the slash-less URL
without an actual redirect would leave the browser resolving those relative paths against the
mount's parent directory instead, breaking every asset load.

## UiHostingConfiguration

### `UiHostingConfiguration#addResourceHandlers(ResourceHandlerRegistry)`
At `registry.addResourceHandler("/admin-ui-extensions/**")`

Plain static serving for AdminUiExtensionScanner's discoveries -- no SPA fallback here,
unlike the mounts above: an extension bundle is a single file loaded into the core admin
UI's own page, never its own standalone page with client-side sub-routes of its own.
classpath: (not classpath*:) still aggregates across every JAR for an ordinary resource
lookup like this -- only a wildcard *pattern* scan (AdminUiExtensionScanner's own) needs
the classpath*: form.

## UiHostingProperties

### `UiHostingProperties`

Multi-mount static UI hosting: each mount serves a directory of precompiled/static UI assets
(an Angular/React/etc. build output, or hand-written HTML/JS) at a configurable path prefix,
with an index.html fallback for client-side routing. General-purpose -- any domain runtime can
register as many mounts as it needs, each independently configured.

Two UIs are bundled in this starter's jar and mounted by default: the admin UI (ntrloc-admin-ui) at ADMIN_UI_PATH,
and the default UI for a domain's users (ntrloc-default-ui) at UI_PATH, where / redirects (RootRedirectController).
A mount a runtime declares at either path replaces the bundled one: a domain with a UI of its own mounts it at /ui.
