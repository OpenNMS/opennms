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
import { BADGE_MIN_NODE_RADIUS, badgeGeometry, hasSeverityBadge } from '@/components/Topology/severityBadges'

describe('severity badges', () => {
  it('badges Warning and above', () => {
    expect(['WARNING', 'MINOR', 'MAJOR', 'critical'].every(hasSeverityBadge)).toBe(true)
  })

  // Indeterminate has no icon of its own; the rest are the quiet majority.
  it('leaves Indeterminate, Normal, Cleared and no severity unbadged', () => {
    expect(['INDETERMINATE', 'NORMAL', 'CLEARED', '', undefined, null].some(hasSeverityBadge)).toBe(false)
  })

  it('sits on the disc edge, up and to the right', () => {
    const g = badgeGeometry({ x: 100, y: 100 }, 20)!
    expect(g.x).toBeCloseTo(100 + 20 * Math.SQRT1_2)
    expect(g.y).toBeCloseTo(100 - 20 * Math.SQRT1_2)
  })

  it('scales with the node between a legible floor and the shared icon size', () => {
    expect(badgeGeometry({ x: 0, y: 0 }, 9)!.size).toBe(12)
    expect(badgeGeometry({ x: 0, y: 0 }, 16)!.size).toBe(16)
    expect(badgeGeometry({ x: 0, y: 0 }, 40)!.size).toBe(20)
  })

  it('gives no badge once nodes are drawn too small', () => {
    expect(badgeGeometry({ x: 0, y: 0 }, BADGE_MIN_NODE_RADIUS - 0.1)).toBeNull()
  })
})
