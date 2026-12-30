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
import { v2 } from '@/services/axiosInstances'
import { getBmpChurn, getBmpPeers, getBmpRouteHistory, getBmpRoutes, getBmpRouters } from '@/services/bmpService'

vi.mock('@/services/axiosInstances', () => ({
  v2: { get: vi.fn() }
}))

describe('bmpService', () => {
  beforeEach(() => {
    vi.mocked(v2.get).mockReset()
    vi.mocked(v2.get).mockResolvedValue({ status: 200, data: [] } as never)
  })

  it('leaves unset filters out of a route query', async () => {
    await getBmpRoutes({ prefix: '10.1.2.3', match: 'covering', rib: '', originAs: undefined, peerId: 7, limit: 100, offset: 0 })

    expect(v2.get).toHaveBeenCalledWith('/bmp/routes', {
      params: { prefix: '10.1.2.3', match: 'covering', peerId: 7, limit: 100, offset: 0 }
    })
  })

  it('reads the history from its own endpoint', async () => {
    await getBmpRouteHistory({ prefix: '10.1.0.0/16', match: 'exact' })

    expect(v2.get).toHaveBeenCalledWith('/bmp/routes/history', { params: { prefix: '10.1.0.0/16', match: 'exact' }})
  })

  it('keeps a filter for peers that are down', async () => {
    await getBmpPeers({ routerId: 3, up: false })

    expect(v2.get).toHaveBeenCalledWith('/bmp/peers', { params: { routerId: 3, up: false }})
  })

  it('asks for what changed most in a window', async () => {
    await getBmpChurn('origin-as', 900)

    expect(v2.get).toHaveBeenCalledWith('/bmp/routes/churn', { params: { by: 'origin-as', window: 900, limit: 20 }})
  })

  it('gives an empty list for a response without a body', async () => {
    vi.mocked(v2.get).mockResolvedValue({ status: 204, data: undefined } as never)

    expect(await getBmpRouters()).toEqual([])
  })
})
