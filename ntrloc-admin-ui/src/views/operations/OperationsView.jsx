/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import BackgroundWorkCard from './BackgroundWorkCard'
import ChangeLogCard from './ChangeLogCard'
import ProblemsCard from './ProblemsCard'
import './OperationsView.css'

/**
 * Running ntrloc itself, rather than its content: what's wrong that needs an admin, the work it's doing in the
 * background, and how long the changelog keeps entries.
 */
function OperationsView() {
  return (
    <operations-view>
      <ProblemsCard />
      <BackgroundWorkCard />
      <ChangeLogCard />
    </operations-view>
  )
}

export default OperationsView
