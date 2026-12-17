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

import { mount, RouterLinkStub } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import PrimeVue from 'primevue/config'
import ManagementIPTooltipCell from '@/components/Nodes/NodeList/ManagementIPTooltipCell.vue'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { useMenuStore } from '@/stores/menuStore'
import { IpInterface, Node } from '@/types/index'

// The cell builds its own link off menuStore now, rather than taking a computeNodeIpInterfaceLink
// prop from NodesTable — so the link is exercised here, at the component that renders it.
const node = { id: '42', label: 'srv-42' } as unknown as Node

const mountCell = (ipInterfaces: Partial<IpInterface>[]) => {
  const pinia = createTestingPinia({ createSpy: vi.fn })
  useMenuStore(pinia).mainMenu = { baseHref: '/opennms/' } as never

  return mount(ManagementIPTooltipCell, {
    props: {
      node,
      nodeToIpInterfaceMap: new Map([['42', ipInterfaces as IpInterface[]]])
    },
    global: {
      plugins: [pinia, PrimeVue],
      stubs: { RouterLink: RouterLinkStub }
    }
  })
}

const managedPrimary = (ipAddress: string) => ({ id: '1', ipAddress, isManaged: 'M', snmpPrimary: 'P' })

describe('ManagementIPTooltipCell.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('links the address to the interface page for this node', () => {
    const wrapper = mountCell([managedPrimary('10.0.0.44')])

    expect(wrapper.find('a').text()).toBe('10.0.0.44')
    expect(wrapper.getComponent(RouterLinkStub).props('to')).toEqual(ipInterfaceRoute('42', '10.0.0.44'))
  })

  // The route carries the address as stored; vue-router encodes it, so a zone index's '%' does
  // not start an escape (see ipInterfaceRoute.test.ts).
  it('passes a scoped IPv6 address as it is', () => {
    const wrapper = mountCell([managedPrimary('fe80::1%eth0')])

    expect(wrapper.getComponent(RouterLinkStub).props('to')).toEqual(ipInterfaceRoute('42', 'fe80::1%eth0'))
  })

  // The address route would show the node's first 0.0.0.0 interface, which may be another.
  it('links a 0.0.0.0 interface to its SNMP interface page by ifIndex', () => {
    const wrapper = mountCell([{ ...managedPrimary('0.0.0.0'), ifIndex: '7' }])

    const link = wrapper.get('[data-test="management-ip-snmp-link"]')
    expect(link.text()).toBe('0.0.0.0')
    expect(link.attributes('href')).toBe('/opennms/element/snmpinterface.jsp?node=42&ifindex=7')
    expect(wrapper.findComponent(RouterLinkStub).exists()).toBe(false)
  })

  it('shows a 0.0.0.0 interface without an ifIndex as text', () => {
    const wrapper = mountCell([managedPrimary('0.0.0.0')])

    expect(wrapper.text()).toBe('0.0.0.0')
    expect(wrapper.find('a').exists()).toBe(false)
  })

  it('renders nothing when the node has no interface to show', () => {
    const wrapper = mountCell([])

    expect(wrapper.find('a').exists()).toBe(false)
  })
})
