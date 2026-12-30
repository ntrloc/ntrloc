/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import './SearchHeaderView.css'

function SearchHeaderView({ onAddSearchPane }) {
  return (
    <search-header-view>
      <Button onClick={onAddSearchPane}>New search pane</Button>
    </search-header-view>
  )
}

export default SearchHeaderView
