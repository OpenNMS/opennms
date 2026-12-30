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
import { createTestingPinia, TestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import { defineComponent, h, PropType } from 'vue'
import { createMemoryHistory, createRouter, Router } from 'vue-router'
import Graphs from '@/components/Resources/Graphs.vue'
import { useGraphStore } from '@/stores/graphStore'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { PageCrumb } from '@/types'
import useSpinner from '@/composables/useSpinner'

const getResourceById = vi.fn()
const getGraphDefinitionsByResourceId = vi.fn()
const getDefinitionData = vi.fn()
const getGraphResourcesForNode = vi.fn()

vi.mock('@/services', () => ({
  default: {
    getResourceById: (...args: unknown[]) => getResourceById(...args),
    getGraphDefinitionsByResourceId: (...args: unknown[]) => getGraphDefinitionsByResourceId(...args),
    getDefinitionData: (...args: unknown[]) => getDefinitionData(...args),
    getGraphResourcesForNode: (...args: unknown[]) => getGraphResourcesForNode(...args)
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

const ORDERS: Record<string, number> = { icmp: 1, http: 2 }

/** What /graphs/fornode gives for node 1: RT1 and RT2 with their graphs. */
const NODE_TREE = {
  resource: {
    id: 'node[1]',
    label: 'node one',
    graphNames: [],
    children: { resource: [RT1, RT2].map(id => ({ id, label: LABELS[id], graphNames: NAMES[id] })) }
  },
  prefabGraphs: Object.entries(ORDERS).map(([name, order]) => ({ name, order }))
}

const graphsUrl = (...ids: string[]) => '/resource-graphs/graphs?' + ids.map(id => `resourceId=${encodeURIComponent(id)}`).join('&')

const makeRouter = () => createRouter({
  history: createMemoryHistory(),
  routes: [
    { path: '/resource-graphs', component: { render: () => null }},
    { path: '/resource-graphs/graphs', component: { render: () => null }}
  ]
})

const mountAt = async (url: string, options: { props?: Record<string, string>, pinia?: TestingPinia } = {}) => {
  const router: Router = makeRouter()
  await router.push(url)
  await router.isReady()
  const wrapper = mount(Graphs, {
    props: options.props,
    global: {
      plugins: [router, options.pinia ?? createTestingPinia({ stubActions: false }), PrimeVue],
      stubs: { GraphContainer: GraphContainerStub, TimeControls: true }
    }
  })
  await flushPromises()
  return { wrapper, router }
}

const containers = (wrapper: Awaited<ReturnType<typeof mountAt>>['wrapper']) =>
  wrapper.findAll('[data-test="container"]').map(c => c.text())

const breadcrumbTarget = (wrapper: Awaited<ReturnType<typeof mountAt>>['wrapper']) =>
  (wrapper.findComponent(PageHeader).props('crumbs') as PageCrumb[]).find(item => item.label === 'Resource Graphs')?.to

describe('Graphs.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getResourceById.mockImplementation((id: string) => Promise.resolve(id in LABELS ? { id, label: LABELS[id] } : null))
    getGraphDefinitionsByResourceId.mockImplementation((id: string) => Promise.resolve({ name: NAMES[id] ?? [] }))
    getDefinitionData.mockImplementation((name: string) => Promise.resolve({ name, order: ORDERS[name] }))
    getGraphResourcesForNode.mockImplementation((node: string) => Promise.resolve(node === '1' ? NODE_TREE : null))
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
    expect(empty.text()).toContain(`Could not load: ${MISSING}.`)
    expect(empty.get('[data-test="graphs-picker-link"]').attributes('href')).toBe('/resource-graphs?node=1')
    expect(containers(wrapper)).toEqual([])
  })

  it('shows a message when the reports filter leaves nothing', async () => {
    const { wrapper } = await mountAt(graphsUrl(RT2) + '&reports=http')

    expect(wrapper.get('[data-test="graphs-empty"]').text()).toContain('None of the requested graphs apply to these resources.')
    expect(wrapper.find('[data-test="graphs-missing"]').exists()).toBe(false)
  })

  it('says so when the resources have no graphs at all', async () => {
    getGraphDefinitionsByResourceId.mockResolvedValue({ name: [] })
    const { wrapper } = await mountAt(graphsUrl(RT1))

    expect(wrapper.get('[data-test="graphs-empty"]').text()).toContain('The requested resources have no graphs.')
  })

  it('sends you to the picker without a resourceId', async () => {
    const { router } = await mountAt('/resource-graphs/graphs')

    expect(router.currentRoute.value.fullPath).toBe('/resource-graphs')
    expect(getResourceById).not.toHaveBeenCalled()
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

  it('does not reload when only another query parameter changes', async () => {
    const { wrapper, router } = await mountAt(graphsUrl(RT1))

    await router.push(graphsUrl(RT1) + '&other=1')
    await flushPromises()

    expect(getResourceById).toHaveBeenCalledTimes(1)
    expect(containers(wrapper)).toEqual([`${RT1}|one|icmp,http`])
  })

  it('a search typed before a new load does not apply to it', async () => {
    vi.useFakeTimers()
    try {
      const { wrapper, router } = await mountAt(graphsUrl(RT1))
      wrapper.findComponent({ name: 'OnmsSearchInput' }).vm.$emit('update:modelValue', 'http')

      await router.push(graphsUrl(RT2))
      await flushPromises()
      await vi.advanceTimersByTimeAsync(1500)

      expect(containers(wrapper)).toEqual([`${RT2}|two|icmp`])
    } finally {
      vi.useRealTimers()
    }
  })

  it('a search typed during a load applies to its graphs, and leaves the spinner to the load', async () => {
    vi.useFakeTimers()
    try {
      let release: (value: unknown) => void = () => {}
      getResourceById.mockImplementation((id: string) => new Promise((resolve) => {
        release = () => resolve({ id, label: LABELS[id] })
      }))
      const { isActive } = useSpinner()
      const { wrapper } = await mountAt(graphsUrl(RT1))
      wrapper.findComponent({ name: 'OnmsSearchInput' }).vm.$emit('update:modelValue', 'http')

      await vi.advanceTimersByTimeAsync(1500)
      expect(isActive.value).toBe(true)

      release(undefined)
      await flushPromises()
      expect(containers(wrapper)).toEqual([`${RT1}|one|http`])
      expect(isActive.value).toBe(false)
    } finally {
      vi.useRealTimers()
    }
  })

  it('keeps the spinner on until the latest load finishes', async () => {
    let releaseFirst: (value: unknown) => void = () => {}
    let releaseSecond: (value: unknown) => void = () => {}
    getResourceById.mockImplementation((id: string) => new Promise((resolve) => {
      if (id === RT1) {
        releaseFirst = resolve
      } else {
        releaseSecond = resolve
      }
    }))
    const { isActive } = useSpinner()
    const { router } = await mountAt(graphsUrl(RT1))
    await router.push(graphsUrl(RT2))
    await flushPromises()

    releaseFirst({ id: RT1, label: 'one' })
    await flushPromises()
    expect(isActive.value).toBe(true)

    releaseSecond({ id: RT2, label: 'two' })
    await flushPromises()
    expect(isActive.value).toBe(false)
  })

  it('a load still pending when the view closes leaves the spinner to the next view', async () => {
    // Back to the picker and on to another graphs link: the spinner is one flag for the whole app.
    let releaseFirst: (value: unknown) => void = () => {}
    getResourceById.mockImplementation((id: string) => new Promise((resolve) => {
      if (id === RT1) {
        releaseFirst = resolve
      }
    }))
    const { isActive } = useSpinner()
    const first = await mountAt(graphsUrl(RT1))
    expect(isActive.value).toBe(true)

    first.wrapper.unmount()
    // Leaving releases the spinner this view turned on.
    expect(isActive.value).toBe(false)

    await mountAt(graphsUrl(RT2))
    expect(isActive.value).toBe(true)

    releaseFirst({ id: RT1, label: 'one' })
    await flushPromises()
    expect(isActive.value).toBe(true)
  })

  it('a search typed just before the view closes leaves the spinner to the next view', async () => {
    vi.useFakeTimers()
    try {
      const { isActive } = useSpinner()
      const first = await mountAt(graphsUrl(RT1))
      first.wrapper.findComponent({ name: 'OnmsSearchInput' }).vm.$emit('update:modelValue', 'http')
      first.wrapper.unmount()
      expect(isActive.value).toBe(false)

      getResourceById.mockImplementation(() => new Promise(() => {}))
      await mountAt(graphsUrl(RT2))
      expect(isActive.value).toBe(true)

      await vi.advanceTimersByTimeAsync(1000)
      expect(isActive.value).toBe(true)
    } finally {
      vi.useRealTimers()
    }
  })

  describe('node form', () => {
    it('shows every resource of the node from one request', async () => {
      const { wrapper } = await mountAt('/resource-graphs/graphs?node=1')

      expect(containers(wrapper)).toEqual([`${RT1}|one|icmp,http`, `${RT2}|two|icmp,http`])
      expect(getGraphResourcesForNode).toHaveBeenCalledWith('1')
      expect(getResourceById).not.toHaveBeenCalled()
      expect(getGraphDefinitionsByResourceId).not.toHaveBeenCalled()
      expect(breadcrumbTarget(wrapper)).toBe('/resource-graphs?node=1')
    })

    it('applies the reports filter', async () => {
      const { wrapper } = await mountAt('/resource-graphs/graphs?node=1&reports=http')

      expect(containers(wrapper)).toEqual([`${RT1}|one|http`])
    })

    it('gives way to resource ids given with it', async () => {
      const { wrapper } = await mountAt(`/resource-graphs/graphs?node=1&resourceId=${encodeURIComponent(FS1)}`)

      expect(containers(wrapper)).toEqual([`${FS1}|three|icmp`])
      expect(getGraphResourcesForNode).not.toHaveBeenCalled()
      expect(breadcrumbTarget(wrapper)).toBe('/resource-graphs?node=FS:FID')
    })

    it('says so when the node has nothing to graph', async () => {
      getGraphResourcesForNode.mockResolvedValue({ ...NODE_TREE, resource: { ...NODE_TREE.resource, children: { resource: [] }}})
      const { wrapper } = await mountAt('/resource-graphs/graphs?node=1')

      expect(wrapper.get('[data-test="graphs-empty"]').text()).toContain('This node has no resources to graph.')
    })

    it('says the requested graphs do not apply when the reports filter leaves nothing', async () => {
      const { wrapper } = await mountAt('/resource-graphs/graphs?node=1&reports=snmp')

      expect(wrapper.get('[data-test="graphs-empty"]').text()).toContain('None of the requested graphs apply to these resources.')
    })

    it('says the graphs could not be loaded when the answer is not what it should be', async () => {
      // A 200 without the node's resource: the loader throws rather than returning a failure.
      const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})
      getGraphResourcesForNode.mockResolvedValue({ prefabGraphs: [] } as any)
      const { wrapper } = await mountAt('/resource-graphs/graphs?node=1')

      const empty = wrapper.get('[data-test="graphs-empty"]')
      expect(empty.text()).toContain('The graphs could not be loaded.')
      expect(empty.get('[data-test="graphs-picker-link"]').attributes('href')).toBe('/resource-graphs?node=1')
      expect(consoleError).toHaveBeenCalled()
    })

    it('says so when the node cannot be loaded, linking to the picker at it', async () => {
      const { wrapper } = await mountAt('/resource-graphs/graphs?node=99')

      const empty = wrapper.get('[data-test="graphs-empty"]')
      expect(empty.text()).toContain('Could not load the resources of node 99.')
      expect(empty.get('[data-test="graphs-picker-link"]').attributes('href')).toBe('/resource-graphs?node=99')
    })
  })

  it('shows the Resource Graphs > Graphs trail and a Graphs title', async () => {
    const { wrapper } = await mountAt(graphsUrl(RT1, RT2))
    const header = wrapper.findComponent(PageHeader)
    expect(header.props('crumbs')).toEqual([
      { label: 'Resource Graphs', to: '/resource-graphs?node=1' },
      { label: 'Graphs' }
    ])
    expect(header.props('back')).toBeUndefined()
    expect(wrapper.get('[data-test=page-title]').text()).toBe('Graphs')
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

  it('single-graph route asks for the graph definition afresh, as the other graph views do', async () => {
    const pinia = createTestingPinia({ stubActions: false })
    const graphStore = useGraphStore(pinia)
    await graphStore.getDefinitionData('icmp')
    expect(getDefinitionData).toHaveBeenCalledTimes(1)

    await mountAt('/resource-graphs/graphs', {
      pinia,
      props: { label: 'one', singleGraphDefinition: 'icmp', singleGraphResourceId: RT1 }
    })
    await graphStore.getDefinitionData('icmp')

    expect(getDefinitionData).toHaveBeenCalledTimes(2)
  })
})
