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

import SnmpInterfaceInfoPanel from '@/components/Nodes/SnmpInterfaces/SnmpInterfaceInfoPanel.vue'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { mount, RouterLinkStub } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'

vi.mock('@/lib/displayTimeZone', () => ({ formatInDisplayZone: (value: number) => `fmt:${value}` }))

const mountPanel = (over: Record<string, unknown> = {}) =>
  mount(SnmpInterfaceInfoPanel, {
    props: {
      node: { id: '5', label: 'localhost' } as any,
      snmpInterface: {
        ifIndex: 11,
        ifName: 'en4',
        ifDescr: 'Ethernet 4',
        ifAlias: 'uplink',
        ifType: 6,
        ifSpeed: 1_000_000_000,
        physAddr: '0050568d1234',
        ifAdminStatus: 1,
        ifOperStatus: 2,
        lastCapsdPoll: 1000,
        lastSnmpPoll: 2000,
        ...over
      } as any
    },
    global: { stubs: { RouterLink: RouterLinkStub }}
  })

const rows = (wrapper: ReturnType<typeof mountPanel>) =>
  wrapper.findAll('[data-test="field"]').map(f => [f.get('.label').text(), f.get('.onms-col-8').text()])

describe('SnmpInterfaceInfoPanel.vue', () => {
  it('shows the fields of the interface, in order', () => {
    const wrapper = mountPanel()

    expect(wrapper.attributes('data-test')).toBe('snmp-interface-info-panel')
    expect(rows(wrapper)).toEqual([
      ['Node', 'localhost'],
      ['ifName', 'en4'],
      ['ifDescr', 'Ethernet 4'],
      ['ifAlias', 'uplink'],
      ['ifType', 'ethernetCsmacd (6)'],
      ['ifSpeed', '1 Gbps'],
      ['physAddr', '0050568d1234'],
      ['Admin Status', '1 (Up)'],
      ['Operational Status', '2 (Down)'],
      ['Last SNMP Table Scan', 'fmt:1000'],
      ['Last SNMP Poll', 'fmt:2000']
    ])
  })

  it('links the node to Node Details', () => {
    expect(mountPanel().getComponent(RouterLinkStub).props('to')).toEqual(nodeDetailsRoute('5'))
  })

  it('shows -- for every empty value', () => {
    const empty = Object.fromEntries([
      'ifName', 'ifDescr', 'ifAlias', 'ifType', 'ifSpeed', 'physAddr', 'ifAdminStatus', 'ifOperStatus', 'lastCapsdPoll', 'lastSnmpPoll'
    ].map(key => [key, null]))

    expect(rows(mountPanel(empty)).slice(1).map(([, value]) => value)).toEqual(Array(10).fill('--'))
  })

  it('shows -- for a MAC address of zeros', () => {
    expect(rows(mountPanel({ physAddr: '000000000000' }))).toContainEqual(['physAddr', '--'])
  })

  it('shows a speed of 0', () => {
    expect(rows(mountPanel({ ifSpeed: 0 }))).toContainEqual(['ifSpeed', '0 bps'])
  })
})
