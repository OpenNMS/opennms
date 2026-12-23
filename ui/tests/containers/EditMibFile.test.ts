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
import PageHeader from '@/components/Layout/PageHeader.vue'
import EditMibFile from '@/containers/EditMibFile.vue'
import { getMibFileContent } from '@/services/mibCompilerService'
import { pageItemName } from '@/composables/usePageTitle'

const { route, push } = vi.hoisted(() => ({ route: { query: {} as Record<string, string> }, push: vi.fn() }))

vi.mock('vue-router', () => ({
  useRoute: () => route,
  useRouter: () => ({ push })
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

route.query = { name: 'CISCO-SMI.mib' }

describe('EditMibFile.vue', () => {
  let wrapper: VueWrapper<any>

  afterEach(() => {
    wrapper?.unmount()
    route.query = { name: 'CISCO-SMI.mib' }
  })

  const mountPage = async () => {
    wrapper = mount(EditMibFile, {
      global: {
        plugins: [PrimeVue, createTestingPinia()],
        stubs: { RouterLink: RouterLinkStub }
      }
    })
    await flushPromises()
  }

  it('titles the page with the file and goes back to the MIB Compiler', async () => {
    await mountPage()

    const header = wrapper.findComponent(PageHeader)
    expect(header.props('title')).toBe('Edit CISCO-SMI.mib')
    expect(header.props('back')).toEqual({ label: 'SNMP MIB Compiler', to: { name: 'MIB Compiler' }})
    expect(header.props('crumbs')).toBeUndefined()
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Edit CISCO-SMI.mib')
  })

  it('goes back to the MIB Compiler by its route name on Cancel', async () => {
    await mountPage()

    await wrapper.get('[data-test=cancel-button]').trigger('click')

    expect(push).toHaveBeenCalledWith({ name: 'MIB Compiler' })
  })

  it('titles the page without a dangling Edit when there is no file name', async () => {
    route.query = {}
    await mountPage()

    expect(wrapper.findComponent(PageHeader).props('title')).toBe('Edit MIB File')
  })

  it('keeps Save and Cancel in the header controls', async () => {
    await mountPage()

    const header = wrapper.findComponent(PageHeader)
    expect(header.find('[data-test=save-button]').exists()).toBe(true)
    expect(header.find('[data-test=cancel-button]').exists()).toBe(true)
  })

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
