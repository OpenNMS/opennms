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

  it('getResourcesForNode returns the node resource without keeping it', async () => {
    const store = useResourceStore()
    getResourceForNode.mockResolvedValueOnce({ id: 'node[1]', label: 'one' })

    expect(await store.getResourcesForNode('1')).toEqual({ id: 'node[1]', label: 'one' })
    expect(store.nodeResource).toEqual({})
  })

  it('getResourcesForNode returns null when the node can\'t be loaded', async () => {
    const store = useResourceStore()
    getResourceForNode.mockResolvedValueOnce(null)

    expect(await store.getResourcesForNode('2')).toBeNull()
  })

  it('setNodeResource keeps the node, and clears it for null', () => {
    const store = useResourceStore()

    store.setNodeResource({ id: 'node[1]', label: 'one' } as Resource)
    expect(store.nodeResource.id).toBe('node[1]')

    store.setNodeResource(null)
    expect(store.nodeResource).toEqual({})
  })
})
