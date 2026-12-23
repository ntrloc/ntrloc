/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Navbar from './Navbar'
import DraftNoticeBar from './DraftNoticeBar'
import SandboxCategoryNotice from './SandboxCategoryNotice'
import Sidebar from './Sidebar'
import Content from './Content'
import './LayoutView.css'

function LayoutView({ extensions = [], children }) {
  return (
    <layout-view>
      <Navbar />
      <DraftNoticeBar />
      <SandboxCategoryNotice />
      <layout-view-body>
        <Sidebar extensions={extensions} />
        <Content>{children}</Content>
      </layout-view-body>
    </layout-view>
  )
}

export default LayoutView
