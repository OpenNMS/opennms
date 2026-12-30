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

import DetailsMenubar from '@/components/Nodes/DetailsMenubar.vue'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

// happy-dom does no layout, so the measured width of the full row of menus is set by each test.
const fullRowWidth = ref(0)
vi.mock('@vueuse/core', async importOriginal => ({
  ...(await importOriginal<typeof import('@vueuse/core')>()),
  useElementSize: () => ({ width: fullRowWidth, height: ref(0) })
}))

const items = [
  { label: 'Inventory', items: [{ label: 'Metadata', command: () => undefined }] },
  { label: 'Admin', items: [{ label: 'Rescan', command: () => undefined }] }
]

const mountBar = (props: object = {}, slots: Record<string, string> = {}) =>
  mount(DetailsMenubar, {
    props: { items, label: 'Node links', ...props },
    slots,
    global: { plugins: [PrimeVue] }
  })

// The menus of a details page (Node Details, IP Interface), in one row beside its badges, that
// collapse to a hamburger button when the row has no room for them.
describe('DetailsMenubar.vue', () => {
  it('renders the menus inside a nav with the given label', () => {
    const wrapper = mountBar()

    expect(wrapper.find('nav[aria-label="Node links"]').exists()).toBe(true)
    expect(wrapper.findComponent({ name: 'Menubar' }).exists()).toBe(true)
  })

  it('renders its slot inside the wrapper, outside the nav', () => {
    const wrapper = mountBar({}, { default: '<p data-test="extra">dialog</p>' })

    expect(wrapper.find('[data-test="extra"]').exists()).toBe(true)
    expect(wrapper.find('nav [data-test="extra"]').exists()).toBe(false)
  })

  describe('collapsing to the hamburger button', () => {
    const bars = (wrapper: ReturnType<typeof mountBar>) => wrapper.findAllComponents({ name: 'OnmsMenubar' })

    beforeEach(() => {
      fullRowWidth.value = 400
    })

    it('leaves it to the viewport when the page gives no width', () => {
      expect(bars(mountBar())[0].props('collapsed')).toBeUndefined()
    })

    it('shows the full row while the menus fit, and collapses once they do not', async () => {
      vi.useFakeTimers()
      const wrapper = mountBar({ availableWidth: 400 })
      expect(bars(wrapper)[0].props('collapsed')).toBe(false)

      await wrapper.setProps({ availableWidth: 399 })
      await vi.advanceTimersByTimeAsync(200)
      expect(bars(wrapper)[0].props('collapsed')).toBe(true)
      vi.useRealTimers()
    })

    // Each change mounts the bar again and closes an open dropdown.
    it('waits for the room to settle before it changes the bar', async () => {
      vi.useFakeTimers()
      const wrapper = mountBar({ availableWidth: 400 })
      const uid = bars(wrapper)[0].vm.$.uid

      await wrapper.setProps({ availableWidth: 399 })
      await vi.advanceTimersByTimeAsync(100)
      expect(bars(wrapper)[0].props('collapsed')).toBe(false)

      // Back across before it settled: the bar never changed.
      await wrapper.setProps({ availableWidth: 450 })
      await vi.advanceTimersByTimeAsync(300)
      expect(bars(wrapper)[0].props('collapsed')).toBe(false)
      expect(bars(wrapper)[0].vm.$.uid).toBe(uid)
      vi.useRealTimers()
    })

    // The bar shown, not the measured copy.
    const shownBar = (wrapper: ReturnType<typeof mountBar>) =>
      bars(wrapper).find(bar => !bar.element.closest?.('.node-details-links-measure'))

    it('collapses when the badges leave no room at all', () => {
      expect(shownBar(mountBar({ availableWidth: 0 }))!.props('collapsed')).toBe(true)
    })

    // OnmsMenubar mounts again for each change of `collapsed`, so a guess shown before the
    // measurements would mean a mount for the guess and another for the answer.
    it('shows no bar until the page has measured its room', async () => {
      const wrapper = mountBar({ availableWidth: null })
      expect(shownBar(wrapper)).toBeUndefined()
      expect(wrapper.find('.node-details-links-measure').exists()).toBe(true)

      await wrapper.setProps({ availableWidth: 300 })
      expect(shownBar(wrapper)!.props('collapsed')).toBe(true)
    })

    it('shows no bar until the full row has been measured', async () => {
      fullRowWidth.value = 0
      const wrapper = mountBar({ availableWidth: 300 })
      expect(shownBar(wrapper)).toBeUndefined()

      fullRowWidth.value = 400
      await wrapper.vm.$nextTick()
      expect(shownBar(wrapper)!.props('collapsed')).toBe(true)
    })

    it('keeps its answer while the page has no measurement', async () => {
      const wrapper = mountBar({ availableWidth: 300 })
      const bar = shownBar(wrapper)!

      await wrapper.setProps({ availableWidth: null })
      expect(shownBar(wrapper)!.props('collapsed')).toBe(true)
      // The same bar, not one mounted again.
      expect(shownBar(wrapper)!.vm.$.uid).toBe(bar.vm.$.uid)
    })

    // Queries for the links (the smoke tests use //nav[@data-test='node-details-links']//...) must
    // find each menu once, not again in the copy.
    it('keeps the measured copy out of the nav', () => {
      const wrapper = mountBar({ availableWidth: 500 })
      const nav = wrapper.get('nav')

      expect(nav.find('.node-details-links-measure').exists()).toBe(false)
      expect(nav.findAll('.p-menubar')).toHaveLength(1)
      expect(wrapper.find('.node-details-links-measure .p-menubar').exists()).toBe(true)
    })

    // The page lays out the wrapper; the smoke tests read data-* from the nav.
    it('puts class and style on the wrapper, and other attributes on the nav', () => {
      const wrapper = mountBar({ class: 'node-summary-links', style: 'margin-left: auto', 'data-requisition-checked': 'true', 'data-test': 'node-details-links' })
      const nav = wrapper.get('nav')

      expect(wrapper.classes()).toEqual(expect.arrayContaining(['node-details-links', 'node-summary-links']))
      expect(wrapper.attributes('style')).toContain('margin-left: auto')
      expect(wrapper.attributes('data-requisition-checked')).toBeUndefined()
      expect(nav.attributes('data-requisition-checked')).toBe('true')
      expect(nav.classes()).not.toContain('node-summary-links')
    })

    // The second bar is the one measured: it has to stay a full row, and out of reach.
    it('measures a full row that is hidden from assistive technology and input', () => {
      const wrapper = mountBar({ availableWidth: 100 })
      const measure = wrapper.find('.node-details-links-measure')

      expect(bars(wrapper)[1].props('collapsed')).toBe(false)
      expect(measure.attributes('aria-hidden')).toBe('true')
      expect(measure.attributes()).toHaveProperty('inert')
    })
  })

})
