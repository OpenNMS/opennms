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
import PrimeVue from 'primevue/config'
import { afterEach, describe, expect, it, vi } from 'vitest'
import SnmpDataCollectionProfileDetails from '@/components/SnmpDataCollection/SnmpDataCollectionProfile/SnmpDataCollectionProfileDetails.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { pageItemName, pageTitleOverride } from '@/composables/usePageTitle'
import { useSnmpDataCollectionStore } from '@/stores/snmpDataCollectionStore'
import { SnmpCollectionProfile, SnmpProfileStorageFlagType } from '@/types/snmpDataCollection'

const { route, pushMock } = vi.hoisted(() => ({ route: { params: { id: '7' } as Record<string, string> }, pushMock: vi.fn() }))

vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ push: pushMock })
}))

vi.mock('@/services/snmpDataCollectionService', () => ({
  createSnmpCollectionProfile: vi.fn(),
  updateDataCollectionProfile: vi.fn()
}))

const profile: SnmpCollectionProfile = {
  id: 7,
  name: 'default',
  enabled: true,
  sourceNames: [],
  rrdStep: 300,
  rrdRras: [],
  storageFlag: SnmpProfileStorageFlagType.SELECT
}

describe('SnmpDataCollectionProfileDetails.vue', () => {
  let wrapper: VueWrapper<any>

  const mountDetails = async () => {
    const pinia = createTestingPinia({ stubActions: true })
    const store = useSnmpDataCollectionStore()
    store.profiles = [profile]
    store.uploadedSourceNames = [{ id: 1, name: 'source' }]

    wrapper = mount(SnmpDataCollectionProfileDetails, {
      global: {
        plugins: [PrimeVue, pinia],
        stubs: { RouterLink: RouterLinkStub, TableCard: true, ProfileDetailsTab: true, ProfileSourcesTab: true, ProfileRrdSettingsTab: true }
      }
    })
    await flushPromises()
  }

  afterEach(() => {
    wrapper?.unmount()
  })

  // only reached from the SNMP Data Collection page's tables, so it has one parent: Back alone
  it('titles the profile and goes Back to SNMP Data Collection, with no trail', async () => {
    route.params = { id: '7' }
    await mountDetails()

    const header = wrapper.findComponent(PageHeader)
    expect(header.props('title')).toBe('Profile details for: default')
    expect(header.props('back')).toEqual({ label: 'SNMP Data Collection', to: { name: 'SNMP Data Collection' }})
    expect(header.props('crumbs')).toBeUndefined()
    expect(wrapper.get('.page-header-controls [data-test="status-tag"]').text()).toBe('Enabled')

    await wrapper.get('[data-test="back-button"]').trigger('click')
    expect(pushMock).toHaveBeenCalledWith({ name: 'SNMP Data Collection' })
  })

  it('falls back to a plain title when the profile is not loaded', async () => {
    route.params = { id: '999' }
    await mountDetails()

    expect(wrapper.get('[data-test="page-title"]').text()).toBe('Profile Details')
  })

  it('titles a new profile', async () => {
    route.params = { id: 'create' }
    await mountDetails()

    expect(wrapper.get('[data-test="page-title"]').text()).toBe('Create New Profile')
  })

  it('puts the profile name in the page title', async () => {
    route.params = { id: '7' }
    await mountDetails()

    expect(pageItemName.value).toBe('default')
    expect(pageTitleOverride.value).toBeNull()
  })

  it('has no item name when creating a profile', async () => {
    route.params = { id: 'create' }
    await mountDetails()

    expect(pageItemName.value).toBeNull()
    expect(pageTitleOverride.value).toBe('Create SNMP Data Collection Profile')
  })
})
