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

import DetailsSummaryRow from '@/components/Nodes/DetailsSummaryRow.vue'
import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

// happy-dom does no layout: the row is 1000 wide and its start (expander and badges) 300.
const sizes = [ref(1000), ref(300)]
let call = 0
vi.mock('@vueuse/core', async importOriginal => ({
  ...(await importOriginal<typeof import('@vueuse/core')>()),
  useElementSize: () => ({ width: sizes[call++ % 2], height: ref(0) })
}))

// The summary row of a details page: the expander and badges at the start, the menus at the end,
// and what the badges leave for the menus measured, so the menus know when to collapse.
describe('DetailsSummaryRow.vue', () => {
  const mountRow = () => {
    call = 0

    return mount(DetailsSummaryRow, {
      slots: {
        start: '<span data-test="badges">badges</span>',
        menus: '<template #menus="{ availableWidth }"><span data-test="menus">{{ availableWidth }}</span></template>'
      }
    })
  }

  it('puts the start and the menus in the row', () => {
    const wrapper = mountRow()

    expect(wrapper.find('.details-summary-start [data-test="badges"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="menus"]').exists()).toBe(true)
  })

  // Measured once the row is in the page: its template ref is set after the first render.
  it('gives the menus the row\'s width less the start\'s', async () => {
    const wrapper = mountRow()
    await wrapper.vm.$nextTick()

    expect(wrapper.get('[data-test="menus"]').text()).toBe('700')
  })

  it('gives the menus no width until the row is measured', async () => {
    const wrapper = mountRow()
    sizes[0].value = 0
    await wrapper.vm.$nextTick()

    expect(wrapper.get('[data-test="menus"]').text()).toBe('')
    sizes[0].value = 1000
  })
})
