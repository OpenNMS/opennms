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
import { useGraphStore } from '@/stores/graphStore'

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

/** Resources by id; an id not listed resolves to null. */
const resources = (labels: Record<string, string>) => {
  getResourceById.mockImplementation((id: string) => Promise.resolve(id in labels ? { id, label: labels[id] } : null))
}

/** Prefab graph orders by node criteria. */
const prefabs = (orders: Record<string, Record<string, number>>) => {
  getPreFabGraphs.mockImplementation((node: string) =>
    Promise.resolve(Object.entries(orders[node] ?? {}).map(([name, order]) => ({ name, order }))))
}

/** Graph names by resource id. */
const graphNames = (names: Record<string, string[]>) => {
  getGraphDefinitionsByResourceId.mockImplementation((id: string) => Promise.resolve({ name: names[id] ?? [] }))
}

describe('graphStore', () => {
  let store: ReturnType<typeof useGraphStore>

  beforeEach(() => {
    setActivePinia(createPinia())
    store = useGraphStore()
    vi.clearAllMocks()
  })

  describe('loadGraphsForResourceIds', () => {
    it('loads labels and sorted definitions for each id', async () => {
      resources({ [RT1]: 'one', [RT2]: 'two' })
      prefabs({ 1: { icmp: 1, http: 2 }})
      graphNames({ [RT1]: ['http', 'icmp'], [RT2]: ['http', 'icmp'] })

      const result = await store.loadGraphsForResourceIds([RT1, RT2], null)

      expect(result).toEqual({ success: true, message: '', payload: { missing: [] }})
      expect(store.definitions).toEqual([
        { id: RT1, label: 'one', definitions: ['icmp', 'http'] },
        { id: RT2, label: 'two', definitions: ['icmp', 'http'] }
      ])
      expect(store.definitionsList).toEqual(['icmp', 'http'])
      expect(getPreFabGraphs).toHaveBeenCalledTimes(1)
      expect(getPreFabGraphs).toHaveBeenCalledWith('1')
    })

    it('merges prefab order across nodes', async () => {
      resources({ [RT1]: 'one', [FS1]: 'three' })
      prefabs({ 1: { icmp: 1, http: 3 }, 'FS:FID': { dns: 2 }})
      graphNames({ [RT1]: ['http', 'icmp'], [FS1]: ['http', 'dns', 'icmp'] })

      await store.loadGraphsForResourceIds([RT1, FS1], null)

      expect(getPreFabGraphs).toHaveBeenCalledWith('1')
      expect(getPreFabGraphs).toHaveBeenCalledWith('FS:FID')
      expect(store.definitions.map(d => d.definitions)).toEqual([
        ['icmp', 'http'],
        ['icmp', 'dns', 'http']
      ])
    })

    it('reports missing ids and keeps the rest', async () => {
      resources({ [RT1]: 'one' })
      prefabs({ 1: { icmp: 1 }})
      graphNames({ [RT1]: ['icmp'] })

      const result = await store.loadGraphsForResourceIds([MISSING, RT1], null)

      expect(result.success).toBe(true)
      expect(result.payload?.missing).toEqual([MISSING])
      expect(store.definitions.map(d => d.id)).toEqual([RT1])
    })

    it('fails when no id resolves', async () => {
      resources({})

      const result = await store.loadGraphsForResourceIds([MISSING], null)

      expect(result.success).toBe(false)
      expect(result.message).toBe('None of the requested resources could be loaded.')
      expect(result.payload?.missing).toEqual([MISSING])
      expect(store.definitions).toEqual([])
    })

    it('filters to reports and drops resources left without graphs', async () => {
      resources({ [RT1]: 'one', [RT2]: 'two' })
      prefabs({ 1: { icmp: 1, http: 2 }})
      graphNames({ [RT1]: ['http', 'icmp'], [RT2]: ['http'] })

      const result = await store.loadGraphsForResourceIds([RT1, RT2], ['icmp'])

      expect(result.success).toBe(true)
      expect(store.definitions).toEqual([{ id: RT1, label: 'one', definitions: ['icmp'] }])
      expect(store.definitionsList).toEqual(['icmp'])
    })

    it('clears the previous load first', async () => {
      store.definitions = [{ id: RT1, label: 'one', definitions: ['icmp'] }]
      store.definitionsList = ['icmp']
      resources({})

      await store.loadGraphsForResourceIds([MISSING], null)

      expect(store.definitions).toEqual([])
      expect(store.definitionsList).toEqual([])
    })
  })

  it('a load that finishes after a newer one does not overwrite it', async () => {
    let releaseFirst: (value: unknown) => void = () => {}
    getResourceById.mockImplementation((id: string) => id === RT1
      ? new Promise((resolve) => {
        releaseFirst = resolve
      })
      : Promise.resolve({ id, label: 'two' }))
    prefabs({ 1: { icmp: 1 }})
    graphNames({ [RT1]: ['icmp'], [RT2]: ['icmp'] })

    const first = store.loadGraphsForResourceIds([RT1], null)
    await store.loadGraphsForResourceIds([RT2], null)
    releaseFirst({ id: RT1, label: 'one' })
    await first

    expect(store.definitions.map(d => d.id)).toEqual([RT2])
  })

  it('clearDefinitions empties both lists', () => {
    store.definitions = [{ id: RT1, label: 'one', definitions: ['icmp'] }]
    store.definitionsList = ['icmp']

    store.clearDefinitions()

    expect(store.definitions).toEqual([])
    expect(store.definitionsList).toEqual([])
  })
})
