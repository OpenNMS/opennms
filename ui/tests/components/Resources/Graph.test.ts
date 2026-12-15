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

import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import Graph from '@/components/Resources/Graph.vue'
import { useGraphStore } from '@/stores/graphStore'

// the chart itself is not under test, and Chart.js does not load under happy-dom
vi.mock('chart.js', () => ({
  Chart: class {
    static register() {}
    static getChart() {
      return undefined
    }
    update() {}
    destroy() {}
  },
  registerables: []
}))
vi.mock('chartjs-plugin-zoom', () => ({ default: {}}))

// a plain object, as the graph collection cell passes one, not a reactive one
const timeFrom = (startTime: number) => ({ startTime, endTime: startTime + 3600, format: 'HH:mm' })

describe('Graph.vue', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('renders again when the time prop is replaced by a plain object', async () => {
    // tests/setup.ts fails the test on any Vue warning, including
    // "Invalid watch source".
    const consoleLog = vi.spyOn(console, 'log').mockImplementation(() => {})
    const wrapper = mount(Graph, {
      props: { definition: 'mib2.bits', resourceId: 'node[1].nodeSnmp[]', time: timeFrom(0), label: 'rtr', isSingleGraph: false },
      global: { plugins: [createTestingPinia(), PrimeVue], stubs: { RouterLink: RouterLinkStub }}
    })
    await flushPromises()
    const store = useGraphStore()
    expect(store.getDefinitionData).toHaveBeenCalledTimes(1)

    await wrapper.setProps({ time: timeFrom(7200) })
    await flushPromises()
    expect(store.getDefinitionData).toHaveBeenCalledTimes(2)
    expect(consoleLog).toHaveBeenCalled()
  })

  it('encodes the label, definition and resource id in the single-graph and forecast links', async () => {
    vi.spyOn(console, 'log').mockImplementation(() => {})
    const resourceId = 'node[1].hrStorageIndex[/var]'
    const wrapper = mount(Graph, {
      props: { definition: 'hrStorage', resourceId, time: timeFrom(0), label: 'a/b', isSingleGraph: false },
      global: { plugins: [createTestingPinia(), PrimeVue], stubs: { RouterLink: RouterLinkStub }}
    })
    await flushPromises()

    const targets = wrapper.findAllComponents(RouterLinkStub).map(link => link.props('to'))
    expect(targets).toEqual([
      { path: `/resource-graphs/forecast/a%2Fb/hrStorage/${encodeURIComponent(resourceId)}` },
      { path: `/resource-graphs/graphs/a%2Fb/hrStorage/${encodeURIComponent(resourceId)}` }
    ])
  })

  it('names a resource with no label by its id in the links, since a path segment cannot be empty', async () => {
    vi.spyOn(console, 'log').mockImplementation(() => {})
    const resourceId = 'node[1].nodeSnmp[]'
    const wrapper = mount(Graph, {
      props: { definition: 'mib2.bits', resourceId, time: timeFrom(0), label: '', isSingleGraph: false },
      global: { plugins: [createTestingPinia(), PrimeVue], stubs: { RouterLink: RouterLinkStub }}
    })
    await flushPromises()

    const targets = wrapper.findAllComponents(RouterLinkStub).map(link => link.props('to'))
    const segment = encodeURIComponent(resourceId)
    expect(targets).toEqual([
      { path: `/resource-graphs/forecast/${segment}/mib2.bits/${segment}` },
      { path: `/resource-graphs/graphs/${segment}/mib2.bits/${segment}` }
    ])
  })

  it('offers no single-graph or forecast link without a graph name', async () => {
    vi.spyOn(console, 'log').mockImplementation(() => {})
    const wrapper = mount(Graph, {
      props: { definition: '', resourceId: 'node[1].nodeSnmp[]', time: timeFrom(0), label: 'rtr', isSingleGraph: false },
      global: { plugins: [createTestingPinia(), PrimeVue], stubs: { RouterLink: RouterLinkStub }}
    })
    await flushPromises()

    expect(wrapper.findAllComponents(RouterLinkStub)).toHaveLength(0)
  })

  it('gives graphs of resources with the same label their own canvas', async () => {
    // A link may name resources on several nodes, and each node's node-level resource has the same label.
    vi.spyOn(console, 'log').mockImplementation(() => {})
    const global = { plugins: [createTestingPinia(), PrimeVue], stubs: { RouterLink: RouterLinkStub }}
    const props = { definition: 'mib2.bits', time: timeFrom(0), label: 'Node-level Performance Data', isSingleGraph: false }
    const one = mount(Graph, { props: { ...props, resourceId: 'node[1].nodeSnmp[]' }, global })
    const two = mount(Graph, { props: { ...props, resourceId: 'node[2].nodeSnmp[]' }, global })
    await flushPromises()

    expect(one.get('canvas').attributes('id')).not.toBe(two.get('canvas').attributes('id'))
    expect(one.get('canvas').attributes('id')).toBe('node[1].nodeSnmp[]-mib2.bits')
  })

  it('takes the canvas id its host passes', async () => {
    vi.spyOn(console, 'log').mockImplementation(() => {})
    const wrapper = mount(Graph, {
      props: { definition: 'mib2.bits', resourceId: 'node[1].nodeSnmp[]', time: timeFrom(0), label: 'rtr', isSingleGraph: true, canvasId: 'cell-3' },
      global: { plugins: [createTestingPinia(), PrimeVue], stubs: { RouterLink: RouterLinkStub }}
    })
    await flushPromises()

    expect(wrapper.get('canvas').attributes('id')).toBe('cell-3')
  })

  it('shows the actions beside the title, and none when the host draws its own', async () => {
    vi.spyOn(console, 'log').mockImplementation(() => {})
    const props = { definition: 'mib2.bits', resourceId: 'node[1].nodeSnmp[]', time: timeFrom(0), label: 'rtr', isSingleGraph: false }
    const global = { plugins: [createTestingPinia(), PrimeVue], stubs: { RouterLink: RouterLinkStub }}

    const withActions = mount(Graph, { props, global })
    await flushPromises()
    const header = withActions.find('.graph-header')
    expect(header.find('[data-test="graph-title"]').exists()).toBe(true)
    expect(header.find('[data-test="open-graph-btn"]').exists()).toBe(true)

    const withoutActions = mount(Graph, { props: { ...props, showActions: false }, global })
    await flushPromises()
    expect(withoutActions.find('.graph-actions').exists()).toBe(false)
    expect(withoutActions.find('[data-test="graph-title"]').exists()).toBe(true)
  })
})
