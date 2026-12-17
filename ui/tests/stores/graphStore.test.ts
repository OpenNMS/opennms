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

import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { useGraphStore } from '@/stores/graphStore'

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
const MISSING = 'node[1].responseTime[10.0.0.9]'

/** Resources by id; an id not listed resolves to null. */
const resources = (labels: Record<string, string>) => {
  getResourceById.mockImplementation((id: string) => Promise.resolve(id in labels ? { id, label: labels[id] } : null))
}

/** Graph names by resource id. */
const graphNames = (names: Record<string, string[]>) => {
  getGraphDefinitionsByResourceId.mockImplementation((id: string) => Promise.resolve({ name: names[id] ?? [] }))
}

/** Prefab graph orders by name; a name not listed has no definition. */
const prefabOrders = (orders: Record<string, number>) => {
  getDefinitionData.mockImplementation((name: string) => Promise.resolve(name in orders ? { name, order: orders[name] } : null))
}

/** What /graphs/fornode gives for a node: its children with their graph names, and the prefabs. */
const nodeTree = (children: { id: string, label: string, graphNames: string[] }[], orders: Record<string, number>) => ({
  resource: { id: 'node[1]', label: 'node one', graphNames: [], children: { resource: children }},
  prefabGraphs: Object.entries(orders).map(([name, order]) => ({ name, order }))
})

describe('graphStore', () => {
  let store: ReturnType<typeof useGraphStore>

  beforeEach(() => {
    setActivePinia(createPinia())
    store = useGraphStore()
    vi.clearAllMocks()
  })

  describe('loadGraphsForResourceIds', () => {
    it('loads labels and graph names, sorted by each graph\'s prefab order', async () => {
      resources({ [RT1]: 'one', [RT2]: 'two' })
      graphNames({ [RT1]: ['http', 'icmp'], [RT2]: ['http', 'icmp'] })
      prefabOrders({ icmp: 1, http: 2 })

      const result = await store.loadGraphsForResourceIds([RT1, RT2], null)

      expect(result).toEqual({
        success: true,
        message: '',
        payload: {
          definitions: [
            { id: RT1, label: 'one', definitions: ['icmp', 'http'] },
            { id: RT2, label: 'two', definitions: ['icmp', 'http'] }
          ],
          missing: []
        }
      })
      expect(getDefinitionData).toHaveBeenCalledTimes(2)
      expect(getGraphResourcesForNode).not.toHaveBeenCalled()
    })

    it('asks for every resource and its graph names at once', async () => {
      getResourceById.mockReturnValue(new Promise(() => {}))
      graphNames({})

      store.loadGraphsForResourceIds([RT1, RT2], null)
      await flushPromises()

      expect(getResourceById).toHaveBeenCalledTimes(2)
      expect(getGraphDefinitionsByResourceId).toHaveBeenCalledTimes(2)
    })

    it('reports missing ids and keeps the rest', async () => {
      resources({ [RT1]: 'one' })
      graphNames({ [RT1]: ['icmp'] })
      prefabOrders({ icmp: 1 })

      const result = await store.loadGraphsForResourceIds([MISSING, RT1], null)

      expect(result.success).toBe(true)
      expect(result.payload).toEqual({ definitions: [{ id: RT1, label: 'one', definitions: ['icmp'] }], missing: [MISSING] })
    })

    it('fails when no id resolves', async () => {
      resources({})
      graphNames({})

      const result = await store.loadGraphsForResourceIds([MISSING], null)

      expect(result).toEqual({
        success: false,
        message: 'None of the requested resources could be loaded.',
        payload: { definitions: [], missing: [MISSING] }
      })
    })

    it('filters to reports and drops resources left without graphs', async () => {
      resources({ [RT1]: 'one', [RT2]: 'two' })
      graphNames({ [RT1]: ['http', 'icmp'], [RT2]: ['http'] })
      prefabOrders({ icmp: 1, http: 2 })

      const result = await store.loadGraphsForResourceIds([RT1, RT2], ['icmp'])

      expect(result.payload?.definitions).toEqual([{ id: RT1, label: 'one', definitions: ['icmp'] }])
    })

    it('asks only for the definitions of the reports to show', async () => {
      resources({ [RT1]: 'one' })
      graphNames({ [RT1]: ['http', 'icmp'] })
      prefabOrders({ icmp: 1, http: 2 })

      await store.loadGraphsForResourceIds([RT1], ['icmp'])

      expect(getDefinitionData).toHaveBeenCalledTimes(1)
      expect(getDefinitionData).toHaveBeenCalledWith('icmp')
    })

    it('asks for each resource without its children', async () => {
      resources({ [RT1]: 'one' })
      graphNames({})

      await store.loadGraphsForResourceIds([RT1], null)

      expect(getResourceById).toHaveBeenCalledWith(RT1, 0)
    })
  })

  describe('loadGraphsForNode', () => {
    it('loads the node\'s children and their graphs from one request', async () => {
      getGraphResourcesForNode.mockResolvedValue(nodeTree([
        { id: RT1, label: 'one', graphNames: ['http', 'icmp'] },
        { id: RT2, label: 'two', graphNames: ['icmp'] }
      ], { icmp: 1, http: 2 }))

      const result = await store.loadGraphsForNode('FS:FID', null)

      expect(getGraphResourcesForNode).toHaveBeenCalledWith('FS:FID')
      expect(result).toEqual({
        success: true,
        message: '',
        payload: {
          definitions: [
            { id: RT1, label: 'one', definitions: ['icmp', 'http'] },
            { id: RT2, label: 'two', definitions: ['icmp'] }
          ],
          missing: []
        }
      })
      expect(getResourceById).not.toHaveBeenCalled()
      expect(getGraphDefinitionsByResourceId).not.toHaveBeenCalled()
      expect(getDefinitionData).not.toHaveBeenCalled()
    })

    it('keeps the prefab definitions it loaded, so the graphs do not ask again', async () => {
      getGraphResourcesForNode.mockResolvedValue(nodeTree([{ id: RT1, label: 'one', graphNames: ['icmp'] }], { icmp: 1 }))

      await store.loadGraphsForNode('1', null)

      expect(await store.getDefinitionData('icmp')).toEqual({ name: 'icmp', order: 1 })
      expect(getDefinitionData).not.toHaveBeenCalled()
    })

    it('a node load that finishes after a newer one leaves the newer definitions', async () => {
      let releaseOlder!: (value: unknown) => void
      getGraphResourcesForNode
        .mockImplementationOnce(() => new Promise((resolve) => {
          releaseOlder = resolve
        }))
        .mockResolvedValueOnce(nodeTree([{ id: RT1, label: 'one', graphNames: ['icmp'] }], { icmp: 2 }))

      const older = store.loadGraphsForNode('1', null)
      await store.loadGraphsForNode('1', null)
      releaseOlder(nodeTree([{ id: RT1, label: 'one', graphNames: ['icmp'] }], { icmp: 1 }))
      await older

      expect(await store.getDefinitionData('icmp')).toEqual({ name: 'icmp', order: 2 })
    })

    it('a node load still pending when told to forget leaves the cache empty', async () => {
      let release!: (value: unknown) => void
      getGraphResourcesForNode.mockImplementationOnce(() => new Promise((resolve) => {
        release = resolve
      }))
      prefabOrders({ icmp: 3 })

      const pending = store.loadGraphsForNode('1', null)
      store.forgetDefinitions()
      release(nodeTree([{ id: RT1, label: 'one', graphNames: ['icmp'] }], { icmp: 1 }))
      await pending

      expect(await store.getDefinitionData('icmp')).toEqual({ name: 'icmp', order: 3 })
      expect(getDefinitionData).toHaveBeenCalledWith('icmp')
    })

    it('filters to reports and drops resources left without graphs', async () => {
      getGraphResourcesForNode.mockResolvedValue(nodeTree([
        { id: RT1, label: 'one', graphNames: ['http', 'icmp'] },
        { id: RT2, label: 'two', graphNames: ['http'] }
      ], { icmp: 1, http: 2 }))

      const result = await store.loadGraphsForNode('1', ['icmp'])

      expect(result.payload?.definitions).toEqual([{ id: RT1, label: 'one', definitions: ['icmp'] }])
    })

    it('succeeds with nothing to show for a node without resources', async () => {
      getGraphResourcesForNode.mockResolvedValue({ resource: { id: 'node[1]', graphNames: [] }, prefabGraphs: [] })

      const result = await store.loadGraphsForNode('1', null)

      expect(result).toEqual({ success: true, message: '', payload: { definitions: [], missing: [] }})
    })

    it('fails when the node cannot be loaded', async () => {
      getGraphResourcesForNode.mockResolvedValue(null)

      const result = await store.loadGraphsForNode('99', null)

      expect(result).toEqual({
        success: false,
        message: 'Could not load the resources of node 99.',
        payload: { definitions: [], missing: [] }
      })
    })
  })

  describe('getDefinitionData', () => {
    it('asks for each graph once, however many ask for it', async () => {
      prefabOrders({ icmp: 1 })

      const [first, second] = await Promise.all([store.getDefinitionData('icmp'), store.getDefinitionData('icmp')])
      const third = await store.getDefinitionData('icmp')

      expect(first).toEqual({ name: 'icmp', order: 1 })
      expect(second).toEqual(first)
      expect(third).toEqual(first)
      expect(getDefinitionData).toHaveBeenCalledTimes(1)
    })

    it('asks again after a failure', async () => {
      getDefinitionData.mockResolvedValueOnce(null).mockResolvedValueOnce({ name: 'icmp', order: 1 })

      expect(await store.getDefinitionData('icmp')).toBeNull()
      expect(await store.getDefinitionData('icmp')).toEqual({ name: 'icmp', order: 1 })
      expect(getDefinitionData).toHaveBeenCalledTimes(2)
    })

    it('asks again once told to forget, as a new page view does', async () => {
      prefabOrders({ icmp: 1 })
      await store.getDefinitionData('icmp')

      store.forgetDefinitions()
      await store.getDefinitionData('icmp')

      expect(getDefinitionData).toHaveBeenCalledTimes(2)
    })

    it('asks again after a new load, which may follow a change to the graph definitions', async () => {
      prefabOrders({ icmp: 1 })
      await store.getDefinitionData('icmp')
      resources({})
      graphNames({})

      await store.loadGraphsForResourceIds([MISSING], null)
      await store.getDefinitionData('icmp')

      expect(getDefinitionData).toHaveBeenCalledTimes(2)
    })
  })
})
