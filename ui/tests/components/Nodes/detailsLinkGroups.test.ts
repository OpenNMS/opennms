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

import { compactLinkGroups } from '@/components/Nodes/detailsLinkGroups'
import { describe, expect, it } from 'vitest'

describe('compactLinkGroups', () => {
  it('drops the items that are false, then the empty groups, keeping the order', () => {
    const info = { name: 'info', label: 'Info' }
    const rescan = { name: 'rescan', label: 'Rescan', link: 'element/rescan.jsp?node=5' }

    expect(compactLinkGroups([
      { label: 'Inventory', items: [info, false] },
      { label: 'Monitoring', items: [false, false] },
      { label: 'Graphs', items: [] },
      { label: 'Admin', items: [false, rescan] }
    ])).toEqual([
      { label: 'Inventory', items: [info] },
      { label: 'Admin', items: [rescan] }
    ])
  })
})
