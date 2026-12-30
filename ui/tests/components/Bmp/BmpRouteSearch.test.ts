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
import BmpRouteSearch from '@/components/Bmp/BmpRouteSearch.vue'
import { getBmpRouteHistory, getBmpRoutes } from '@/services/bmpService'
import { BmpPeer, BmpRoute } from '@/types/bmp'

vi.mock('@/services/bmpService', () => ({
  getBmpRoutes: vi.fn(),
  getBmpRouteHistory: vi.fn()
}))

const route = (prefix: string, extra: Partial<BmpRoute> = {}) => ({
  peerId: 7, peerAddress: '192.0.2.2', peerAsn: 65002, routerId: 1, routerName: 'border1', nodeId: null,
  rib: 'adj-rib-in-pre-policy', safi: 'unicast', distinguisher: null, prefix, pathId: 0, labels: null, updated: 1700000000000, withdrawn: null,
  origin: 'igp', asPath: '65002 65010', asPathLength: 2, originAs: 65010, originAsName: 'EXAMPLE', nextHop: '192.0.2.2', med: null,
  localPref: 100, communities: null, extCommunities: null, largeCommunities: null, rpki: 'valid', ...extra
} as BmpRoute)

const peer = { id: 7, type: 'global', address: '192.0.2.2', distinguisher: null, tableName: null, routerName: 'border1', nodeLabel: null } as BmpPeer

const mountSearch = (props: Record<string, unknown> = {}) => mount(BmpRouteSearch, {
  props,
  global: { plugins: [PrimeVue], stubs: { 'router-link': { template: '<a><slot /></a>' }}}
})

describe('BmpRouteSearch.vue', () => {
  beforeEach(() => {
    vi.mocked(getBmpRoutes).mockReset()
    vi.mocked(getBmpRouteHistory).mockReset()
    vi.mocked(getBmpRoutes).mockResolvedValue([route('10.1.2.0/24'), route('10.0.0.0/8', { rpki: 'invalid' })])
    vi.mocked(getBmpRouteHistory).mockResolvedValue([])
  })

  it('asks nothing until a search is made', () => {
    const wrapper = mountSearch()

    expect(getBmpRoutes).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="bmp-routes-empty"]').text()).toContain('Enter an address')
  })

  it('finds the routes covering an address and shows their origin validation', async () => {
    const wrapper = mountSearch()

    await wrapper.find('[data-test="bmp-route-prefix"]').setValue('10.1.2.3')
    await wrapper.find('[data-test="bmp-route-origin-as"]').setValue('65010')
    await wrapper.find('[data-test="bmp-route-filter"]').trigger('submit')
    await flushPromises()

    expect(getBmpRoutes).toHaveBeenCalledWith(expect.objectContaining({ prefix: '10.1.2.3', match: 'covering', originAs: 65010, pathAs: undefined, offset: 0 }))

    const rows = wrapper.findAll('tbody tr').map(tr => tr.text())

    expect(rows).toHaveLength(2)
    expect(rows[0]).toContain('10.1.2.0/24')
    expect(rows[0]).toContain('AS65010 EXAMPLE')
    expect(rows[0]).toContain('Valid')
    expect(rows[1]).toContain('Invalid')
  })

  it('lists the routes of a peer at once', async () => {
    const wrapper = mountSearch({ peer })

    await flushPromises()

    expect(getBmpRoutes).toHaveBeenCalledWith(expect.objectContaining({ peerId: 7 }))
    expect(wrapper.find('[data-test="bmp-route-scope"]').text()).toContain('192.0.2.2 on border1')
  })

  it('shows what the server says about a prefix that is none', async () => {
    vi.mocked(getBmpRoutes).mockRejectedValue({ response: { status: 400, data: 'Not an address or prefix: nonsense' }})
    const wrapper = mountSearch()

    await wrapper.find('[data-test="bmp-route-prefix"]').setValue('nonsense')
    await wrapper.find('[data-test="bmp-route-filter"]').trigger('submit')
    await flushPromises()

    expect(wrapper.find('[data-test="bmp-routes-error"]').text()).toBe('Not an address or prefix: nonsense')
  })

  it('searches the changes to routes and says why there may be none', async () => {
    const wrapper = mountSearch({ history: true })

    await wrapper.find('[data-test="bmp-route-prefix"]').setValue('10.1.0.0/16')
    await wrapper.find('[data-test="bmp-route-filter"]').trigger('submit')
    await flushPromises()

    expect(getBmpRouteHistory).toHaveBeenCalled()
    expect(getBmpRoutes).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="bmp-routes-empty"]').text()).toContain('unless the persisting adapter is set to keep it')
  })

  it('refuses an AS number that is none instead of searching without it', async () => {
    const wrapper = mountSearch()

    await wrapper.find('[data-test="bmp-route-origin-as"]').setValue('sixty-five thousand')
    await wrapper.find('[data-test="bmp-route-filter"]').trigger('submit')
    await flushPromises()

    expect(getBmpRoutes).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="bmp-routes-error"]').text()).toContain('AS number')

    await wrapper.find('[data-test="bmp-route-origin-as"]').setValue('AS65010')
    await wrapper.find('[data-test="bmp-route-filter"]').trigger('submit')
    await flushPromises()

    expect(getBmpRoutes).toHaveBeenLastCalledWith(expect.objectContaining({ originAs: 65010 }))
  })

  it('pages through the search that was made, whatever the form holds since', async () => {
    vi.mocked(getBmpRoutes).mockResolvedValue(Array.from({ length: 100 }, (_, i) => route(`10.${i}.0.0/16`)))
    const wrapper = mountSearch()

    await wrapper.find('[data-test="bmp-route-prefix"]').setValue('10.0.0.0/8')
    await wrapper.find('[data-test="bmp-route-filter"]').trigger('submit')
    await flushPromises()

    await wrapper.find('[data-test="bmp-route-prefix"]').setValue('192.0.2.0/24')
    await wrapper.find('[data-test="bmp-routes-next"]').trigger('click')
    await flushPromises()

    expect(getBmpRoutes).toHaveBeenLastCalledWith(expect.objectContaining({ prefix: '10.0.0.0/8', offset: 100 }))
    // A full page of rows takes its time to render when the whole suite runs
  }, 30000)

  it('forgets the routes of a peer when the peer is no longer the question', async () => {
    const wrapper = mountSearch({ peer })
    await flushPromises()
    expect(getBmpRoutes).toHaveBeenCalledWith(expect.objectContaining({ peerId: 7 }))

    await wrapper.setProps({ peer: null })
    await flushPromises()

    expect(wrapper.find('[data-test="bmp-routes-empty"]').text()).toContain('Enter an address')
    expect(wrapper.find('[data-test="bmp-routes-next"]').exists()).toBe(false)
  })
})
