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
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import { setActivePinia } from 'pinia'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import PageHeader from '@/components/Layout/PageHeader.vue'
import SnmpConfiguration from '@/containers/SnmpConfiguration.vue'
import { useScvStore } from '@/stores/scvStore'
import { ActiveTabs, AdvancedSubtabs, SnmpConfigEditMode, useSnmpConfigStore } from '@/stores/snmpConfigStore'

vi.mock('@/composables/useSnackbar', () => ({ default: () => ({ showSnackBar: vi.fn() }) }))

describe('SnmpConfiguration.vue', () => {
  let store: ReturnType<typeof useSnmpConfigStore>
  let wrapper: VueWrapper<any>

  const mountPage = async () => {
    wrapper = mount(SnmpConfiguration, {
      global: {
        plugins: [PrimeVue],
        stubs: {
          RouterLink: RouterLinkStub,
          SnmpConfigLookupTab: true,
          SnmpConfigDefinitionsTable: true,
          SnmpConfigDefinitionBasicInformation: true,
          SnmpConfigProfilesTable: true,
          SnmpConfigProfileBasicInformation: true,
          SnmpConfigDefaultsPanel: true,
          SnmpConfigUploadDownloadTab: true
        }
      }
    })
    await flushPromises()
    return wrapper
  }

  const helpLabel = () => wrapper.find('[data-test="page-help-button"]').attributes('aria-label')

  beforeEach(() => {
    setActivePinia(createTestingPinia({ stubActions: true }))
    store = useSnmpConfigStore()
    useScvStore().load = vi.fn().mockResolvedValue({ success: true, message: '' })
  })

  afterEach(() => {
    // Unmount so PrimeVue TabList's orphaned setTimeout(updateInkBar) cannot fire against a torn-down DOM.
    wrapper?.unmount()
  })

  it('titles the page in the page header, with no trail', async () => {
    await mountPage()

    const header = wrapper.findComponent(PageHeader)
    expect(header.props('title')).toBe('Manage SNMP Configuration')
    expect(header.props('crumbs')).toBeUndefined()
    expect(wrapper.find('[data-test="page-title"]').text()).toBe('Manage SNMP Configuration')
  })

  it('shows the active tab\'s help in the page header and follows tab switches', async () => {
    store.activeTab = ActiveTabs.Advanced
    store.activeAdvancedSubtab = AdvancedSubtabs.Profiles
    await mountPage()

    expect(helpLabel()).toBe('About SNMP Profiles')

    store.activeTab = ActiveTabs.BrowseDefinitions
    await flushPromises()

    expect(helpLabel()).toBe('About SNMP Definitions')
  })

  it('shows no help button on a tab without help', async () => {
    store.activeTab = ActiveTabs.Advanced
    store.activeAdvancedSubtab = AdvancedSubtabs.DefaultOverrides
    await mountPage()

    expect(wrapper.find('[data-test="page-help-button"]').exists()).toBe(false)
  })

  it('shows the definition editor\'s help while it is open, and the table\'s once it closes', async () => {
    store.activeTab = ActiveTabs.BrowseDefinitions
    store.definitionCreateEditMode = SnmpConfigEditMode.Edit
    await mountPage()

    expect(helpLabel()).toBe('About SNMP Definition Details')

    store.definitionCreateEditMode = SnmpConfigEditMode.Table
    await flushPromises()

    expect(helpLabel()).toBe('About SNMP Definitions')
  })

  it('keeps the Profiles help while a profile is being edited', async () => {
    store.activeTab = ActiveTabs.Advanced
    store.activeAdvancedSubtab = AdvancedSubtabs.Profiles
    store.snmpProfileEditMode = SnmpConfigEditMode.Edit
    await mountPage()

    expect(helpLabel()).toBe('About SNMP Profiles')
  })
})
