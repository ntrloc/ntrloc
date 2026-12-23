import { StrictMode } from 'react'
import * as React from 'react'
import * as ReactDOM from 'react-dom'
import { createRoot } from 'react-dom/client'
import * as ReactRouterDOM from 'react-router-dom'
import { BrowserRouter } from 'react-router-dom'
import './index.css'
import App from './App.jsx'
import { installCsrfHeader } from './global/csrf'
import * as NtrlocAdminUI from './extension-api'
import { loadAdminUiExtensions } from './global/viewmodel/loadAdminUiExtensions'
import { loadOptionalViews } from './global/viewmodel/loadOptionalViews'

installCsrfHeader()

// Exposed so dynamically-loaded extension bundles (built with these externalized, not bundled)
// resolve their imports to these exact instances instead of loading a second copy of React.
window.React = React
window.ReactDOM = ReactDOM
window.ReactRouterDOM = ReactRouterDOM
// The admin UI's own controls and services, for extensions (see extension-api.js): imported there as '@ntrloc/admin-ui'.
window.NtrlocAdminUI = NtrlocAdminUI

// Read off the <base> tag's own href (see vite.config.js's injectBaseHrefPlaceholder), not
// import.meta.env.BASE_URL -- that's frozen at build time to the literal relative string ('./'),
// not the real mount path a server resolves the placeholder to at serve time. The trailing slash
// <base href> uses is stripped: BrowserRouter's own basename convention has none (and an
// unstripped one on "/" alone would otherwise reduce to "", not "/").
function resolveBasename() {
  const href = document.querySelector('base')?.getAttribute('href') ?? '/'
  return href === '/' ? href : href.replace(/\/$/, '')
}

const [extensions, optionalViews] = await Promise.all([loadAdminUiExtensions(), loadOptionalViews()])
createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter basename={resolveBasename()}>
      <App extensions={extensions} optionalViews={optionalViews} />
    </BrowserRouter>
  </StrictMode>,
)
