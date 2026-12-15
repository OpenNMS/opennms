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

import { describe, it, expect, beforeEach, vi } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { useEventStore } from '@/stores/eventStore'
import API from '@/services'
import { recordScopeKey } from '@/lib/recordScope'
import { Event } from '@/types'

vi.mock('@/services', () => ({
  default: {
    getEvents: vi.fn()
  }
}))

const event = { id: 101, severity: 'Major', logMessage: 'msg' } as unknown as Event

describe('eventStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  describe('getEvents', () => {
    it('publishes the fetched page into events/totalCount', async () => {
      vi.mocked(API.getEvents).mockResolvedValue({ event: [event], totalCount: 1, count: 1, offset: 0 })
      const store = useEventStore()

      await store.getEvents({ limit: 5, offset: 0 })

      expect(store.events).toEqual([event])
      expect(store.totalCount).toBe(1)
    })

    it('reports a failed fetch and keeps what it had', async () => {
      vi.mocked(API.getEvents).mockResolvedValue(false)
      const store = useEventStore()
      store.events = [event]

      const result = await store.getEvents()

      expect(result.success).toBe(false)
      expect(store.events).toEqual([event])
    })

    it('leaves the scoped slices alone', async () => {
      vi.mocked(API.getEvents).mockResolvedValue({ event: [event], totalCount: 1, count: 1, offset: 0 })
      const store = useEventStore()

      await store.getEvents()

      expect(store.scopedEvents).toEqual({})
    })
  })

  // The slice rules themselves (superseded answers, failures, other nodes) are useScopedSlices',
  // tested in scopedSlices.test.ts; these check the store asks for the right events.
  describe('getScopedEvents', () => {
    it('scopes the query to the node and keeps the caller\'s paging', async () => {
      vi.mocked(API.getEvents).mockResolvedValue({ event: [event], totalCount: 1, count: 1, offset: 0 })
      const store = useEventStore()

      await store.getScopedEvents({ nodeId: '42' }, { limit: 5, offset: 10 })

      expect(API.getEvents).toHaveBeenCalledWith({ limit: 5, offset: 10, _s: 'node.id==42' })
    })

    it('scopes the query to an interface by address', async () => {
      vi.mocked(API.getEvents).mockResolvedValue({ event: [], totalCount: 0, count: 0, offset: 0 })
      const store = useEventStore()

      await store.getScopedEvents({ nodeId: '42', ipAddress: '10.0.0.44' })

      expect(API.getEvents).toHaveBeenCalledWith({ _s: 'node.id==42;ipAddr==10.0.0.44' })
    })

    it('scopes the query to an interface by ifIndex, within the caller\'s filter', async () => {
      vi.mocked(API.getEvents).mockResolvedValue({ event: [], totalCount: 0, count: 0, offset: 0 })
      const store = useEventStore()

      await store.getScopedEvents({ nodeId: '42', ifIndex: 3 }, { _s: 'severity==MAJOR' })

      expect(API.getEvents).toHaveBeenCalledWith({ _s: 'node.id==42;ifIndex==3;(severity==MAJOR)' })
    })

    it('publishes into the scope\'s slice, with its total and page', async () => {
      vi.mocked(API.getEvents).mockResolvedValue({ event: [event], totalCount: 7, count: 1, offset: 0 })
      const store = useEventStore()

      const result = await store.getScopedEvents({ nodeId: '42' }, { offset: 0, limit: 5 })

      expect(result).toEqual(expect.objectContaining({ success: true, payload: [event] }))
      expect(store.scopedEvents[recordScopeKey({ nodeId: '42' })]).toEqual({ records: [event], totalCount: 7, page: { offset: 0, limit: 5 }})
      expect(store.events).toEqual([])
    })

    it('marks the scope failed when a fetch fails', async () => {
      vi.mocked(API.getEvents).mockResolvedValue(false)
      const store = useEventStore()

      const result = await store.getScopedEvents({ nodeId: '42' })

      expect(result.success).toBe(false)
      expect(store.scopedEventsFailed[recordScopeKey({ nodeId: '42' })]).toBe(true)
    })

    it.each([
      [{ nodeId: '42' }, 'Unable to load events for node 42'],
      [{ nodeId: '42', ipAddress: '10.0.0.1' }, 'Unable to load events for interface 10.0.0.1 of node 42'],
      [{ nodeId: '42', ifIndex: 3 }, 'Unable to load events for ifIndex 3 of node 42']
    ])('names the scope a fetch failed for: %o', async (scope, message) => {
      vi.mocked(API.getEvents).mockResolvedValue(false)

      expect((await useEventStore().getScopedEvents(scope)).message).toBe(message)
    })
  })

  // Fired per node id as the user moves between nodes, and per page as the paginator moves:
  // a page-2-then-page-3 click can land page 2's rows under page 3's paginator state.
  describe('stale responses', () => {
    it('discards a response a newer request has superseded', async () => {
      const deferredPage = <T>() => {
        let resolve: (value: T) => void = () => undefined
        const promise = new Promise<T>((r) => {
          resolve = r
        })

        return { promise, resolve }
      }

      const page2 = deferredPage<unknown>()
      const page3 = deferredPage<unknown>()
      vi.mocked(API.getEvents)
        .mockImplementationOnce(() => page2.promise as never)
        .mockImplementationOnce(() => page3.promise as never)
      const store = useEventStore()

      const page2Call = store.getEvents({ limit: 5, offset: 5 })
      const page3Call = store.getEvents({ limit: 5, offset: 10 })

      page3.resolve({ event: [{ id: 3 }], totalCount: 1, count: 1, offset: 10 })
      await page3Call
      page2.resolve({ event: [{ id: 2 }], totalCount: 9, count: 9, offset: 5 })
      await page2Call

      expect(store.events).toEqual([{ id: 3 }])
      expect(store.totalCount).toBe(1)
    })

    // One counter per slice: an unscoped query must not void an in-flight node fetch.
    it('does not let a request for one slice discard the other\'s response', async () => {
      let resolveNode: (value: unknown) => void = () => undefined
      vi.mocked(API.getEvents)
        .mockImplementationOnce(() => new Promise((r) => {
          resolveNode = r
        }) as never)
        .mockResolvedValueOnce({ event: [], totalCount: 0, count: 0, offset: 0 } as never)
      const store = useEventStore()

      const nodeCall = store.getScopedEvents({ nodeId: '42' })
      await store.getEvents()
      resolveNode({ event: [event], totalCount: 1, count: 1, offset: 0 })

      expect((await nodeCall).success).toBe(true)
      expect(store.scopedEvents[recordScopeKey({ nodeId: '42' })].records).toEqual([event])
    })
  })
})
