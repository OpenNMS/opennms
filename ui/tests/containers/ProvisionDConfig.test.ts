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

import ExternalRequisitionsHelp from '@/components/Configuration/ExternalRequisitionsHelp.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import ProvisionDConfig from '@/containers/ProvisionDConfig.vue'
import { createTestingPinia } from '@pinia/testing'
import { mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it, vi } from 'vitest'

const mountPage = () => mount(ProvisionDConfig, {
  global: {
    plugins: [PrimeVue, createTestingPinia({ createSpy: vi.fn })],
    stubs: { RouterLink: RouterLinkStub, ConfigurationTableWrapper: true, ThreadPools: true }
  }
})

describe('ProvisionDConfig.vue', () => {
  it('titles the page and offers the external requisitions help from the page header', () => {
    const wrapper = mountPage()

    expect(wrapper.findComponent(PageHeader).props('title')).toBe('External Requisitions and Thread Pools')
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About External Requisitions')
    expect(wrapper.get('[data-test="page-subtitle"]').text()).toContain('An external requisition imports the nodes')
    expect(wrapper.findAll('h1')).toHaveLength(1)
  })
})

describe('ExternalRequisitionsHelp.vue', () => {
  it('explains every external source type, each with its documentation link', () => {
    const wrapper = mount(ExternalRequisitionsHelp)
    const titles = wrapper.findAll('.section-title').map(t => t.text())

    expect(titles).toEqual([
      'External Requisition', 'File', 'HTTP(S)', 'DNS', 'VMware',
      'Requisition Plugin', 'OpenDaylight', 'ACI', 'Zabbix', 'Azure IoT', 'PRIS'
    ])
    expect(wrapper.findAll('a[target="_blank"]')).toHaveLength(titles.length)
  })
})
