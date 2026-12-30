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
import { ADHOC_PALETTE_SIZE, seriesColor } from '@/components/AdhocGraphs/utils/adhocColors'
import { FLOW_PALETTE_DARK, FLOW_PALETTE_LIGHT, FLOW_PALETTE_SIZE, flowSeriesColor } from '@/components/FlowGraphs/flowColors'
import { DARK_THEME, LIGHT_THEME } from '@/services/themeService'

describe('flowSeriesColor', () => {
  it.each([LIGHT_THEME, DARK_THEME])('starts with the series palette of the graphs in the %s theme', (theme) => {
    for (let index = 0; index < ADHOC_PALETTE_SIZE; index++) {
      expect(flowSeriesColor(index, theme)).toBe(seriesColor(index, theme))
    }
  })

  it.each([LIGHT_THEME, DARK_THEME])('has 24 different colors in the %s theme', (theme) => {
    const colors = Array.from({ length: FLOW_PALETTE_SIZE }, (_, index) => flowSeriesColor(index, theme))

    expect(FLOW_PALETTE_SIZE).toBe(24)
    expect(new Set(colors).size).toBe(FLOW_PALETTE_SIZE)
    expect(colors.every(color => /^#[0-9a-f]{6}$/.test(color))).toBe(true)
  })

  it('has as many colors in the dark theme as in the light theme', () => {
    expect(FLOW_PALETTE_DARK).toHaveLength(FLOW_PALETTE_LIGHT.length)
  })

  it('starts again after the last color', () => {
    expect(flowSeriesColor(FLOW_PALETTE_SIZE, LIGHT_THEME)).toBe(flowSeriesColor(0, LIGHT_THEME))
  })
})
