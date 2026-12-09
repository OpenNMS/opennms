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

import { describe, expect, it } from 'vitest'
import { nodeTopologyHref, nodeTopologyRoute } from '@/lib/topology/nodeFocusLink'

describe('nodeFocusLink', () => {
  it('focuses one node and its direct neighbors', () => {
    expect(nodeTopologyRoute(7)).toEqual({
      name: 'Topology',
      params: { source: 'all-protocols' },
      query: { focus: ['placed-7'], szl: '1' }
    })
  })

  it('focuses several nodes at once', () => {
    expect(nodeTopologyRoute(['7', 9]).query.focus).toEqual(['placed-7', 'placed-9'])
  })

  it('gives the same place as a link for code with no router', () => {
    expect(nodeTopologyHref(7)).toBe('ui/index.html#/topology/all-protocols?focus=placed-7&szl=1')
  })
})
