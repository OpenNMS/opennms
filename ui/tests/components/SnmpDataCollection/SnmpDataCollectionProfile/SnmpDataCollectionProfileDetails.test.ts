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
import { flushPromises, mount, VueWrapper } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, describe, expect, it, vi } from 'vitest'
import SnmpDataCollectionProfileDetails from '@/components/SnmpDataCollection/SnmpDataCollectionProfile/SnmpDataCollectionProfileDetails.vue'
import { pageItemName, pageTitleOverride } from '@/composables/usePageTitle'
import { useSnmpDataCollectionStore } from '@/stores/snmpDataCollectionStore'
import { SnmpCollectionProfile, SnmpProfileStorageFlagType } from '@/types/snmpDataCollection'

const route = vi.hoisted(() => ({ params: { id: '7' } as Record<string, string> }))

vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ push: vi.fn() })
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
        stubs: { TableCard: true, ProfileDetailsTab: true, ProfileSourcesTab: true, ProfileRrdSettingsTab: true }
      }
    })
    await flushPromises()
  }

  afterEach(() => {
    wrapper?.unmount()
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
