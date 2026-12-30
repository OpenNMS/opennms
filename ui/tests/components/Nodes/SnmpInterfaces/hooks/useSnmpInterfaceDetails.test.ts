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

import { useSnmpInterfaceDetails } from '@/components/Nodes/SnmpInterfaces/hooks/useSnmpInterfaceDetails'
import { flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, ref } from 'vue'

vi.mock('@/services/index', () => ({
  default: { getNodeSnmpInterface: vi.fn() }
}))

import API from '@/services/index'

const getInterface = vi.mocked(API.getNodeSnmpInterface)

const found = (ifIndex: number) => ({ kind: 'found' as const, snmpInterface: { id: 1, ifIndex } as any })

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

const run = (nodeId: string | undefined, value: string) => {
  const id = ref(nodeId)
  const ifIndex = ref(value)
  const scope = effectScope()
  const result = scope.run(() => useSnmpInterfaceDetails(() => id.value, () => ifIndex.value))!

  return { id, ifIndex, result }
}

describe('useSnmpInterfaceDetails', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('waits for the node', async () => {
    const { result } = run(undefined, '11')
    await flushPromises()

    expect(getInterface).not.toHaveBeenCalled()
    expect(result.state.value).toBe('loading')
  })

  it('loads ifIndex 0 of the node', async () => {
    getInterface.mockResolvedValue(found(0))
    const { result } = run('5', '0')
    await flushPromises()

    expect(getInterface).toHaveBeenCalledWith('5', 0)
    expect(result.state.value).toBe('found')
    expect(result.snmpInterface.value?.ifIndex).toBe(0)
  })

  it('sends no request for an invalid ifIndex', async () => {
    const { result } = run('5', 'abc')
    await flushPromises()

    expect(getInterface).not.toHaveBeenCalled()
    expect(result.state.value).toBe('invalid')
  })

  it.each([
    [{ kind: 'notFound' }, 'notFound'],
    [{ kind: 'failed' }, 'error']
  ])('maps %o to %s', async (answer, state) => {
    getInterface.mockResolvedValue(answer as any)
    const { result } = run('5', '11')
    await flushPromises()

    expect(result.state.value).toBe(state)
    expect(result.snmpInterface.value).toBeUndefined()
  })

  it('clears the previous interface when the ifIndex changes', async () => {
    getInterface.mockResolvedValueOnce(found(1))
    getInterface.mockReturnValueOnce(new Promise(() => undefined))
    const { ifIndex, result } = run('5', '1')
    await flushPromises()

    ifIndex.value = '2'
    await flushPromises()

    expect(result.snmpInterface.value).toBeUndefined()
    expect(result.state.value).toBe('loading')
  })

  it('drops an answer for an interface the page has left', async () => {
    const first = deferred<ReturnType<typeof found>>()
    getInterface.mockReturnValueOnce(first.promise)
    getInterface.mockResolvedValueOnce(found(2))
    const { ifIndex, result } = run('5', '1')

    ifIndex.value = '2'
    await flushPromises()
    first.resolve(found(1))
    await flushPromises()

    expect(result.snmpInterface.value?.ifIndex).toBe(2)
  })

  it('drops an answer for a node the page has left', async () => {
    const first = deferred<ReturnType<typeof found>>()
    getInterface.mockReturnValueOnce(first.promise)
    getInterface.mockResolvedValueOnce({ kind: 'found', snmpInterface: { id: 2, ifIndex: 1 } as any })
    const { id, result } = run('5', '1')

    id.value = '6'
    await flushPromises()
    first.resolve(found(1))
    await flushPromises()

    expect(getInterface).toHaveBeenLastCalledWith('6', 1)
    expect(result.snmpInterface.value?.id).toBe(2)
  })

  it('stays invalid when an answer comes after the ifIndex became invalid', async () => {
    const first = deferred<ReturnType<typeof found>>()
    getInterface.mockReturnValueOnce(first.promise)
    const { ifIndex, result } = run('5', '1')

    ifIndex.value = 'abc'
    await flushPromises()
    first.resolve(found(1))
    await flushPromises()

    expect(result.state.value).toBe('invalid')
    expect(result.snmpInterface.value).toBeUndefined()
  })

  it('asks again on reload', async () => {
    getInterface.mockResolvedValueOnce({ kind: 'failed' })
    getInterface.mockResolvedValueOnce(found(11))
    const { result } = run('5', '11')
    await flushPromises()

    await result.reload()

    expect(getInterface).toHaveBeenCalledTimes(2)
    expect(result.state.value).toBe('found')
  })
})
