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
import { getPreFabGraphs } from '@/services/graphService'
import { getResourceForNode } from '@/services/resourceService'
import { rest } from '@/services/axiosInstances'

vi.mock('@/services/axiosInstances', () => ({
  rest: { get: vi.fn(), post: vi.fn() },
  v2: { get: vi.fn(), post: vi.fn() }
}))

// A foreign source or id can hold characters that would split or end the path.
describe('resource graph services', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('getResourceForNode encodes the node criteria as one path segment', async () => {
    vi.mocked(rest.get).mockResolvedValueOnce({ status: 200, data: { id: 'nodeSource[FS:a/b?c]' }})
    await getResourceForNode('FS:a/b?c')
    expect(rest.get).toHaveBeenCalledWith('/resources/fornode/FS%3Aa%2Fb%3Fc')
  })

  it('getPreFabGraphs encodes the node criteria as one path segment', async () => {
    vi.mocked(rest.get).mockResolvedValueOnce({ data: { 'prefab-graphs': { 'prefab-graph': [] }}})
    await getPreFabGraphs('FS:a/b?c')
    expect(rest.get).toHaveBeenCalledWith('/graphs/fornode/FS%3Aa%2Fb%3Fc')
  })
})
