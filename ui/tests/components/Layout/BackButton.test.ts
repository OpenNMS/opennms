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

import { enableAutoUnmount, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import BackButton from '@/components/Layout/BackButton.vue'

const push = vi.hoisted(() => vi.fn())
const useRouter = vi.hoisted(() => vi.fn(() => ({ push })))

vi.mock('vue-router', () => ({ useRouter }))

enableAutoUnmount(afterEach)

// records the tooltip text on the element, so that a test can read it
const tooltipStub = {
  mounted: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value)),
  updated: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value))
}

const mountButton = (props: Record<string, unknown>) => mount(BackButton, {
  props: props as never,
  global: { plugins: [PrimeVue], directives: { 'onms-tooltip': tooltipStub }}
})

describe('BackButton', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('navigates to `to` on click', async () => {
    const to = { name: 'Nodes' }
    const wrapper = mountButton({ label: 'Nodes', to })
    await wrapper.find('[data-test=back-button]').trigger('click')
    expect(push).toHaveBeenCalledWith(to)
    expect(wrapper.emitted('click')).toBeUndefined()
  })

  it('emits click when there is no `to`', async () => {
    const wrapper = mountButton({ label: 'Nodes' })
    await wrapper.find('[data-test=back-button]').trigger('click')
    expect(wrapper.emitted('click')).toHaveLength(1)
    expect(push).not.toHaveBeenCalled()
  })

  it('shows the label and a Back to tooltip', () => {
    const wrapper = mountButton({ label: 'Nodes' })
    const button = wrapper.find('[data-test=back-button]')
    expect(button.text()).toContain('Nodes')
    expect(button.attributes('data-tooltip')).toBe('Back to Nodes')
    expect(button.attributes('aria-label')).toBe('Back to Nodes')
  })

  it('keeps the full name of a long label in the tooltip and aria-label while the label truncates', () => {
    const long = 'A very long threshold group name that would push the trail off the bar'
    const wrapper = mountButton({ label: long })
    const button = wrapper.find('[data-test=back-button]')
    expect(button.find('.back-button-label').text()).toBe(long)
    expect(button.attributes('data-tooltip')).toBe(`Back to ${long}`)
    expect(button.attributes('aria-label')).toBe(`Back to ${long}`)
  })

  it('needs no router without `to`, so an in-tab editor can use it outside a router', async () => {
    const wrapper = mountButton({ label: 'Users' })
    await wrapper.find('[data-test=back-button]').trigger('click')
    expect(useRouter).not.toHaveBeenCalled()
    expect(wrapper.emitted('click')).toHaveLength(1)
  })
})
