/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import React from 'react'
import { Button, VERSION } from '@ntrloc/admin-ui'

// Uses useState (not just a static element) so a working build genuinely proves hooks work against
// the host page's own React instance -- a duplicate-React bundling mistake would surface here as an
// "Invalid hook call" error, not silently render. The button is the admin UI's own Button, from its extension API
// ('@ntrloc/admin-ui', resolved to window.NtrlocAdminUI like react to window.React): proves an extension gets the host's
// controls, styled as they are everywhere else, without bundling or styling them itself.
function ExampleExtensionView() {
  const [count, setCount] = React.useState(0)
  return React.createElement(
    'div',
    { className: 'example-extension-view' },
    React.createElement('h2', null, 'Example Extension'),
    React.createElement(
      'p',
      null,
      'Contributed by an admin UI extension discovered via classpath convention, not part of ' +
        'the core ntrloc-admin-ui bundle.',
    ),
    React.createElement(
      Button,
      { variant: 'primary', onClick: () => setCount((c) => c + 1) },
      `Clicked ${count} times`,
    ),
    React.createElement('p', null, `Admin UI extension API version ${VERSION}`),
  )
}

window.registerNtrlocAdminExtension(ExampleExtensionView)
