/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useSearchViewModel } from './SearchViewModel'
import SearchHeaderView from './SearchHeaderView'
import SearchContentsView from './SearchContentsView'
import './SearchView.css'

function SearchView() {
  const { panes, addSearchPane, addItemPane, removePane, closeItemPanesFor, maximizedPaneId, toggleMaximize } =
    useSearchViewModel()

  return (
    <search-view>
      <SearchHeaderView onAddSearchPane={addSearchPane} />
      <SearchContentsView
        panes={panes}
        onRemovePane={removePane}
        onOpenItem={(item) => addItemPane(item.itemType, item.itemId)}
        onItemDeleted={closeItemPanesFor}
        maximizedPaneId={maximizedPaneId}
        onToggleMaximize={toggleMaximize}
      />
    </search-view>
  )
}

export default SearchView
