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
import ThresholdPackageDetail from '@/containers/ThresholdPackageDetail.vue'
import { pageItemName } from '@/composables/usePageTitle'
import { getDefaultThreshdPackage, useThreshdConfigurationStore } from '@/stores/threshdConfigurationStore'
import { useThresholdGroupStore } from '@/stores/thresholdGroupStore'

vi.mock('vue-router', () => ({
  useRoute: () => ({ params: { name: 'example1' }}),
  useRouter: () => ({ push: vi.fn() }),
  onBeforeRouteLeave: vi.fn()
}))

describe('ThresholdPackageDetail.vue', () => {
  let wrapper: VueWrapper<any>

  afterEach(() => {
    wrapper?.unmount()
  })

  /** Mounts the page for package example1 while the store holds the given package, if any. */
  const mountWith = async (loaded: string | null) => {
    const pinia = createTestingPinia({ stubActions: true })
    const store = useThreshdConfigurationStore()
    store.fetchPackage = vi.fn().mockResolvedValue({ success: true, message: '' })
    store.currentPackage = loaded ? { ...getDefaultThreshdPackage(), name: loaded } : null
    store.loadedPackageName = loaded
    useThresholdGroupStore().fetchGroups = vi.fn().mockResolvedValue({ success: true, message: '' })

    wrapper = mount(ThresholdPackageDetail, {
      global: {
        plugins: [PrimeVue, pinia],
        stubs: { BreadCrumbs: true, PackageAddressEditor: true, PackageBasicsForm: true, PackageServicesTable: true, EmptyList: true }
      }
    })
    await flushPromises()
  }

  it('puts the package name in the page title', async () => {
    await mountWith('example1')

    expect(pageItemName.value).toBe('example1')
  })

  it('has no item name for a package that does not exist', async () => {
    await mountWith(null)

    expect(pageItemName.value).toBeNull()
  })

  it('has no item name while another package is still loaded', async () => {
    await mountWith('example2')

    expect(pageItemName.value).toBeNull()
  })
})
