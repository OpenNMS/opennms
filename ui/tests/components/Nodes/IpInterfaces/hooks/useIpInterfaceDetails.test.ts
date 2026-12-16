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

import { useIpInterfaceDetails } from '@/components/Nodes/IpInterfaces/hooks/useIpInterfaceDetails'
import { flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, ref } from 'vue'

vi.mock('@/services/index', () => ({
  default: { getNodeIpInterface: vi.fn() }
}))

import API from '@/services/index'

const getInterface = vi.mocked(API.getNodeIpInterface)

const found = (ipAddress: string) => ({ kind: 'found' as const, ipInterface: { id: '1', ipAddress } as any })

const deferred = <T>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

const run = (nodeId: string | undefined, ip: string) => {
  const id = ref(nodeId)
  const address = ref(ip)
  const scope = effectScope()
  const result = scope.run(() => useIpInterfaceDetails(() => id.value, () => address.value))!

  return { id, address, result, scope }
}

describe('useIpInterfaceDetails', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('waits for the node', async () => {
    const { result } = run(undefined, '10.0.0.1')
    await flushPromises()

    expect(getInterface).not.toHaveBeenCalled()
    expect(result.state.value).toBe('loading')
  })

  it('loads the interface for the node and address', async () => {
    getInterface.mockResolvedValue(found('fe80::1%5'))
    const { result } = run('5', 'fe80::1%5')
    await flushPromises()

    expect(getInterface).toHaveBeenCalledWith('5', 'fe80::1%5')
    expect(result.state.value).toBe('found')
    expect(result.ipInterface.value?.ipAddress).toBe('fe80::1%5')
  })

  it.each([
    [{ kind: 'invalid' }, 'invalid'],
    [{ kind: 'notFound' }, 'notFound'],
    [{ kind: 'failed' }, 'error']
  ])('maps %o to %s', async (answer, state) => {
    getInterface.mockResolvedValue(answer as any)
    const { result } = run('5', '10.0.0.1')
    await flushPromises()

    expect(result.state.value).toBe(state)
    expect(result.ipInterface.value).toBeUndefined()
  })

  it('keeps the server\'s reason for a notFound until the next load', async () => {
    getInterface.mockResolvedValueOnce({ kind: 'notFound', message: 'fe80::1 matches 2 interfaces' })
    getInterface.mockReturnValueOnce(new Promise(() => undefined))
    const { address, result } = run('5', 'fe80::1')
    await flushPromises()

    expect(result.notFoundMessage.value).toBe('fe80::1 matches 2 interfaces')

    address.value = 'fe80::2'
    await flushPromises()
    expect(result.notFoundMessage.value).toBeUndefined()
  })

  it('clears the previous interface when the address changes', async () => {
    getInterface.mockResolvedValueOnce(found('10.0.0.1'))
    getInterface.mockReturnValueOnce(new Promise(() => undefined))
    const { address, result } = run('5', '10.0.0.1')
    await flushPromises()

    address.value = '10.0.0.2'
    await flushPromises()

    expect(result.ipInterface.value).toBeUndefined()
    expect(result.state.value).toBe('loading')
  })

  it('drops a late answer', async () => {
    const first = deferred<ReturnType<typeof found>>()
    getInterface.mockReturnValueOnce(first.promise)
    getInterface.mockResolvedValueOnce(found('10.0.0.2'))
    const { address, result } = run('5', '10.0.0.1')

    address.value = '10.0.0.2'
    await flushPromises()
    first.resolve(found('10.0.0.1'))
    await flushPromises()

    expect(result.ipInterface.value?.ipAddress).toBe('10.0.0.2')
  })

  it('loads again on reload', async () => {
    getInterface.mockResolvedValueOnce({ kind: 'failed' })
    getInterface.mockResolvedValueOnce(found('10.0.0.1'))
    const { result } = run('5', '10.0.0.1')
    await flushPromises()

    await result.reload()

    expect(result.state.value).toBe('found')
  })
})
