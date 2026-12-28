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

import SnmpInterfaceIpAddresses from '@/components/Nodes/SnmpInterfaces/SnmpInterfaceIpAddresses.vue'
import { ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/services/index', () => ({
  default: { getSnmpInterfaceIpInterfaces: vi.fn() }
}))

import API from '@/services/index'

const getIpInterfaces = vi.mocked(API.getSnmpInterfaceIpInterfaces)

type Answer = Awaited<ReturnType<typeof API.getSnmpInterfaceIpInterfaces>>

const loaded = (...ipInterfaces: Record<string, unknown>[]) =>
  ({ success: true, message: '', payload: ipInterfaces }) as unknown as Answer
const failed: Answer = { success: false, message: 'Unable to load the IP interfaces of the SNMP interface.' }

const ip = (id: number, ipAddress: string, isManaged = 'M', snmpPrimary = 'N') => ({ id, ipAddress, isManaged, snmpPrimary })

const deferred = () => {
  let resolve!: (value: Answer) => void
  const promise = new Promise<Answer>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

const mountPanel = async () => {
  const wrapper = mount(SnmpInterfaceIpAddresses, {
    props: { nodeId: '5', ifIndex: 11 },
    global: { plugins: [PrimeVue], stubs: { RouterLink: RouterLinkStub }}
  })
  await flushPromises()

  return wrapper
}

type Wrapper = Awaited<ReturnType<typeof mountPanel>>

const rows = (wrapper: Wrapper) => wrapper.findAll('li').map(li => li.findAll('li > *').map(cell => cell.text()))
const retry = (wrapper: Wrapper) => wrapper.find('[data-test="snmp-interface-ip-addresses-retry"]')

describe('SnmpInterfaceIpAddresses.vue', () => {
  beforeEach(() => {
    vi.resetAllMocks()
  })

  it('lists each address with its managed status and SNMP role', async () => {
    getIpInterfaces.mockResolvedValue(loaded(ip(1, '10.0.0.5', 'M', 'P'), ip(3, '10.0.0.7'), ip(2, 'fe80::1%5', 'U', 'S')))
    const wrapper = await mountPanel()

    expect(getIpInterfaces).toHaveBeenCalledWith('5', 11)
    expect(wrapper.attributes('data-test')).toBe('snmp-interface-ip-addresses')
    expect(wrapper.get('.title').text()).toBe('IP Addresses')
    expect(rows(wrapper)).toEqual([
      ['10.0.0.5', 'Managed', 'Primary'],
      ['10.0.0.7', 'Managed', ''],
      ['fe80::1%5', 'Unmanaged', 'Secondary']
    ])
    expect(wrapper.findAllComponents(RouterLinkStub).map(link => link.props('to'))).toEqual([
      ipInterfaceRoute('5', '10.0.0.5'), ipInterfaceRoute('5', '10.0.0.7'), ipInterfaceRoute('5', 'fe80::1%5')
    ])
  })

  it('lists the addresses in address order', async () => {
    getIpInterfaces.mockResolvedValue(loaded(ip(1, '10.0.0.10'), ip(2, '10.0.0.9')))
    const wrapper = await mountPanel()

    expect(rows(wrapper).map(([address]) => address)).toEqual(['10.0.0.9', '10.0.0.10'])
  })

  it('shows 0.0.0.0 as text', async () => {
    getIpInterfaces.mockResolvedValue(loaded(ip(1, '0.0.0.0')))
    const wrapper = await mountPanel()

    expect(rows(wrapper)[0][0]).toBe('0.0.0.0')
    expect(wrapper.findComponent(RouterLinkStub).exists()).toBe(false)
  })

  it('says when there are none', async () => {
    getIpInterfaces.mockResolvedValue(loaded())
    const wrapper = await mountPanel()

    expect(wrapper.text()).toContain('No IP addresses.')
    expect(retry(wrapper).exists()).toBe(false)
  })

  it('does not say there are none while it loads', async () => {
    getIpInterfaces.mockReturnValue(deferred().promise)

    expect((await mountPanel()).text()).not.toContain('No IP addresses.')
  })

  it('shows a failure as a failure, and asks again', async () => {
    getIpInterfaces.mockResolvedValueOnce(failed)
    getIpInterfaces.mockResolvedValueOnce(loaded(ip(1, '10.0.0.5')))
    const wrapper = await mountPanel()

    expect(wrapper.text()).toContain(failed.message)
    expect(wrapper.text()).not.toContain('No IP addresses.')
    expect(retry(wrapper).text()).toBe('Try Again')

    await retry(wrapper).trigger('click')
    await flushPromises()

    expect(getIpInterfaces).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).not.toContain(failed.message)
    expect(rows(wrapper)[0][0]).toBe('10.0.0.5')
  })

  it.each([
    ['ifIndex', { ifIndex: 12 }, ['5', 12]],
    ['node', { nodeId: '6' }, ['6', 11]]
  ])('drops a late answer for another %s', async (_name, props, args) => {
    const first = deferred()
    getIpInterfaces.mockReturnValueOnce(first.promise)
    getIpInterfaces.mockResolvedValueOnce(loaded(ip(2, '10.0.0.12')))
    const wrapper = await mountPanel()

    await wrapper.setProps(props)
    await flushPromises()
    first.resolve(loaded(ip(1, '10.0.0.11')))
    await flushPromises()

    expect(getIpInterfaces).toHaveBeenLastCalledWith(...args)
    expect(rows(wrapper).map(([address]) => address)).toEqual(['10.0.0.12'])
  })

  it('clears the previous addresses while the next load', async () => {
    getIpInterfaces.mockResolvedValueOnce(loaded(ip(1, '10.0.0.11')))
    getIpInterfaces.mockReturnValueOnce(deferred().promise)
    const wrapper = await mountPanel()

    await wrapper.setProps({ ifIndex: 12 })
    await flushPromises()

    expect(rows(wrapper)).toEqual([])
  })
})
