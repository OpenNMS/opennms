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

import IpInterfaceStatusBanner from '@/components/Nodes/IpInterfaces/IpInterfaceStatusBanner.vue'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/services/index', () => ({
  default: { getIpInterfaceServices: vi.fn() }
}))

import API from '@/services/index'

const getServices = vi.mocked(API.getIpInterfaceServices)

const ok = (services: { name: string, down: boolean }[]) =>
  ({ success: true, message: '', payload: services.map(service => ({ ...service, polled: true })) })

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

const mountBanner = (props: Record<string, unknown> = {}) =>
  mount(IpInterfaceStatusBanner, { props: { nodeId: '5', ipAddress: 'fe80::1%5', isManaged: 'M', ...props }})

const message = (wrapper: ReturnType<typeof mountBanner>) => wrapper.get('[data-test="ip-interface-status"]').text()

describe('IpInterfaceStatusBanner.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('asks for the stored scoped address', async () => {
    getServices.mockResolvedValue(ok([]))
    mountBanner()
    await flushPromises()

    expect(getServices).toHaveBeenCalledWith('5', 'fe80::1%5')
  })

  it('shows the services\' state, tinted by it', async () => {
    getServices.mockResolvedValue(ok([{ name: 'ICMP', down: true }, { name: 'HTTP', down: false }]))
    const wrapper = mountBanner()
    await flushPromises()

    const banner = wrapper.get('[data-test="ip-interface-status"]')
    expect(banner.attributes('role')).toBe('status')
    // Down borrows Critical's red, but shows a status's symbol, never a severity's.
    expect(banner.classes()).toContain('node-details-banner--critical')
    expect(message(wrapper)).toContain('1 of 2 services down: ICMP')
    const icon = wrapper.get('[data-test="ip-interface-status-icon"]')
    expect(icon.attributes('data-status')).toBe('down')
    expect(icon.attributes('aria-hidden')).toBe('true')
    expect(wrapper.find('.severity-icon').exists()).toBe(false)
  })

  it('shows services that are all up in green', async () => {
    getServices.mockResolvedValue(ok([{ name: 'ICMP', down: false }]))
    const wrapper = mountBanner()
    await flushPromises()

    expect(wrapper.get('[data-test="ip-interface-status"]').classes()).toContain('node-details-banner--normal')
    expect(wrapper.get('[data-test="ip-interface-status-icon"]').attributes('data-status')).toBe('up')
  })

  it('drops a late answer for the previous address', async () => {
    const first = deferred<ReturnType<typeof ok>>()
    getServices.mockReturnValueOnce(first.promise as any)
    getServices.mockResolvedValueOnce(ok([{ name: 'SNMP', down: false }]))
    const wrapper = mountBanner({ ipAddress: '10.0.0.1' })

    await wrapper.setProps({ ipAddress: '10.0.0.2' })
    await flushPromises()
    first.resolve(ok([{ name: 'ICMP', down: true }]))
    await flushPromises()

    expect(message(wrapper)).toContain('All 1 service up')
  })

  it('keeps the last status when a refresh fails', async () => {
    getServices.mockResolvedValueOnce(ok([{ name: 'ICMP', down: false }]))
    getServices.mockResolvedValueOnce({ success: false, message: 'nope' })
    const wrapper = mountBanner()
    await flushPromises()

    await (wrapper.vm as any).fetchStatus()
    await flushPromises()

    expect(message(wrapper)).toContain('All 1 service up')
  })

  it('says the status is unavailable when the first load fails', async () => {
    getServices.mockResolvedValue({ success: false, message: 'nope' })
    const wrapper = mountBanner()
    await flushPromises()

    expect(message(wrapper)).toContain('Interface status is unavailable.')
    expect(wrapper.get('[data-test="ip-interface-status-icon"]').attributes('data-status')).toBe('unknown')
  })

  it('needs no services to say an unmanaged interface is not monitored', async () => {
    getServices.mockResolvedValue({ success: false, message: 'nope' })
    const wrapper = mountBanner({ isManaged: 'U' })
    await flushPromises()

    expect(message(wrapper)).toContain('Not monitored (Unmanaged)')
  })
})
