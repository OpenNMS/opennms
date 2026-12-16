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

import IpInterfaceLookup from '@/containers/IpInterfaceLookup.vue'
import API from '@/services'
import { useMenuStore } from '@/stores/menuStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'

const replace = vi.fn()
vi.mock('vue-router', () => ({
  useRouter: () => ({ replace })
}))

vi.mock('@/services', () => ({
  default: { getIpInterfaceById: vi.fn() }
}))

const getById = vi.mocked(API.getIpInterfaceById)

const menu = { mainMenuLoaded: true, mainMenu: { baseHref: '/opennms/' }}
let menuStore: ReturnType<typeof useMenuStore>

const mountLookup = async (ipInterfaceId: string) => {
  const pinia = createTestingPinia({ createSpy: vi.fn, initialState: { menuStore: menu }})
  menuStore = useMenuStore(pinia)
  const wrapper = mount(IpInterfaceLookup, {
    props: { ipInterfaceId },
    global: { plugins: [pinia, PrimeVue], stubs: { BreadCrumbs: true, RouterLink: RouterLinkStub }}
  })
  await flushPromises()

  return wrapper
}

const message = (wrapper: Awaited<ReturnType<typeof mountLookup>>) => wrapper.get('[data-test="ip-interface-lookup-message"]').text()

// The legacy page's ?ipinterfaceid= form, kept for links that carry only the interface's id.
describe('IpInterfaceLookup.vue', () => {
  const locationReplace = vi.fn()

  beforeEach(() => {
    vi.clearAllMocks()
    menu.mainMenuLoaded = true
    menu.mainMenu.baseHref = '/opennms/'
    vi.stubGlobal('location', { replace: locationReplace } as any)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('replaces itself with the interface page', async () => {
    getById.mockResolvedValue({ success: true, message: '', payload: { nodeId: '5', ipAddress: 'fe80::1%5' }})
    await mountLookup('349')

    expect(getById).toHaveBeenCalledWith('349')
    expect(replace).toHaveBeenCalledWith({ name: 'IP Interface Details', params: { id: '5', ip: 'fe80::1%5' }})
  })

  it('does not move the user once it has closed', async () => {
    let resolve!: (value: any) => void
    getById.mockReturnValue(new Promise((r) => {
      resolve = r
    }))
    const wrapper = await mountLookup('349')

    wrapper.unmount()
    resolve({ success: true, message: '', payload: { nodeId: '5', ipAddress: '10.0.0.1' }})
    await flushPromises()

    expect(replace).not.toHaveBeenCalled()
  })

  // The address route would show the node's first 0.0.0.0 interface, which may be another.
  describe('a 0.0.0.0 interface', () => {
    const noAddress = (ifIndex: number | null) =>
      ({ success: true, message: '', payload: { nodeId: '5', ipAddress: '0.0.0.0', ifIndex }})

    it('replaces itself with the SNMP interface page of its ifIndex', async () => {
      getById.mockResolvedValue(noAddress(9))
      await mountLookup('349')

      expect(locationReplace).toHaveBeenCalledWith('/opennms/element/snmpinterface.jsp?node=5&ifindex=9')
      expect(replace).not.toHaveBeenCalled()
    })

    it('waits for the menu, whose baseHref the link needs', async () => {
      menu.mainMenuLoaded = false
      getById.mockResolvedValue(noAddress(9))
      await mountLookup('349')

      expect(locationReplace).not.toHaveBeenCalled()

      menuStore.mainMenuLoaded = true
      await nextTick()
      await flushPromises()

      expect(locationReplace).toHaveBeenCalledWith('/opennms/element/snmpinterface.jsp?node=5&ifindex=9')
    })

    it('does not leave the page once it has closed while waiting for the menu', async () => {
      menu.mainMenuLoaded = false
      getById.mockResolvedValue(noAddress(9))
      const wrapper = await mountLookup('349')

      wrapper.unmount()
      menuStore.mainMenuLoaded = true
      await nextTick()
      await flushPromises()

      expect(locationReplace).not.toHaveBeenCalled()
      expect(replace).not.toHaveBeenCalled()
    })

    it('goes to the address route without an ifIndex, or without a menu', async () => {
      getById.mockResolvedValue(noAddress(null))
      await mountLookup('349')
      expect(replace).toHaveBeenCalledWith({ name: 'IP Interface Details', params: { id: '5', ip: '0.0.0.0' }})

      replace.mockClear()
      menu.mainMenu.baseHref = ''
      getById.mockResolvedValue(noAddress(9))
      await mountLookup('350')
      expect(replace).toHaveBeenCalledWith({ name: 'IP Interface Details', params: { id: '5', ip: '0.0.0.0' }})
      expect(locationReplace).not.toHaveBeenCalled()
    })
  })

  it('says no interface has the id', async () => {
    getById.mockResolvedValue({ success: true, message: '', payload: null })

    expect(message(await mountLookup('349'))).toContain('No IP interface \'349\' exists.')
    expect(replace).not.toHaveBeenCalled()
  })

  it('says an id is not valid without asking', async () => {
    expect(message(await mountLookup('abc'))).toContain('\'abc\' is not a valid IP interface ID.')
    expect(getById).not.toHaveBeenCalled()
  })

  it('offers to try again after a failure', async () => {
    getById.mockResolvedValueOnce({ success: false, message: 'nope' })
    getById.mockResolvedValueOnce({ success: true, message: '', payload: { nodeId: '5', ipAddress: '10.0.0.1' }})
    const wrapper = await mountLookup('349')

    await wrapper.get('[data-test="ip-interface-retry"]').trigger('click')
    await flushPromises()

    expect(replace).toHaveBeenCalledWith({ name: 'IP Interface Details', params: { id: '5', ip: '10.0.0.1' }})
  })
})
