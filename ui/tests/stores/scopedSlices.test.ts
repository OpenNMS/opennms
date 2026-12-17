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

import { describe, expect, it, vi } from 'vitest'
import { effectScope } from 'vue'
import { useScopedSlices } from '@/stores/scopedSlices'
import { recordScopeKey } from '@/lib/recordScope'

const deferred = <T>() => {
  let resolve: (value: T) => void = () => undefined
  const promise = new Promise<T>((r) => {
    resolve = r
  })

  return { promise, resolve }
}

type Page = { records: number[], totalCount: number } | false

const NODE = { nodeId: '5' }
const BY_IP = { nodeId: '5', ipAddress: '10.0.0.44' }
const BY_IFINDEX = { nodeId: '5', ifIndex: 3 }

const setup = (fetchPage: (...args: any[]) => Promise<Page>) => effectScope().run(() => useScopedSlices<number>(fetchPage, () => 'Unable to load'))!

describe('useScopedSlices', () => {
  it('stores a page under its scope, with the page it holds', async () => {
    const slices = setup(vi.fn().mockResolvedValue({ records: [1, 2], totalCount: 9 }))

    const result = await slices.load(BY_IP, { offset: 10, limit: 5 })

    expect(result).toEqual(expect.objectContaining({ success: true, payload: [1, 2] }))
    expect(slices.slices.value[recordScopeKey(BY_IP)]).toEqual({ records: [1, 2], totalCount: 9, page: { offset: 10, limit: 5 }})
  })

  it('keeps each scope\'s records apart', async () => {
    const node = deferred<Page>()
    const byIp = deferred<Page>()
    const fetchPage = vi.fn().mockImplementationOnce(() => node.promise).mockImplementationOnce(() => byIp.promise)
    const slices = setup(fetchPage)

    const nodeCall = slices.load(NODE)
    const ipCall = slices.load(BY_IP)
    byIp.resolve({ records: [2], totalCount: 1 })
    await ipCall
    node.resolve({ records: [1], totalCount: 1 })
    await nodeCall

    expect(slices.slices.value[recordScopeKey(NODE)].records).toEqual([1])
    expect(slices.slices.value[recordScopeKey(BY_IP)].records).toEqual([2])
  })

  it('drops a superseded answer for the same scope', async () => {
    const page2 = deferred<Page>()
    const fetchPage = vi.fn()
      .mockImplementationOnce(() => page2.promise)
      .mockResolvedValueOnce({ records: [3], totalCount: 1 })
    const slices = setup(fetchPage)

    const page2Call = slices.load(BY_IFINDEX, { offset: 5, limit: 5 })
    await slices.load(BY_IFINDEX, { offset: 10, limit: 5 })
    page2.resolve({ records: [2], totalCount: 9 })

    expect((await page2Call).success).toBe(false)
    expect(slices.slices.value[recordScopeKey(BY_IFINDEX)].records).toEqual([3])
  })

  it('drops a late answer for a node the user has moved on from', async () => {
    const node42 = deferred<Page>()
    const fetchPage = vi.fn()
      .mockImplementationOnce(() => node42.promise)
      .mockResolvedValueOnce({ records: [99], totalCount: 1 })
    const slices = setup(fetchPage)

    const call42 = slices.load({ nodeId: '42' })
    await slices.load({ nodeId: '99' })
    node42.resolve({ records: [42], totalCount: 1 })

    expect((await call42).success).toBe(false)
    expect(slices.slices.value[recordScopeKey({ nodeId: '99' })].records).toEqual([99])
    expect(slices.slices.value[recordScopeKey({ nodeId: '42' })]).toBeUndefined()
  })

  it('drops other nodes\' slices when one is stored', async () => {
    const slices = setup(vi.fn().mockResolvedValue({ records: [1], totalCount: 1 }))

    await slices.load({ nodeId: '42' })
    await slices.load({ nodeId: '99' })

    expect(Object.keys(slices.slices.value)).toEqual([recordScopeKey({ nodeId: '99' })])
  })

  it('keeps the slice and marks the scope failed when a fetch fails', async () => {
    const fetchPage = vi.fn().mockResolvedValueOnce({ records: [1], totalCount: 1 }).mockResolvedValueOnce(false)
    const slices = setup(fetchPage)

    await slices.load(BY_IP, { offset: 0, limit: 5 })
    const result = await slices.load(BY_IP, { offset: 5, limit: 5 })

    expect(result).toEqual(expect.objectContaining({ success: false, message: 'Unable to load' }))
    expect(slices.slices.value[recordScopeKey(BY_IP)].page).toEqual({ offset: 0, limit: 5 })
    expect(slices.failed.value[recordScopeKey(BY_IP)]).toBe(true)
  })

  it('clears a scope\'s failure once it loads', async () => {
    const fetchPage = vi.fn().mockResolvedValueOnce(false).mockResolvedValueOnce({ records: [], totalCount: 0 })
    const slices = setup(fetchPage)

    await slices.load(BY_IP)
    await slices.load(BY_IP)

    expect(slices.failed.value[recordScopeKey(BY_IP)]).toBeUndefined()
  })

  it('clears another node\'s failure as soon as a fetch for a new node starts', async () => {
    const fetchPage = vi.fn().mockResolvedValueOnce(false).mockImplementationOnce(() => new Promise(() => undefined))
    const slices = setup(fetchPage)

    await slices.load({ nodeId: '42' })
    void slices.load({ nodeId: '99' })

    expect(slices.failed.value).toEqual({})
  })
})
