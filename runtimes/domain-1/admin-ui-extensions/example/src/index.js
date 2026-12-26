/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import React from 'react'
import { Button, VERSION } from '@ntrloc/admin-ui'

/**
 * Uses a hook, so a build bundling its own React fails visibly, and the admin UI's Button from its extension API, so an
 * extension gets the host's controls without bundling them.
 */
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
