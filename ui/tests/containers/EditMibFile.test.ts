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
import EditMibFile from '@/containers/EditMibFile.vue'
import { getMibFileContent } from '@/services/mibCompilerService'
import { pageItemName } from '@/composables/usePageTitle'

vi.mock('vue-router', () => ({
  useRoute: () => ({ query: { name: 'CISCO-SMI.mib' }}),
  useRouter: () => ({ push: vi.fn() })
}))

vi.mock('@/services/mibCompilerService', () => ({
  getMibFileContent: vi.fn().mockResolvedValue('content'),
  updatePendingMibFile: vi.fn()
}))

vi.mock('ace-builds/src-noconflict/mode-text', () => ({}))
vi.mock('ace-builds/src-noconflict/theme-xcode', () => ({}))
vi.mock('ace-builds/src-noconflict/theme-dracula', () => ({}))

vi.mock('vue3-ace-editor', () => ({
  VAceEditor: { name: 'VAceEditor', template: '<div></div>' }
}))

describe('EditMibFile.vue', () => {
  let wrapper: VueWrapper<any>

  afterEach(() => {
    wrapper?.unmount()
  })

  const mountPage = async () => {
    wrapper = mount(EditMibFile, {
      global: {
        plugins: [PrimeVue, createTestingPinia()],
        stubs: { BreadCrumbs: true }
      }
    })
    await flushPromises()
  }

  it('puts the file name in the page title', async () => {
    await mountPage()

    expect(pageItemName.value).toBe('CISCO-SMI.mib')
  })

  it('has no item name while the file is still loading', async () => {
    vi.mocked(getMibFileContent).mockReturnValueOnce(new Promise(() => {}))
    await mountPage()

    expect(pageItemName.value).toBeNull()
  })

  it('has no item name when the file cannot be loaded', async () => {
    vi.mocked(getMibFileContent).mockRejectedValueOnce(new Error('missing'))
    await mountPage()

    expect(pageItemName.value).toBeNull()
  })
})
