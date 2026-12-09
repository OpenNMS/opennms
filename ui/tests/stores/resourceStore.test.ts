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
import { useResourceStore } from '@/stores/resourceStore'
import { Resource } from '@/types'

const getResourceForNode = vi.fn()

vi.mock('@/services', () => ({
  default: {
    getResourceForNode: (...args: unknown[]) => getResourceForNode(...args)
  }
}))

describe('resourceStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('getResourcesForNode returns true and keeps the node resource when it loads', async () => {
    const store = useResourceStore()
    getResourceForNode.mockResolvedValueOnce({ id: 'node[1]', label: 'one' })

    expect(await store.getResourcesForNode('1')).toBe(true)
    expect(store.nodeResource.id).toBe('node[1]')
  })

  it('getResourcesForNode lets a newer call win over an older one that finishes later', async () => {
    const store = useResourceStore()
    let releaseFirst: (value: unknown) => void = () => {}
    getResourceForNode.mockImplementation((name: string) => name === '1'
      ? new Promise((resolve) => {
        releaseFirst = resolve
      })
      : Promise.resolve({ id: `node[${name}]`, label: name }))

    const first = store.getResourcesForNode('1')
    await store.getResourcesForNode('2')
    releaseFirst({ id: 'node[1]', label: '1' })
    await first

    expect(store.nodeResource.id).toBe('node[2]')
  })

  it('getResourcesForNode returns false and clears nodeResource when the node can\'t be loaded', async () => {
    const store = useResourceStore()
    store.nodeResource = { id: 'node[1]', label: 'one' } as Resource
    getResourceForNode.mockResolvedValueOnce(null)

    expect(await store.getResourcesForNode('2')).toBe(false)
    expect(store.nodeResource).toEqual({})
  })
})
