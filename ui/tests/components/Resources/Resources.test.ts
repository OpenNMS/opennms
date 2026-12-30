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
import { createMemoryHistory, createRouter } from 'vue-router'
import Resources from '@/components/Resources/Resources.vue'

const getResources = vi.fn()
const getResourceForNode = vi.fn()

vi.mock('@/services', () => ({
  default: {
    getResources: (...args: unknown[]) => getResources(...args),
    getResourceForNode: (...args: unknown[]) => getResourceForNode(...args)
  }
}))

const NODES: Record<string, string> = { 'FS:FID': 'web01', 2: 'db01' }
const LIST = Object.entries(NODES).map(([name, label]) => ({ id: `node[${name}]`, label, name }))
const nodeResource = (name: string) => Promise.resolve(name in NODES ? { id: `node[${name}]`, label: NODES[name], children: { resource: [] }} : null)
const clickNode = async (wrapper: Awaited<ReturnType<typeof mountAt>>['wrapper'], label: string) => {
  await wrapper.findAll('.list-item').find(item => item.text() === label)!.trigger('click')
  await flushPromises()
}

const mountAt = async (url: string, pinia = createTestingPinia({ stubActions: false })) => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/resource-graphs', component: { render: () => null }},
      { path: '/resource-graphs/graphs', component: { render: () => null }}
    ]
  })
  await router.push(url)
  await router.isReady()
  const wrapper = mount(Resources, {
    global: { plugins: [router, pinia, PrimeVue] }
  })
  await flushPromises()
  return { wrapper, router, pinia }
}

describe('Resources.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    getResources.mockResolvedValue({ resource: LIST, count: LIST.length, offset: 0, totalCount: LIST.length })
    getResourceForNode.mockImplementation(nodeResource)
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('selects the node in ?node on entry', async () => {
    const { wrapper } = await mountAt('/resource-graphs?node=FS%3AFID')

    expect(getResourceForNode).toHaveBeenCalledWith('FS:FID')
    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('web01')
  })

  it('shows node-not-found for an unknown node', async () => {
    const { wrapper } = await mountAt('/resource-graphs?node=99')

    expect(wrapper.get('[data-test="node-not-found"]').text()).toBe('Could not load the resources of node 99.')
    expect(wrapper.find('[data-test="node-resource-heading"]').exists()).toBe(false)
  })

  it('reloads when ?node changes', async () => {
    const { wrapper, router } = await mountAt('/resource-graphs?node=99')

    await router.replace('/resource-graphs?node=2')
    await flushPromises()

    expect(wrapper.find('[data-test="node-not-found"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('db01')
  })

  it('shows no node without ?node', async () => {
    const { wrapper, router } = await mountAt('/resource-graphs?node=2')

    await router.replace('/resource-graphs')
    await flushPromises()

    expect(wrapper.find('[data-test="node-resource-heading"]').exists()).toBe(false)
  })

  it('clicking a node puts it in the URL', async () => {
    const { wrapper, router } = await mountAt('/resource-graphs')

    await clickNode(wrapper, 'db01')

    expect(router.currentRoute.value.fullPath).toBe('/resource-graphs?node=2')
    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('db01')
  })

  it('clicking the selected node again loads it again, so a failed load can be retried', async () => {
    getResourceForNode.mockResolvedValueOnce(null)
    const { wrapper } = await mountAt('/resource-graphs?node=2')
    expect(wrapper.find('[data-test="node-not-found"]').exists()).toBe(true)

    await clickNode(wrapper, 'db01')

    expect(getResourceForNode).toHaveBeenCalledTimes(2)
    expect(wrapper.find('[data-test="node-not-found"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('db01')
  })

  it('shows no node while another loads, so its buttons cannot graph the wrong node', async () => {
    const { wrapper, router } = await mountAt('/resource-graphs?node=2')
    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('db01')
    getResourceForNode.mockImplementationOnce(() => new Promise(() => {}))

    await router.replace('/resource-graphs?node=FS%3AFID')
    await flushPromises()

    expect(wrapper.find('[data-test="node-resource-heading"]').exists()).toBe(false)
  })

  it('a node still loading when the picker closes does not replace the node a new picker shows', async () => {
    // Off to the graphs view and back: the store outlives the picker, and each picker counts its own loads.
    let releaseFirst!: (value: unknown) => void
    getResourceForNode.mockImplementationOnce(() => new Promise((resolve) => {
      releaseFirst = resolve
    }))
    const first = await mountAt('/resource-graphs?node=FS%3AFID')
    first.wrapper.unmount()

    const { wrapper } = await mountAt('/resource-graphs?node=2', first.pinia)
    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('db01')

    releaseFirst(await nodeResource('FS:FID'))
    await flushPromises()

    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('db01')
  })

  it('a node that finishes loading after a newer one does not replace it', async () => {
    let releaseFirst: (value: unknown) => void = () => {}
    getResourceForNode.mockImplementation((name: string) => name === 'FS:FID'
      ? new Promise((resolve) => {
        releaseFirst = resolve
      })
      : nodeResource(name))
    const { wrapper, router } = await mountAt('/resource-graphs?node=FS%3AFID')

    await router.replace('/resource-graphs?node=2')
    await flushPromises()
    releaseFirst({ id: 'node[FS:FID]', label: 'web01', children: { resource: [] }})
    await flushPromises()

    expect(wrapper.get('[data-test="node-resource-heading"]').text()).toBe('db01')
  })
})
