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

import { severityColorVar } from '@/lib/severity'
import { readCssColor } from '@/lib/themeColors'

/**
 * Node color when no alarm status applies (no severity, or status hasn't
 * been fetched). Matches the default placed-node color on the canvas.
 */
/**
 * Deliberately theme-independent, unlike --onms-topology-accent. This value is
 * written into saved views and into graphology node attributes, so making it
 * follow the theme would mean a view composed in dark mode persisted different
 * colors from the same view composed in light mode.
 */
export const DEFAULT_NODE_COLOR = '#1f5fb0'

// Resolved colors, cleared when the theme class on <html> changes, so the sigma
// reducer does not call getComputedStyle for every node on every frame.
const colorCache = new Map<string, string>()
let cacheClassName: string | null = null

/**
 * Canvas color for a severity, read from the theme token (WebGL needs a concrete
 * color, not a CSS variable). Falls back to the default node color.
 */
export const severityColor = (severity?: string): string => {
  if (!severity) {
    return DEFAULT_NODE_COLOR
  }
  const className = document.documentElement.className
  if (className !== cacheClassName) {
    colorCache.clear()
    cacheClassName = className
  }
  const token = severityColorVar(severity)
  let color = colorCache.get(token)
  if (color === undefined) {
    color = readCssColor(token) || DEFAULT_NODE_COLOR
    colorCache.set(token, color)
  }
  return color
}

/** CSS background for a severity dot: follows the theme without a store. */
export const severityDotBackground = (severity?: string): string =>
  severity ? `var(${severityColorVar(severity)})` : DEFAULT_NODE_COLOR
