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


import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import BmpFamilySearch from '@/components/Bmp/BmpFamilySearch.vue'
import { BMP_FAMILY_TABS } from '@/lib/bmpFamilies'
import { getBmpFamilyEntries } from '@/services/bmpService'
import { BmpFamilyEntry } from '@/types/bmp'

vi.mock('@/services/bmpService', () => ({
  getBmpFamilyEntries: vi.fn()
}))

const entry = (family: string, data: Record<string, string | number>) => ({
  peerId: 7, peerAddress: '192.0.2.2', peerAsn: 65002, routerId: 1, routerName: 'leaf1', nodeId: null,
  rib: 'adj-rib-in-post-policy', family, pathId: 0, updated: 1700000000000, data, entryNodeId: null, entryNodeLabel: null, nextHop: '192.0.2.9'
} as BmpFamilyEntry)

const views = (tab: string) => BMP_FAMILY_TABS.find(candidate => candidate.value === tab)!.views

const mountSearch = (tab: string) => mount(BmpFamilySearch, {
  props: { views: views(tab) },
  global: { plugins: [PrimeVue], stubs: { 'router-link': { template: '<a><slot /></a>' }}}
})

describe('BmpFamilySearch.vue', () => {
  beforeEach(() => {
    vi.mocked(getBmpFamilyEntries).mockReset()
    vi.mocked(getBmpFamilyEntries).mockResolvedValue([])
  })

  it('lists the first page of the family at once, with its fields as columns', async () => {
    vi.mocked(getBmpFamilyEntries).mockResolvedValue([
      entry('evpn', { typeName: 'mac-ip', mac: '00:1b:21:3c:4d:5e', ip: '10.1.1.5', vni: 10100 })
    ])

    const wrapper = mountSearch('evpn')
    await flushPromises()

    expect(getBmpFamilyEntries).toHaveBeenCalledWith('evpn', expect.objectContaining({ limit: 100, offset: 0 }))

    const text = wrapper.find('[data-test="bmp-family-table"]').text()
    expect(text).toContain('00:1b:21:3c:4d:5e')
    expect(text).toContain('10100')
    expect(text).toContain('leaf1')
    expect(wrapper.find('[data-test="bmp-family-view"]').exists()).toBe(false)
  })

  it('searches by the fields of the family', async () => {
    const wrapper = mountSearch('evpn')
    await flushPromises()

    await wrapper.find('[data-test="bmp-family-filter-mac"]').setValue(' 00:1b:21:3c:4d:5e ')
    await wrapper.find('[data-test="bmp-family-filter"]').trigger('submit')
    await flushPromises()

    expect(getBmpFamilyEntries).toHaveBeenLastCalledWith('evpn', expect.objectContaining({ mac: '00:1b:21:3c:4d:5e', offset: 0 }))
    expect(wrapper.find('[data-test="bmp-family-empty"]').text()).toContain('No EVPN routes')
  })

  it('offers the kinds of entries a tab has more than one of', async () => {
    vi.mocked(getBmpFamilyEntries).mockResolvedValue([
      { ...entry('ls-node', { igpRouterId: '0000.0000.0001', routerId: '10.0.0.1' }), entryNodeId: 201, entryNodeLabel: 'pe1.example.org' }
    ])

    const wrapper = mountSearch('link-state')
    await flushPromises()

    // Asks for the node of each router, by the fields that may hold one of its addresses
    expect(getBmpFamilyEntries).toHaveBeenCalledWith('ls-node', expect.objectContaining({ nodeBy: 'routerId,routerIdV6,igpRouterId' }))
    expect(wrapper.find('[data-test="bmp-family-node"]').text()).toBe('pe1.example.org')
    expect(wrapper.find('[data-test="bmp-family-view"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="bmp-family-filter-igpRouterId"]').exists()).toBe(true)
  })

  it('says when the entries could not be loaded', async () => {
    vi.mocked(getBmpFamilyEntries).mockRejectedValue({ response: { status: 503 }})

    const wrapper = mountSearch('evpn')
    await flushPromises()

    expect(wrapper.find('[data-test="bmp-family-error"]').text()).toContain('not available')
  })
})
