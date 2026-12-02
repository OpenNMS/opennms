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

import Map from '@/containers/Map.vue'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount } from '@vue/test-utils'
import { Pane, Splitpanes } from 'splitpanes'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const invalidateSizeFn = vi.fn()

const LeafletMapStub = {
  name: 'LeafletMap',
  template: '<div data-test="leaflet-stub"></div>',
  setup(_props: unknown, { expose }: { expose: (exposed: Record<string, unknown>) => void }) {
    expose({ invalidateSizeFn })
    return {}
  }
}

const GridTabsStub = {
  name: 'GridTabs',
  template: '<div data-test="grid-tabs-stub"></div>'
}

const mountComponent = async () => {
  const wrapper = mount(Map, {
    attachTo: document.body,
    global: {
      plugins: [createTestingPinia()],
      stubs: { LeafletMap: LeafletMapStub, GridTabs: GridTabsStub }
    }
  })
  await flushPromises()
  return wrapper
}

const paneSizes = (wrapper: Awaited<ReturnType<typeof mountComponent>>) =>
  wrapper.findAllComponents(Pane).map(pane => pane.props('size'))

describe('Map.vue', () => {
  beforeEach(() => {
    vi.useFakeTimers()
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.clearAllMocks()
    document.body.innerHTML = ''
  })

  it('starts with the map at 72% and the grid at 28%', async () => {
    const wrapper = await mountComponent()

    expect(paneSizes(wrapper)).toEqual([72, 28])
  })

  it('collapses the bottom pane when the splitter is double-clicked', async () => {
    const wrapper = await mountComponent()

    await wrapper.find('.splitpanes__splitter').trigger('dblclick')

    expect(paneSizes(wrapper)).toEqual([96, 4])
    expect(wrapper.findComponent(Splitpanes).emitted('pane-maximize')).toBeUndefined()

    await vi.advanceTimersByTimeAsync(250)
    expect(invalidateSizeFn).toHaveBeenCalled()
  })

  it('collapses the bottom pane again after the user drags it open', async () => {
    const wrapper = await mountComponent()
    const splitpanes = wrapper.findComponent(Splitpanes)

    await wrapper.find('.splitpanes__splitter').trigger('dblclick')
    splitpanes.vm.$emit('resized', {
      panes: [
        { min: 1, max: 100, size: 50 },
        { min: 1, max: 100, size: 50 }
      ]
    })
    await flushPromises()
    expect(paneSizes(wrapper)).toEqual([50, 50])

    await wrapper.find('.splitpanes__splitter').trigger('dblclick')
    expect(paneSizes(wrapper)).toEqual([96, 4])
  })
})
