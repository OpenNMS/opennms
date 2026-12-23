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
import NodeBgpPeersPanel from '@/components/Bmp/NodeBgpPeersPanel.vue'
import { getBmpPeers } from '@/services/bmpService'
import { BmpPeer } from '@/types/bmp'

const push = vi.fn()

vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  const route = reactive({ params: { id: '144' }})

  return { useRoute: () => route, useRouter: () => ({ push }) }
})

vi.mock('@/services/bmpService', () => ({ getBmpPeers: vi.fn() }))

const peer = { id: 9, type: 'global', address: '192.0.2.2', distinguisher: null, tableName: null, asn: 65002, asName: null, up: true } as BmpPeer

const mountPanel = () => mount(NodeBgpPeersPanel, {
  global: { plugins: [PrimeVue], stubs: { 'router-link': { template: '<a><slot /></a>' }}}
})

describe('NodeBgpPeersPanel.vue', () => {
  beforeEach(() => {
    push.mockClear()
    vi.mocked(getBmpPeers).mockReset()
  })

  it('lists the peers the node reports over BMP', async () => {
    vi.mocked(getBmpPeers).mockResolvedValue([peer])
    const wrapper = mountPanel()

    await flushPromises()

    expect(getBmpPeers).toHaveBeenCalledWith({ nodeId: 144, limit: 1000 })
    expect(wrapper.find('[data-test="bgp-peers-panel"]').text()).toContain('192.0.2.2')
    // The node page names the router already
    expect(wrapper.findAll('th').map(th => th.text())).not.toContain('Router')
  })

  it('is not there for a node that reports no peers', async () => {
    vi.mocked(getBmpPeers).mockResolvedValue([])
    const wrapper = mountPanel()

    await flushPromises()

    expect(wrapper.find('[data-test="bgp-peers-panel"]').exists()).toBe(false)
  })

  it('is not there when the peers cannot be loaded', async () => {
    vi.mocked(getBmpPeers).mockRejectedValue(new Error('503'))
    const wrapper = mountPanel()

    await flushPromises()

    expect(wrapper.find('[data-test="bgp-peers-panel"]').exists()).toBe(false)
  })

  it('opens the routes of a peer on the BGP Monitoring page', async () => {
    vi.mocked(getBmpPeers).mockResolvedValue([peer])
    const wrapper = mountPanel()

    await flushPromises()
    await wrapper.find('[data-test="bmp-peer-routes-9"]').trigger('click')

    expect(push).toHaveBeenCalledWith({ path: '/bgp-monitoring', query: { peer: '9' }})
  })
})
