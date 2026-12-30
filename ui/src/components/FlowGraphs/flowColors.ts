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


import { ADHOC_PALETTE_DARK, ADHOC_PALETTE_LIGHT } from '@/components/AdhocGraphs/utils/adhocColors'
import { DARK_THEME, Theme } from '@/services/themeService'

// A flow chart can have 20 or 50 entries, and the series palette of the graphs has 12 colors.
// These 12 more colors for each theme were found by a search over the RGB cube: each one is the
// candidate that is farthest (CIEDE2000) from all colors before it, as a 1 px line and as a 40%
// fill on the page background. Candidates near grey were left out, because grey is "Other", and
// so were candidates that are too light or too dark to see on the background.
//
// The closest pair of the 24 is a pair of the first 12, so the added colors do not make the set
// harder to read than the series palette is. This is for normal color vision only: with 24
// colors, some pairs are not different enough for a color vision deficiency, and the legend
// and the tooltip then tell the entries apart.
const MORE_LIGHT: readonly string[] = [
  '#00bee6', '#9bb900', '#a5a5dc', '#46501e', '#783c32', '#dc73ff',
  '#005f4b', '#b4a56e', '#e69b91', '#7d5a8c', '#005582', '#737300'
]

const MORE_DARK: readonly string[] = [
  '#c3e100', '#00ebff', '#ffc3f0', '#ffc3a0', '#00f58c', '#008796',
  '#969b50', '#a0c8ff', '#ffc800', '#c3dca5', '#785a8c', '#f082ff'
]

export const FLOW_PALETTE_LIGHT: readonly string[] = [...ADHOC_PALETTE_LIGHT, ...MORE_LIGHT]
export const FLOW_PALETTE_DARK: readonly string[] = [...ADHOC_PALETTE_DARK, ...MORE_DARK]

/** How many entries the flow charts can tell apart by color. */
export const FLOW_PALETTE_SIZE = FLOW_PALETTE_LIGHT.length

/**
 * The color of the flow entry at `index`. The first 12 are the series palette of the graphs.
 * After the last color, the colors start again.
 */
export const flowSeriesColor = (index: number, theme: Theme): string => {
  const palette = theme === DARK_THEME ? FLOW_PALETTE_DARK : FLOW_PALETTE_LIGHT

  return palette[Math.abs(index) % palette.length]
}
