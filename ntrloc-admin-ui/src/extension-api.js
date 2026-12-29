/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
/**
 * The admin UI's API for extensions, exposed as window.NtrlocAdminUI and imported as '@ntrloc/admin-ui'. A contract for
 * code outside this repo: only generic controls and hooks, and VERSION goes up on any incompatible change. The
 * controls' CSS ships with the host.
 */
import Accordion from '@ntrloc/ui-controls/accordion/Accordion'
import Button from '@ntrloc/ui-controls/button/Button'
import ChevronIcon from '@ntrloc/ui-controls/chevron-icon/ChevronIcon'
import CollapsibleCard from '@ntrloc/ui-controls/collapsible-card/CollapsibleCard'
import CollapsiblePanel from '@ntrloc/ui-controls/collapsible-panel/CollapsiblePanel'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import FieldLabel from '@ntrloc/ui-controls/field-label/FieldLabel'
import Filter from '@ntrloc/ui-controls/filter/Filter'
import Icon from '@ntrloc/ui-controls/icon/Icon'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Input from '@ntrloc/ui-controls/input/Input'
import ModalPopupView from '@ntrloc/ui-controls/modal/ModalPopupView'
import CheckboxOptionList from '@ntrloc/ui-controls/option-list/CheckboxOptionList'
import OptionList from '@ntrloc/ui-controls/option-list/OptionList'
import Pager from '@ntrloc/ui-controls/pager/Pager'
import PopoverButton from '@ntrloc/ui-controls/popover-button/PopoverButton'
import Select from '@ntrloc/ui-controls/select/Select'
import Switch from '@ntrloc/ui-controls/switch/Switch'
import TabView from '@ntrloc/ui-controls/tabview/TabView'

/** 1: the first published surface. */
export const VERSION = 1

export {
  // Controls
  Accordion,
  Button,
  CheckboxOptionList,
  ChevronIcon,
  CollapsibleCard,
  CollapsiblePanel,
  Dialog,
  FieldLabel,
  Filter,
  Icon,
  IconButton,
  Input,
  ModalPopupView,
  OptionList,
  Pager,
  PopoverButton,
  Select,
  Switch,
  TabView,
}

// Hooks
export { useCollapsiblePanel } from '@ntrloc/ui-controls/collapsible-panel/useCollapsiblePanel'
export { useDelayedLoading } from './global/viewmodel/useDelayedLoading'
export { useShowing } from './global/viewmodel/useShowing'

// Services
export { fetchMe } from './global/delegate/AccountDelegate'
export { onAccessChanged, onSchemaChanged } from './global/delegate/ClusterEventDelegate'
export { logInfo } from './global/log'
