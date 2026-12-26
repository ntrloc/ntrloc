/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { csrfToken } from '../global/csrf'
import { useLayoutViewModel } from './LayoutViewModel'
import './LayoutView.css'

/** The page: a header naming the domain and who's signed in (and a way to sign out), over the content. */
function LayoutView({ children }) {
  const { domain, user } = useLayoutViewModel()
  return (
    <layout-view>
      <layout-header>
        <span className="layout-domain">{domain}</span>
        <layout-user>
          <span className="layout-user">{user}</span>
          {/* A POST, so another site can't sign someone out by linking to it; it ends any identity provider's session too. */}
          <form method="post" action="/logout">
            <input type="hidden" name="_csrf" value={csrfToken() ?? ''} />
            <button type="submit" className="layout-sign-out">
              Sign out
            </button>
          </form>
        </layout-user>
      </layout-header>
      <layout-content>{children}</layout-content>
    </layout-view>
  )
}

export default LayoutView
