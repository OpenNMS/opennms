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

import { useNodeGraphResources } from '@/components/Nodes/hooks/useNodeGraphResources'
import API from '@/services'
import { NodeGraphResources } from '@/types'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { EffectScope, effectScope, ref } from 'vue'

vi.mock('@/services', () => ({
  default: { getGraphResourcesForNode: vi.fn() }
}))

const getResources = vi.mocked(API.getGraphResourcesForNode)

const tree = (nodeId: string) => ({ resource: { id: `node[${nodeId}]` }, prefabGraphs: [] }) as unknown as NodeGraphResources

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

describe('useNodeGraphResources', () => {
  let scope: EffectScope

  const run = (initial: string | undefined) => {
    const nodeId = ref(initial)
    const resources = scope.run(() => useNodeGraphResources(() => nodeId.value))!

    return { nodeId, resources }
  }

  beforeEach(() => {
    vi.resetAllMocks()
    scope = effectScope()
  })

  afterEach(() => {
    scope.stop()
  })

  it('fetches the resources of the node', async () => {
    getResources.mockResolvedValue(tree('5'))
    const { resources } = run('5')
    expect(resources.value).toBeUndefined()

    await flushPromises()

    expect(getResources).toHaveBeenCalledExactlyOnceWith('5')
    expect(resources.value).toEqual(tree('5'))
  })

  it('asks for nothing until there is a node', async () => {
    getResources.mockResolvedValue(tree('5'))
    const { nodeId, resources } = run(undefined)
    await flushPromises()
    expect(getResources).not.toHaveBeenCalled()
    expect(resources.value).toBeUndefined()

    nodeId.value = '5'
    await flushPromises()
    expect(resources.value).toEqual(tree('5'))
  })

  it('has no resources when the request fails', async () => {
    getResources.mockResolvedValue(null)
    const { resources } = run('5')
    await flushPromises()

    expect(getResources).toHaveBeenCalledTimes(1)
    expect(resources.value).toBeUndefined()
  })

  it('clears the resources as soon as the node changes', async () => {
    const next = deferred<NodeGraphResources | null>()
    getResources.mockResolvedValueOnce(tree('5')).mockReturnValueOnce(next.promise)
    const { nodeId, resources } = run('5')
    await flushPromises()

    nodeId.value = '6'
    expect(resources.value).toBeUndefined()
    await flushPromises()
    expect(resources.value).toBeUndefined()

    next.resolve(tree('6'))
    await flushPromises()
    expect(resources.value).toEqual(tree('6'))
  })

  it('drops an answer for a node it has left', async () => {
    const first = deferred<NodeGraphResources | null>()
    getResources.mockReturnValueOnce(first.promise).mockResolvedValueOnce(tree('6'))
    const { nodeId, resources } = run('5')
    nodeId.value = '6'
    await flushPromises()

    first.resolve(tree('5'))
    await flushPromises()

    expect(resources.value).toEqual(tree('6'))
  })
})
