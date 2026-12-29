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

import IpInterfaceInfoPanel from '@/components/Nodes/IpInterfaces/IpInterfaceInfoPanel.vue'
import { snmpInterfaceRoute } from '@/lib/snmpInterfaceRoute'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { useAuthStore } from '@/stores/authStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/services/index', () => ({
  default: { getIpInterfacePollingPackages: vi.fn() }
}))

import API from '@/services/index'

const getPackages = vi.mocked(API.getIpInterfacePollingPackages)

// useRole binds the first pinia this file creates (see NodeDetailsLinks.test.ts), so one shared
// pinia, with roles set on it per test.
const pinia = createTestingPinia({ createSpy: vi.fn })
const authStore = useAuthStore(pinia)

const setRoles = (...roles: string[]) => {
  authStore.whoAmI = { ...authStore.whoAmI, roles } as never
}

const node = { id: '5', label: 'web-01' } as any

const ipInterface = (over: Record<string, unknown> = {}) => ({
  id: '10',
  ipAddress: 'fe80::1%5',
  hostName: 'web-01.example.com',
  isManaged: 'M',
  ifIndex: 3,
  monitoredServiceCount: 2,
  lastCapsdPoll: 1_700_000_000_000,
  snmpInterface: null,
  ...over
}) as any

const mountPanel = (over: Record<string, unknown> = {}) =>
  mount(IpInterfaceInfoPanel, {
    props: { node, ipInterface: ipInterface(over) },
    global: { plugins: [pinia], stubs: { RouterLink: RouterLinkStub }}
  })

const field = (wrapper: ReturnType<typeof mountPanel>, label: string) =>
  wrapper.findAll('[data-test="field"]').find(f => f.find('.label').text() === label)

const packages = (wrapper: ReturnType<typeof mountPanel>) => wrapper.find('[data-test="polling-packages"]')

describe('IpInterfaceInfoPanel.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    setRoles('ROLE_ADMIN')
    getPackages.mockResolvedValue({ kind: 'ok', packages: [] })
  })

  it('is the interface information panel', () => {
    const wrapper = mountPanel()

    expect(wrapper.get('[data-test="ip-interface-info-panel"]').find('.title').text()).toBe('Interface Information')
  })

  it('links the node back to Node Details', () => {
    const link = field(mountPanel(), 'Node')!.getComponent(RouterLinkStub)

    expect(link.props('to')).toEqual(nodeDetailsRoute('5'))
    expect(link.text()).toBe('web-01')
  })

  it('shows the hostname, the monitored service count and the last scan', () => {
    const wrapper = mountPanel()

    expect(field(wrapper, 'Hostname')!.text()).toContain('web-01.example.com')
    expect(field(wrapper, 'Monitored Services')!.text()).toContain('2')
    expect(field(wrapper, 'Last Service Scan')).toBeDefined()
  })

  it('shows the SNMP interface, linked to its page, only when there is one', () => {
    expect(mountPanel().find('[data-test="ip-interface-snmp-fields"]').exists()).toBe(false)

    const wrapper = mountPanel({
      snmpInterface: { ifIndex: 3, ifName: 'eth0', ifDescr: 'Ethernet', ifAlias: 'uplink', ifSpeed: 1000000000, physAddr: '0050568d1234' }
    })
    expect(field(wrapper, 'ifName')!.text()).toContain('eth0')
    expect(field(wrapper, 'physAddr')!.text()).toContain('0050568d1234')
    expect(field(wrapper, 'SNMP Interface')!.getComponent(RouterLinkStub).props('to')).toEqual(snmpInterfaceRoute(5, 3))
  })

  it.each([
    ['its ifName', { ifIndex: -100, ifName: 'eth0' }, 'eth0'],
    ['-- without an ifName', { ifIndex: -100, ifName: null }, '--']
  ])('shows an SNMP interface that was not in the ifTable as %s, with no link', (_name, snmpInterface, expected) => {
    const snmpField = field(mountPanel({ snmpInterface }), 'SNMP Interface')!

    expect(snmpField.get('.onms-col-8').text()).toBe(expected)
    expect(snmpField.findComponent(RouterLinkStub).exists()).toBe(false)
  })

  it('lists packages sorted', async () => {
    getPackages.mockResolvedValue({
      kind: 'ok',
      packages: [{ name: 'example2', services: ['HTTP'] }, { name: 'example1', services: ['ICMP', 'SNMP'] }]
    })
    const wrapper = mountPanel()
    await flushPromises()

    expect(getPackages).toHaveBeenCalledWith('5', 'fe80::1%5')
    expect(packages(wrapper).findAll('li').map(li => li.text())).toEqual(['example1: ICMP, SNMP', 'example2: HTTP'])
  })

  it('shows -- for a package that polls none of the interface\'s services', async () => {
    getPackages.mockResolvedValue({ kind: 'ok', packages: [{ name: 'strafer', services: [] }, { name: 'example1', services: ['ICMP'] }] })
    const wrapper = mountPanel()
    await flushPromises()

    expect(packages(wrapper).findAll('li').map(li => li.text())).toEqual(['example1: ICMP', 'strafer: --'])
  })

  it('lines the packages up with the fields above them', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    // The same label and value columns as NodeDetailsFieldList's rows, so the values start together.
    expect(packages(wrapper).classes()).toContain('onms-row')
    expect(packages(wrapper).get('.onms-col-4').text()).toBe('Polling Packages')
    expect(packages(wrapper).get('.onms-col-8').text()).toBe('None')
  })

  it('shows None for no packages', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    expect(packages(wrapper).text()).toContain('None')
  })

  it('hides polling packages from a non-admin without asking', async () => {
    setRoles('ROLE_USER')
    const wrapper = mountPanel()
    await flushPromises()

    expect(getPackages).not.toHaveBeenCalled()
    expect(packages(wrapper).exists()).toBe(false)
  })

  it('hides polling packages on a 403', async () => {
    getPackages.mockResolvedValue({ kind: 'forbidden' })
    const wrapper = mountPanel()
    await flushPromises()

    expect(packages(wrapper).exists()).toBe(false)
  })

  it('shows a failed packages message', async () => {
    getPackages.mockResolvedValue({ kind: 'failed', message: 'Package filter for example1 is invalid' })
    const wrapper = mountPanel()
    await flushPromises()

    expect(packages(wrapper).text()).toContain('Package filter for example1 is invalid')
  })

  it('shows no packages for an unmanaged interface', async () => {
    const wrapper = mountPanel({ isManaged: 'U' })
    await flushPromises()

    expect(getPackages).not.toHaveBeenCalled()
    expect(packages(wrapper).exists()).toBe(false)
  })

  it('asks again for a new address', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    await wrapper.setProps({ ipInterface: ipInterface({ ipAddress: '10.0.0.2' }) })
    await flushPromises()

    expect(getPackages).toHaveBeenLastCalledWith('5', '10.0.0.2')
  })
})
