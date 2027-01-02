/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import './index.css'
import App from './App.jsx'
import { loadCsrfCookieName } from './global/csrf'

/** The mount path the server put in <base href> (/ui/), without its trailing slash, as the router's basename. */
function resolveBasename() {
  const href = document.querySelector('base')?.getAttribute('href') ?? '/'
  return href === '/' ? href : href.replace(/\/$/, '')
}

await loadCsrfCookieName()
createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter basename={resolveBasename()}>
      <App />
    </BrowserRouter>
  </StrictMode>,
)
