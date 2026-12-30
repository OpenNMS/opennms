///
/// Licensed to The OpenNMS Group, Inc (TOG) under one or more
/// contributor license agreements.  See the LICENSE.md file
/// distributed with this work for additional information
/// regarding copyright ownership.
///
/// TOG licenses this file to You under the GNU Affero General
/// Public License Version 3 (the "License") or (at your option)
/// any later version.  You may not use this file except in
/// compliance with the License.  You may obtain a copy of the
/// License at:
///
///      https://www.gnu.org/licenses/agpl-3.0.txt
///
/// Unless required by applicable law or agreed to in writing,
/// software distributed under the License is distributed on an
/// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
/// either express or implied.  See the License for the specific
/// language governing permissions and limitations under the
/// License.
///

import packageInfo from '../package.json'
export const ONMS_UI_VERSION: string = packageInfo.version

export { default as OnmsAutoComplete } from './components/OnmsAutoComplete.vue'
export { default as OnmsButton } from './components/OnmsButton.vue'
export { default as OnmsCard } from './components/OnmsCard.vue'
export { default as OnmsCheckbox } from './components/OnmsCheckbox.vue'
export { default as OnmsChip } from './components/OnmsChip.vue'
export { default as OnmsColorPicker } from './components/OnmsColorPicker.vue'
export { default as OnmsColumn } from './components/OnmsColumn'
export { default as OnmsConfirmationDialog } from './components/OnmsConfirmationDialog.vue'
export { default as OnmsContextMenu } from './components/OnmsContextMenu.vue'
export { default as OnmsDatePicker } from './components/OnmsDatePicker.vue'
export { default as OnmsDialog } from './components/OnmsDialog.vue'
export { default as OnmsDrawer } from './components/OnmsDrawer.vue'
export { default as OnmsIcon } from './components/OnmsIcon.vue'
export { default as OnmsIconButton } from './components/OnmsIconButton.vue'
export { default as OnmsInputNumber } from './components/OnmsInputNumber.vue'
export { default as OnmsInputText } from './components/OnmsInputText.vue'
export { default as OnmsListbox } from './components/OnmsListbox.vue'
export { default as OnmsMenu } from './components/OnmsMenu.vue'
export { default as OnmsMenubar } from './components/OnmsMenubar.vue'
export { default as OnmsMessage } from './components/OnmsMessage.vue'
export { default as OnmsMessageDialog } from './components/OnmsMessageDialog.vue'
export { default as OnmsMultiSelect } from './components/OnmsMultiSelect.vue'
export { default as OnmsPaginator } from './components/OnmsPaginator.vue'
export { default as OnmsPanel } from './components/OnmsPanel.vue'
export { default as OnmsTogglePanel } from './components/OnmsTogglePanel.vue'
export { default as OnmsPassword } from './components/OnmsPassword.vue'
export { default as OnmsPopover } from './components/OnmsPopover.vue'
export { default as OnmsRadioButton } from './components/OnmsRadioButton.vue'
export { default as OnmsSearchInput } from './components/OnmsSearchInput.vue'
export { default as OnmsSelect } from './components/OnmsSelect.vue'
export { default as OnmsSelectButton } from './components/OnmsSelectButton.vue'
export { default as OnmsSlider } from './components/OnmsSlider.vue'
export { default as OnmsSpinner } from './components/OnmsSpinner.vue'
export { default as OnmsTab } from './components/OnmsTab.vue'
export { default as OnmsTable } from './components/OnmsTable.vue'
export { default as OnmsTabList } from './components/OnmsTabList.vue'
export { default as OnmsTabPanel } from './components/OnmsTabPanel.vue'
export { default as OnmsTabPanels } from './components/OnmsTabPanels.vue'
export { default as OnmsTabs } from './components/OnmsTabs.vue'
export { default as OnmsTag } from './components/OnmsTag.vue'
export { default as OnmsTextarea } from './components/OnmsTextarea.vue'
export { default as OnmsTieredMenu } from './components/OnmsTieredMenu.vue'
export { default as OnmsToastHost } from './components/OnmsToastHost.vue'
export { default as OnmsToggleButton } from './components/OnmsToggleButton.vue'
export { default as OnmsToggleSwitch } from './components/OnmsToggleSwitch.vue'
export { default as OnmsVirtualScroller } from './components/OnmsVirtualScroller.vue'

export { releaseActiveToast, useOnmsToast, ONMS_TOAST_GROUP_CENTER, ONMS_TOAST_GROUP_START } from './composables/useOnmsToast'
export { useOnmsChromeless, useOnmsChromelessHost } from './composables/useOnmsChromeless'

// Directives — register app-level; core does this in src/theme/primevue-setup.ts
export { default as OnmsTooltip } from './directives/OnmsTooltip'

export { toTimeOnlyDate } from './utils/timeOnlyDate'

export type { OnmsHourFormat, OnmsMenuItem, OnmsTablePageEvent, OnmsTableRowClickEvent, OnmsTableRowEditSaveEvent, OnmsMessageSeverity, OnmsTableSortEvent, OnmsTagSeverity } from './types'
export type { OnmsColumnProps, OnmsColumnSlots } from './components/OnmsColumn'
export type { OnmsToastOptions, OnmsToastSeverity } from './composables/useOnmsToast'
