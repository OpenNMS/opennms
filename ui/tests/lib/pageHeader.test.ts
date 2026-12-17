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
import { buildTrail, crumbTooltip } from '@/lib/pageHeader'
import type { PageCrumb } from '@/types'

const [A, B, C, D, E] = ['A', 'B', 'C', 'D', 'E'].map((label): PageCrumb => ({ label, to: `/${label}` }))

describe('crumbTooltip', () => {
  it('returns undefined at the threshold', () => {
    expect(crumbTooltip('a'.repeat(24))).toBeUndefined()
  })

  it('returns the label above the threshold', () => {
    expect(crumbTooltip('a'.repeat(25))).toBe('a'.repeat(25))
  })
})

describe('buildTrail', () => {
  it('returns every crumb when unfolded, only the last current', () => {
    const trail = buildTrail([A, B, C, D, E], false)
    expect(trail).toHaveLength(5)
    expect(trail.map(t => t.kind === 'crumb' && t.current)).toEqual([false, false, false, false, true])
  })

  it('folds the middle crumbs when folded with more than 3', () => {
    expect(buildTrail([A, B, C, D, E], true)).toEqual([
      { kind: 'crumb', crumb: A, current: false },
      { kind: 'fold', hidden: [B, C] },
      { kind: 'crumb', crumb: D, current: false },
      { kind: 'crumb', crumb: E, current: true }
    ])
  })

  it('does not fold 3 or fewer crumbs', () => {
    const trail = buildTrail([A, B, C], true)
    expect(trail).toHaveLength(3)
    expect(trail.every(t => t.kind === 'crumb')).toBe(true)
  })

  it('returns an empty trail for no crumbs', () => {
    expect(buildTrail([], true)).toEqual([])
  })
})
