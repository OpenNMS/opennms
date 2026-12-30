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

import IpInterfaceAvailabilityPanel from '@/components/Nodes/IpInterfaces/IpInterfaceAvailabilityPanel.vue'
import { NodeAvailability } from '@/types/index'
import { NodeOutageTimeline } from '@/types/nodeAvailabilityTimeline'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/services/index', () => ({
  default: {
    getNodeAvailabilityPercentage: vi.fn(),
    getNodeOutageTimeline: vi.fn()
  }
}))

import API from '@/services/index'

const getTimeline = vi.mocked(API.getNodeOutageTimeline)
const getAvailability = vi.mocked(API.getNodeAvailabilityPercentage)

const IP = 'fe80::1%5'

// The node's figure is 80, the interface's 99.5: the panel must show the interface's.
const availabilityDoc = (): NodeAvailability => ({
  availability: 80,
  id: 101,
  'service-count': 5,
  'service-down-count': 0,
  ipinterfaceCount: 1,
  'normal-threshold': 99.99,
  'warning-threshold': 97,
  ipinterfaces: [{
    address: IP,
    availability: 99.5,
    id: 1,
    services: [{ id: 10, name: 'ICMP', serviceId: 1, availability: 99.5 }]
  }]
})

const timelineDoc = (): NodeOutageTimeline => ({
  nodeId: 101,
  start: Date.now() - 86_400_000,
  end: Date.now(),
  nodeCreateTime: Date.now() - 1_000_000_000,
  count: 0,
  outage: []
})

const mountPanel = () =>
  mount(IpInterfaceAvailabilityPanel, {
    props: { nodeId: '101', ipAddress: IP, baseHref: '/opennms/' },
    global: {
      plugins: [createTestingPinia({ createSpy: vi.fn, stubActions: false }), PrimeVue],
      stubs: { TimeControls: true, RouterLink: RouterLinkStub }
    }
  })

describe('IpInterfaceAvailabilityPanel.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getAvailability.mockResolvedValue(availabilityDoc())
    getTimeline.mockResolvedValue(timelineDoc())
  })

  it('asks for the interface\'s roster and timeline only', async () => {
    mountPanel()
    await flushPromises()

    expect(getAvailability.mock.calls[0][0]).toBe('101')
    expect(getAvailability.mock.calls[0][4]).toBe(IP)
    expect(getTimeline.mock.calls[0][3]).toBe(IP)
  })

  it('shows the interface\'s figure, not the node\'s', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    expect(wrapper.get('[data-test="node-availability"]').text()).toBe('99.5% (warning)')
  })

  it('has a range picker and none of the node panel\'s extras', async () => {
    const wrapper = mountPanel()
    await flushPromises()

    expect(wrapper.find('[data-test="availability-range"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="availability-details-button"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="availability-partial"]').exists()).toBe(false)
  })
})
