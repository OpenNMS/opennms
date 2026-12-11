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

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import { defineComponent, h, PropType } from 'vue'
import { createMemoryHistory, createRouter, Router } from 'vue-router'
import Graphs from '@/components/Resources/Graphs.vue'
import BreadCrumbs from '@/components/Layout/BreadCrumbs.vue'
import { BreadCrumb } from '@/types'

const getResourceById = vi.fn()
const getPreFabGraphs = vi.fn()
const getGraphDefinitionsByResourceId = vi.fn()

vi.mock('@/services', () => ({
  default: {
    getResourceById: (...args: unknown[]) => getResourceById(...args),
    getPreFabGraphs: (...args: unknown[]) => getPreFabGraphs(...args),
    getGraphDefinitionsByResourceId: (...args: unknown[]) => getGraphDefinitionsByResourceId(...args)
  }
}))

const RT1 = 'node[1].responseTime[10.0.0.1]'
const RT2 = 'node[1].responseTime[10.0.0.2]'
const FS1 = 'nodeSource[FS:FID].responseTime[10.0.0.3]'
const MISSING = 'node[1].responseTime[10.0.0.9]'

const LABELS: Record<string, string> = { [RT1]: 'one', [RT2]: 'two', [FS1]: 'three' }
const NAMES: Record<string, string[]> = { [RT1]: ['http', 'icmp'], [RT2]: ['icmp'], [FS1]: ['icmp'] }

/** Renders what Graphs.vue hands each container: the resource and the graphs to show. */
const GraphContainerStub = defineComponent({
  name: 'GraphContainer',
  props: {
    resource: { type: Object as PropType<{ id: string, label: string }>, required: true },
    time: { type: Object, required: true },
    definitionsToDisplay: { type: Array as PropType<string[]>, required: true },
    isSingleGraph: { type: Boolean, default: false }
  },
  emits: ['addGraphDefinition'],
  setup: props => () => h('div', { 'data-test': 'container' },
    `${props.resource.id}|${props.resource.label}|${props.definitionsToDisplay.join(',')}`)
})

const graphsUrl = (...ids: string[]) => '/resource-graphs/graphs?' + ids.map(id => `resourceId=${encodeURIComponent(id)}`).join('&')

const makeRouter = () => createRouter({
  history: createMemoryHistory(),
  routes: [
    { path: '/resource-graphs', component: { render: () => null }},
    { path: '/resource-graphs/graphs', component: { render: () => null }}
  ]
})

const mountAt = async (url: string, options: { props?: Record<string, string>, initialState?: Record<string, unknown> } = {}) => {
  const router: Router = makeRouter()
  await router.push(url)
  await router.isReady()
  const wrapper = mount(Graphs, {
    props: options.props,
    global: {
      plugins: [router, createTestingPinia({ stubActions: false, initialState: options.initialState }), PrimeVue],
      stubs: { GraphContainer: GraphContainerStub, TimeControls: true }
    }
  })
  await flushPromises()
  return { wrapper, router }
}

const containers = (wrapper: Awaited<ReturnType<typeof mountAt>>['wrapper']) =>
  wrapper.findAll('[data-test="container"]').map(c => c.text())

const breadcrumbTarget = (wrapper: Awaited<ReturnType<typeof mountAt>>['wrapper']) =>
  (wrapper.findComponent(BreadCrumbs).props('items') as BreadCrumb[]).find(item => item.label === 'Resource Graphs')?.to

describe('Graphs.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getResourceById.mockImplementation((id: string) => Promise.resolve(id in LABELS ? { id, label: LABELS[id] } : null))
    getPreFabGraphs.mockResolvedValue([{ name: 'icmp', order: 1 }, { name: 'http', order: 2 }])
    getGraphDefinitionsByResourceId.mockImplementation((id: string) => Promise.resolve({ name: NAMES[id] ?? [] }))
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('loads the resources named in the query', async () => {
    const { wrapper } = await mountAt(graphsUrl(RT1, RT2))

    expect(containers(wrapper)).toEqual([`${RT1}|one|icmp,http`, `${RT2}|two|icmp,http`])
    expect(wrapper.find('[data-test="graphs-missing"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="graphs-empty"]').exists()).toBe(false)
  })

  it('applies the reports filter', async () => {
    const { wrapper } = await mountAt(graphsUrl(RT1) + '&reports=http')

    expect(containers(wrapper)).toEqual([`${RT1}|one|http`])
  })

  it('shows the missing ids next to the graphs it could load', async () => {
    const { wrapper } = await mountAt(graphsUrl(MISSING, RT1))

    expect(wrapper.get('[data-test="graphs-missing"]').text()).toContain(MISSING)
    expect(containers(wrapper)).toEqual([`${RT1}|one|icmp,http`])
  })

  it('shows a message and a picker link when nothing could be loaded', async () => {
    const { wrapper } = await mountAt(graphsUrl(MISSING))

    const empty = wrapper.get('[data-test="graphs-empty"]')
    expect(empty.text()).toContain('None of the requested resources could be loaded.')
    expect(empty.text()).toContain(MISSING)
    expect(empty.get('[data-test="graphs-picker-link"]').attributes('href')).toBe('/resource-graphs?node=1')
    expect(containers(wrapper)).toEqual([])
  })

  it('shows a message when the reports filter leaves nothing', async () => {
    const { wrapper } = await mountAt(graphsUrl(RT2) + '&reports=http')

    expect(wrapper.get('[data-test="graphs-empty"]').text()).toContain('None of the requested graphs apply to these resources.')
    expect(wrapper.find('[data-test="graphs-missing"]').exists()).toBe(false)
  })

  it('sends you to the picker without a resourceId', async () => {
    const { router } = await mountAt('/resource-graphs/graphs')

    expect(router.currentRoute.value.fullPath).toBe('/resource-graphs')
    expect(getResourceById).not.toHaveBeenCalled()
  })

  it('does not show the previous selection\'s graphs', async () => {
    getResourceById.mockReturnValue(new Promise(() => {}))
    const { wrapper } = await mountAt(graphsUrl(RT1), {
      initialState: {
        graphStore: {
          definitions: [{ id: 'node[7].old[x]', label: 'old', definitions: ['oldGraph'] }],
          definitionsList: ['oldGraph']
        }
      }
    })

    expect(containers(wrapper)).toEqual([])
    expect(wrapper.text()).not.toContain('oldGraph')
  })

  it('reloads when the query changes', async () => {
    const { wrapper, router } = await mountAt(graphsUrl(RT1))

    await router.push(graphsUrl(RT2))
    await flushPromises()

    expect(containers(wrapper)).toEqual([`${RT2}|two|icmp`])
  })

  it('discards a load that finishes after a newer one', async () => {
    let releaseFirst: (value: unknown) => void = () => {}
    getResourceById.mockImplementation((id: string) => id === RT1
      ? new Promise((resolve) => {
        releaseFirst = resolve
      })
      : Promise.resolve({ id, label: LABELS[id] }))
    const { wrapper, router } = await mountAt(graphsUrl(RT1))

    await router.push(graphsUrl(RT2))
    await flushPromises()
    releaseFirst({ id: RT1, label: 'one' })
    await flushPromises()

    expect(containers(wrapper)).toEqual([`${RT2}|two|icmp`])
  })

  it('breadcrumb goes to the picker at the node when all resources share one', async () => {
    const { wrapper, router } = await mountAt(graphsUrl(RT1, RT2))
    expect(breadcrumbTarget(wrapper)).toBe('/resource-graphs?node=1')

    await router.push(graphsUrl(RT1, FS1))
    await flushPromises()
    expect(breadcrumbTarget(wrapper)).toBe('/resource-graphs')
  })

  it('leaving for the picker keeps the picker\'s query', async () => {
    const { router } = await mountAt(graphsUrl(RT1))

    await router.push('/resource-graphs?node=1')
    await flushPromises()

    expect(router.currentRoute.value.fullPath).toBe('/resource-graphs?node=1')
  })

  it('single-graph route still renders from props and does not load', async () => {
    const { wrapper } = await mountAt('/resource-graphs/graphs', {
      props: { label: 'one', singleGraphDefinition: 'icmp', singleGraphResourceId: RT1 }
    })

    expect(getResourceById).not.toHaveBeenCalled()
    expect(containers(wrapper)).toEqual([`${RT1}|one|icmp`])
  })
})
