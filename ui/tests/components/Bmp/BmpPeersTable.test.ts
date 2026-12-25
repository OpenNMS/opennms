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

import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import BmpPeersTable from '@/components/Bmp/BmpPeersTable.vue'
import { BmpPeer } from '@/types/bmp'

const peer = (extra: Partial<BmpPeer>) => ({
  id: 1, routerId: 1, routerName: 'border1', nodeId: null, nodeLabel: null, type: 'global', distinguisher: null, address: '192.0.2.2',
  asn: 65002, asName: null, bgpId: '192.0.2.2', hostname: null, tableName: null, localAddress: null, localAsn: null, up: true,
  lastUp: 1700000000000, lastDown: null, downReason: null, peerNodeId: null, peerNodeLabel: null, capabilitiesSent: null,
  capabilitiesReceived: null, routes: null, ...extra
} as BmpPeer)

const mountTable = (props: Record<string, unknown> = {}) => mount(BmpPeersTable, {
  props: { peers: [], loading: false, error: '', ...props },
  global: { plugins: [PrimeVue], stubs: { 'router-link': { template: '<a><slot /></a>' }}}
})

describe('BmpPeersTable.vue', () => {
  it('shows the state of each session and why one is down', () => {
    const wrapper = mountTable({
      peers: [
        peer({ id: 1 }),
        peer({ id: 2, address: '192.0.2.3', up: false, downReason: 'Closed by the peer with a notification: Administrative shutdown (6/2)' }),
        peer({ id: 3, type: 'loc-rib', address: null })
      ]
    })
    const rows = wrapper.findAll('tbody tr').map(tr => tr.text())

    expect(rows[0]).toContain('192.0.2.2')
    expect(rows[0]).toContain('Up')
    expect(rows[1]).toContain('Down')
    expect(rows[1]).toContain('Administrative shutdown')
    expect(rows[2]).toContain('Loc-RIB')
  })

  it('leaves out the router where the page already names it', () => {
    const headers = (showRouter: boolean) => mountTable({ peers: [peer({})], showRouter }).findAll('th').map(th => th.text())

    expect(headers(true)).toContain('Router')
    expect(headers(false)).not.toContain('Router')
  })

  it('asks for the routes of a peer', async () => {
    const wrapper = mountTable({ peers: [peer({ id: 9 })] })

    await wrapper.find('[data-test="bmp-peer-routes-9"]').trigger('click')

    expect(wrapper.emitted('show-routes')?.[0]?.[0]).toMatchObject({ id: 9 })
  })

  it('shows an error in place of the table', () => {
    const wrapper = mountTable({ error: 'The peers could not be loaded.' })

    expect(wrapper.find('[data-test="bmp-peers-error"]').text()).toBe('The peers could not be loaded.')
    expect(wrapper.find('table').exists()).toBe(false)
  })
})
