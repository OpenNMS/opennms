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

import { mount } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import { describe, expect, it, vi } from 'vitest'
import DashboardFilterControl from '@/components/Dashboard/DashboardFilterControl.vue'
import { useDashboardStore } from '@/stores/dashboardStore'

vi.mock('@/services/categoryService', () => ({ getCategories: vi.fn().mockResolvedValue(false) }))

const mountControl = () => {
  const pinia = createTestingPinia({ createSpy: vi.fn })
  const store = useDashboardStore(pinia)
  const wrapper = mount(DashboardFilterControl, {
    global: { plugins: [PrimeVue, pinia], stubs: { OnmsPopover: { template: '<div><slot /></div>', methods: { toggle: () => undefined }}}}
  })
  const applyButton = () => wrapper.findAll('button').find(b => b.text() === 'Apply')!

  return { wrapper, store, applyButton }
}

describe('DashboardFilterControl.vue', () => {
  it('refuses an IP match that no address can match', async () => {
    const { wrapper, store, applyButton } = mountControl()
    await wrapper.get('[data-test="dashboard-filter-ip"]').setValue('10.0.*')

    expect(wrapper.text()).toContain('Enter a valid IPv4/IPv6 address or IPLIKE pattern')
    expect(applyButton().attributes('disabled')).toBeDefined()
    await applyButton().trigger('click')
    expect(store.setGlobalFilter).not.toHaveBeenCalled()
  })

  it('applies a pattern, without the spaces around its commas', async () => {
    const { wrapper, store, applyButton } = mountControl()
    await wrapper.get('[data-test="dashboard-filter-ip"]').setValue(' 10.1.*.1, 2 ')
    await applyButton().trigger('click')

    expect(store.setGlobalFilter).toHaveBeenCalledWith({ surveillanceCategories: [], ipMatch: '10.1.*.1,2' })
  })

  it('applies an empty IP match as none', async () => {
    const { store, applyButton } = mountControl()
    await applyButton().trigger('click')

    expect(store.setGlobalFilter).toHaveBeenCalledWith({ surveillanceCategories: [], ipMatch: null })
  })
})
