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

import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useOutageStore } from '@/stores/outageStore'
import API from '@/services'
import { recordScopeKey } from '@/lib/recordScope'

vi.mock('@/services', () => ({
  default: {
    getOutages: vi.fn(),
    getNodeOutages: vi.fn()
  }
}))

const response = (outages: unknown[], totalCount = outages.length) => ({ outage: outages, totalCount, count: outages.length, offset: 0 }) as never

describe('outageStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  describe('getOutages', () => {
    it('publishes the result into outages/totalCount, leaving the scoped slices alone', async () => {
      vi.mocked(API.getOutages).mockResolvedValue(response([{ id: 1 }], 9))
      const store = useOutageStore()

      const result = await store.getOutages({ limit: 1 })

      expect(API.getOutages).toHaveBeenCalledWith({ limit: 1 })
      expect(result).toEqual(expect.objectContaining({ success: true, payload: [{ id: 1 }] }))
      expect(store.outages).toEqual([{ id: 1 }])
      expect(store.totalCount).toBe(9)
      expect(store.scopedOutages).toEqual({})
    })

    it('reports a failed fetch and keeps what it had', async () => {
      vi.mocked(API.getOutages).mockResolvedValue(false)
      const store = useOutageStore()
      store.outages = [{ id: 1 }] as never

      expect((await store.getOutages()).success).toBe(false)
      expect(store.outages).toEqual([{ id: 1 }])
    })
  })

  // The slice rules themselves are useScopedSlices', tested in scopedSlices.test.ts.
  describe('getScopedOutages', () => {
    it('passes the scope and the caller\'s parameters through', async () => {
      vi.mocked(API.getNodeOutages).mockResolvedValue(response([]))

      await useOutageStore().getScopedOutages({ nodeId: '42', ipAddress: '10.0.0.44' }, { limit: 5, offset: 0 })

      expect(API.getNodeOutages).toHaveBeenCalledWith({ nodeId: '42', ipAddress: '10.0.0.44' }, { limit: 5, offset: 0 })
    })

    it('publishes into the scope\'s slice, with its total and page', async () => {
      vi.mocked(API.getNodeOutages).mockResolvedValue(response([{ id: 1 }], 4))
      const store = useOutageStore()

      const result = await store.getScopedOutages({ nodeId: '42' }, { offset: 10, limit: 5 })

      expect(result).toEqual(expect.objectContaining({ success: true, payload: [{ id: 1 }] }))
      expect(store.scopedOutages[recordScopeKey({ nodeId: '42' })]).toEqual({ records: [{ id: 1 }], totalCount: 4, page: { offset: 10, limit: 5 }})
      expect(store.outages).toEqual([])
    })

    it('marks the scope failed when a fetch fails', async () => {
      vi.mocked(API.getNodeOutages).mockResolvedValue(false)
      const store = useOutageStore()

      expect((await store.getScopedOutages({ nodeId: '42' })).success).toBe(false)
      expect(store.scopedOutagesFailed[recordScopeKey({ nodeId: '42' })]).toBe(true)
    })
  })
})
