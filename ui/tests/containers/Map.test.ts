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
    const container = wrapper.find('.splitpanes').element as HTMLElement
    const splitter = wrapper.find('.splitpanes__splitter').element as HTMLElement

    // happy-dom has no layout: give the container a 1000px height and the splitter a position, which
    // is all splitpanes reads to turn the mouse position into pane sizes
    vi.spyOn(container, 'getBoundingClientRect').mockReturnValue({ top: 0, left: 0 } as DOMRect)
    Object.defineProperty(container, 'clientHeight', { configurable: true, value: 1000 })
    vi.spyOn(splitter, 'getBoundingClientRect').mockReturnValue({ top: 960, left: 0 } as DOMRect)

    await wrapper.find('.splitpanes__splitter').trigger('dblclick')
    expect(paneSizes(wrapper)).toEqual([96, 4])

    // drag the splitter from 960px up to 500px: splitpanes emits `resized` with its own payload
    splitter.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, clientY: 960 }))
    document.dispatchEvent(new MouseEvent('mousemove', { bubbles: true, clientY: 500 }))
    await vi.advanceTimersToNextFrame()
    document.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, clientY: 500 }))
    await flushPromises()
    expect(paneSizes(wrapper)).toEqual([50, 50])

    // let splitpanes finish the drag, so the next double-click is not taken as part of it
    await vi.advanceTimersByTimeAsync(100)
    await wrapper.find('.splitpanes__splitter').trigger('dblclick')
    expect(paneSizes(wrapper)).toEqual([96, 4])
  })
})
