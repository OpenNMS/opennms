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

import { flushPromises, mount } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import { reactive } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import FlowSankeyChart from '@/components/FlowGraphs/FlowSankeyChart.vue'
import FlowSeriesChart from '@/components/FlowGraphs/FlowSeriesChart.vue'
import FlowSummaryTable from '@/components/FlowGraphs/FlowSummaryTable.vue'
import AddToGraphCollectionDialog from '@/components/GraphCollections/AddToGraphCollectionDialog.vue'
import FlowGraphs from '@/containers/FlowGraphs.vue'
import { useAuthStore } from '@/stores/authStore'
import { createResultWithPayload } from '@/types/validation'

// hoisted: vi.mock factories run before the constants of this file exist
const {
  getFlowExporters, getFlowExporter, getFlowSeries, getFlowSummary, getFlowDscpValues, lookupNodeById, push, replace, routeHolder
} = vi.hoisted(() => ({
  getFlowExporters: vi.fn(),
  getFlowExporter: vi.fn(),
  getFlowSeries: vi.fn(),
  getFlowSummary: vi.fn(),
  getFlowDscpValues: vi.fn(),
  lookupNodeById: vi.fn(),
  push: vi.fn(),
  replace: vi.fn(),
  // the route of the page: a reactive object, made again for each test
  routeHolder: { current: { query: {} as Record<string, string> }}
}))

// partial: the service index exports every function of the module again
vi.mock(import('@/services/flowService'), async importOriginal => ({
  ...await importOriginal(),
  getFlowExporters: () => getFlowExporters(),
  getFlowExporter: (...a: unknown[]) => getFlowExporter(...a),
  getFlowSeries: (...a: unknown[]) => getFlowSeries(...a),
  getFlowSummary: (...a: unknown[]) => getFlowSummary(...a),
  getFlowDscpValues: (...a: unknown[]) => getFlowDscpValues(...a)
}))

vi.mock(import('@/services/nodeService'), async importOriginal => ({
  ...await importOriginal(),
  lookupNodeById: (...a: unknown[]) => lookupNodeById(...a)
}))

vi.mock('vue-router', async importOriginal => ({
  ...await importOriginal<typeof import('vue-router')>(),
  useRoute: () => routeHolder.current,
  useRouter: () => ({ push, replace })
}))

const ok = <T>(payload: T) => createResultWithPayload<T>(true, '', payload)
const failed = (message: string) => createResultWithPayload<never>(false, message)

const exporters = [
  { id: 3, label: 'router-b' },
  { id: 1, label: 'router-a' }
]

const summary = {
  start: 0,
  end: 1,
  headers: ['Application', 'Bytes In', 'Bytes Out'],
  rows: [['https', 1000, 500]]
}

const series = {
  start: 0,
  end: 1,
  columns: [{ label: 'https', ingress: true }],
  timestamps: [0],
  values: [[1000]]
}

const mountPage = (id?: string) => mount(FlowGraphs, {
  props: { id },
  global: {
    plugins: [PrimeVue, createTestingPinia({ stubActions: false })],
    stubs: {
      PageHeader: true,
      TimeControls: true,
      FlowSeriesChart: true,
      FlowSankeyChart: true,
      FlowSummaryTable: true,
      AddToGraphCollectionDialog: true
    }
  }
})

// A navigation gives the route a new query object.
const setQuery = (query: Record<string, string>) => {
  routeHolder.current.query = query
}

const nodeSelect = (wrapper: ReturnType<typeof mountPage>) => wrapper.findComponent('[data-test="flow-node"]') as any

describe('FlowGraphs', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    routeHolder.current = reactive({ query: {}})
    getFlowExporters.mockResolvedValue(ok(exporters))
    getFlowExporter.mockResolvedValue(ok({ interface: [{ index: 4, name: 'eth0' }] }))
    getFlowSeries.mockResolvedValue(ok(series))
    getFlowSummary.mockResolvedValue(ok(summary))
    getFlowDscpValues.mockResolvedValue(ok([0]))
    lookupNodeById.mockResolvedValue(ok({ id: '3', label: 'router-b' }))
  })

  it('offers "Add to collection" to a user who can write collections, and gives the selection without the time range', async () => {
    lookupNodeById.mockResolvedValue(ok({ id: '3', label: 'router-b', foreignSource: 'Routers', foreignId: 'b' }))
    setQuery({ ifIndex: '4', view: 'hosts', range: 'hours:4' })
    const wrapper = mountPage('3')
    await flushPromises()

    // The roles are not known yet, so the button is not shown.
    expect(wrapper.find('[data-test="flow-add-to-collection"]').exists()).toBe(false)

    const auth = useAuthStore()
    auth.whoAmI = { roles: ['ROLE_USER'] } as never
    auth.loaded = true
    await flushPromises()

    await wrapper.find('[data-test="flow-add-to-collection"]').trigger('click')
    await flushPromises()

    const dialog = wrapper.findComponent(AddToGraphCollectionDialog)
    expect(dialog.props('visible')).toBe(true)
    const graph = dialog.props('graph')
    expect(graph).toMatchObject({
      kind: 'flow',
      title: 'Throughput by Hosts (Top 10): eth0 (4)',
      resourceId: null,
      graphtype: null
    })
    const params = new URLSearchParams(graph.flowState as string)
    expect(params.get('node')).toBe('Routers:b')
    expect(params.get('view')).toBe('hosts')
    expect(params.get('ifIndex')).toBe('4')
    for (const key of ['range', 'start', 'end']) {
      expect(params.has(key)).toBe(false)
    }
    expect(dialog.props('details')).toEqual([
      { label: 'Node', value: 'router-b' },
      { label: 'Interface', value: 'eth0 (4)' },
      { label: 'Graph', value: 'Throughput by Hosts (Top 10)' }
    ])

    // A read-only user cannot add.
    auth.whoAmI = { roles: ['ROLE_USER', 'ROLE_READONLY'] } as never
    await flushPromises()
    expect(wrapper.find('[data-test="flow-add-to-collection"]').exists()).toBe(false)
  })

  it('says why the graph cannot be added when the node did not load', async () => {
    lookupNodeById.mockResolvedValue(createResultWithPayload(false, 'Failed to look up the node.'))
    const wrapper = mountPage('3')
    const auth = useAuthStore()
    auth.whoAmI = { roles: ['ROLE_USER'] } as never
    auth.loaded = true
    await flushPromises()

    expect(wrapper.find('[data-test="flow-add-to-collection"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="flow-node-note"]').text())
      .toBe('The node could not be loaded. This graph cannot be added to a graph collection. Reload the page to try again.')

    // A read-only user has no button, and thus no note about it.
    auth.whoAmI = { roles: ['ROLE_USER', 'ROLE_READONLY'] } as never
    await flushPromises()
    expect(wrapper.find('[data-test="flow-node-note"]').exists()).toBe(false)
  })

  it('says that the node was not found, and gives no note for a node that loaded', async () => {
    lookupNodeById.mockResolvedValue(ok(null))
    const wrapper = mountPage('3')
    const auth = useAuthStore()
    auth.whoAmI = { roles: ['ROLE_USER'] } as never
    auth.loaded = true
    await flushPromises()

    expect(wrapper.find('[data-test="flow-node-note"]').text()).toBe('Node 3 was not found. This graph cannot be added to a graph collection.')

    lookupNodeById.mockResolvedValue(ok({ id: '4', label: 'router-c' }))
    await wrapper.setProps({ id: '4' })
    await flushPromises()
    expect(wrapper.find('[data-test="flow-node-note"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="flow-add-to-collection"]').attributes('disabled')).toBeUndefined()
  })

  it('selects the node of the route and loads its flows', async () => {
    setQuery({ ifIndex: '4' })
    const wrapper = mountPage('3')
    await flushPromises()

    expect(nodeSelect(wrapper).props('modelValue')).toBe(3)
    expect(nodeSelect(wrapper).props('options')).toEqual([
      { label: 'router-a', value: 1 },
      { label: 'router-b', value: 3 }
    ])
    expect(getFlowExporter).toHaveBeenCalledWith('3')
    expect(getFlowSeries).toHaveBeenCalledWith(
      'applications',
      expect.objectContaining({ exporterNode: '3', ifIndex: 4, topN: 10, includeOther: true }),
      expect.any(Number)
    )
    // a table has no "Other" row
    expect(getFlowSummary).toHaveBeenCalledWith(
      'applications',
      expect.objectContaining({ exporterNode: '3', ifIndex: 4, includeOther: false })
    )
    expect(wrapper.findComponent(FlowSummaryTable).props('table')?.rows).toHaveLength(1)
    expect(replace).not.toHaveBeenCalled()
  })

  it('goes to the first node of the list when it is opened without a node', async () => {
    mountPage()
    await flushPromises()

    expect(replace).toHaveBeenCalledWith({ path: '/flowgraphs/1', query: {}})
    expect(getFlowSeries).not.toHaveBeenCalled()
    expect(getFlowSummary).not.toHaveBeenCalled()
  })

  it('stays without a node when no node has flows', async () => {
    getFlowExporters.mockResolvedValue(ok([]))
    const wrapper = mountPage()
    await flushPromises()

    expect(replace).not.toHaveBeenCalled()
    expect(nodeSelect(wrapper).props('modelValue')).toBeUndefined()
  })

  it('opens the selected node with the same view and all interfaces', async () => {
    setQuery({ ifIndex: '4', view: 'hosts' })
    const wrapper = mountPage('3')
    await flushPromises()

    nodeSelect(wrapper).vm.$emit('update:modelValue', 1)

    expect(push).toHaveBeenCalledWith({ path: '/flowgraphs/1', query: { view: 'hosts' }})
  })

  it('loads one time when the node and the interface filter change together', async () => {
    setQuery({ ifIndex: '4' })
    const wrapper = mountPage('3')
    await flushPromises()
    getFlowSeries.mockClear()
    getFlowSummary.mockClear()
    getFlowDscpValues.mockClear()

    setQuery({})
    await wrapper.setProps({ id: '1' })
    await flushPromises()

    expect(getFlowSeries).toHaveBeenCalledTimes(1)
    expect(getFlowDscpValues).toHaveBeenCalledTimes(1)
    expect(getFlowSummary).toHaveBeenCalledTimes(1)
    expect(getFlowSummary).toHaveBeenCalledWith(
      'applications',
      expect.objectContaining({ exporterNode: '1', ifIndex: undefined })
    )
  })

  it('loads one time when only the node changes', async () => {
    const wrapper = mountPage('3')
    await flushPromises()
    getFlowSummary.mockClear()

    await wrapper.setProps({ id: '1' })
    await flushPromises()

    expect(getFlowSummary).toHaveBeenCalledTimes(1)
    expect(getFlowSummary).toHaveBeenCalledWith('applications', expect.objectContaining({ exporterNode: '1' }))
  })

  it('does not navigate when the selected node is chosen again', async () => {
    const wrapper = mountPage('3')
    await flushPromises()

    nodeSelect(wrapper).vm.$emit('update:modelValue', 3)

    expect(push).not.toHaveBeenCalled()
  })

  it('keeps the node of the route in the selector when the list does not have it', async () => {
    lookupNodeById.mockResolvedValue(ok({ id: '9', label: 'no-flows' }))
    const wrapper = mountPage('9')
    await flushPromises()

    expect(nodeSelect(wrapper).props('options')[0]).toEqual({ label: 'no-flows', value: 9 })
  })

  it('tells two nodes with one label apart', async () => {
    getFlowExporters.mockResolvedValue(ok([{ id: 1, label: 'router' }, { id: 2, label: 'router' }]))
    const wrapper = mountPage('1')
    await flushPromises()

    expect(nodeSelect(wrapper).props('options').map((o: { label: string }) => o.label))
      .toEqual(['router (ID: 1)', 'router (ID: 2)'])
  })

  it('gives the failure of each request to the part that shows it', async () => {
    getFlowSeries.mockResolvedValue(failed('series failed'))
    getFlowSummary.mockResolvedValue(failed('summary failed'))
    const wrapper = mountPage('3')
    await flushPromises()

    expect(wrapper.findComponent(FlowSeriesChart).props('error')).toBe('series failed')
    expect(wrapper.findComponent(FlowSummaryTable).props('error')).toBe('summary failed')
    expect(wrapper.findComponent(FlowSummaryTable).props('table')).toBeNull()
  })

  it('makes the paths view from the summary, with the "Other" row asked for', async () => {
    setQuery({ view: 'paths' })
    const wrapper = mountPage('3')
    await flushPromises()

    expect(getFlowSeries).not.toHaveBeenCalled()
    expect(getFlowSummary).toHaveBeenCalledWith('conversations', expect.objectContaining({ includeOther: true }))
    expect(wrapper.findComponent(FlowSankeyChart).exists()).toBe(true)
    expect(wrapper.findComponent(FlowSeriesChart).exists()).toBe(false)
  })

  it('loads again on Refresh', async () => {
    const wrapper = mountPage('3')
    await flushPromises()
    getFlowSummary.mockClear()

    await wrapper.find('[data-test="flow-refresh"]').trigger('click')
    await flushPromises()

    expect(getFlowSummary).toHaveBeenCalledTimes(1)
  })
})
