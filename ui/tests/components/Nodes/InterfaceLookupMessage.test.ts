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

import InterfaceLookupMessage from '@/components/Nodes/InterfaceLookupMessage.vue'
import { mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

const mountMessage = (props: { testId: string, failed?: boolean, nodeId?: string, nodeLabel?: string }) =>
  mount(InterfaceLookupMessage, {
    props: { heading: 'Interface Not Found', detail: 'Node 5 has no such interface.', ...props },
    global: { plugins: [PrimeVue], stubs: { RouterLink: RouterLinkStub }}
  })

describe('InterfaceLookupMessage.vue', () => {
  // The smoke tests of each page find its message by the page's own names.
  it.each(['ip-interface', 'snmp-interface'])('names its elements after the page: %s', (testId) => {
    const wrapper = mountMessage({ testId, failed: true, nodeId: '5', nodeLabel: 'web-01' })

    expect(wrapper.get(`[data-test="${testId}-lookup-message"]`).text()).toContain('Interface Not Found')
    expect(wrapper.find(`[data-test="${testId}-retry"]`).exists()).toBe(true)
    expect(wrapper.get(`[data-test="${testId}-node-link"]`).text()).toBe('Back to node web-01')
  })

  it('asks the page to try again', async () => {
    const wrapper = mountMessage({ testId: 'ip-interface', failed: true })
    await wrapper.get('[data-test="ip-interface-retry"]').trigger('click')

    expect(wrapper.emitted('retry')).toHaveLength(1)
  })

  it('offers no retry for an answer, and no link without a node', () => {
    const wrapper = mountMessage({ testId: 'ip-interface' })

    expect(wrapper.find('[data-test="ip-interface-retry"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="ip-interface-node-link"]').exists()).toBe(false)
  })
})
