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

import { severityColorVar, severityKey, severityName } from '@/lib/severity'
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

export interface SeverityColors {
  /**
   * Canvas color for a severity, read from the theme token (WebGL needs a concrete
   * color, not a CSS variable). Falls back to the default node color.
   */
  colorFor: (severity?: string) => string
  /**
   * The color the palette pairs with colorFor's, for a glyph drawn on the node's
   * disc; undefined when there is no severity or the token cannot be read.
   */
  foregroundFor: (severity?: string) => string | undefined
  /** Forgets the colors read so far; call it when the theme changes, before repainting. */
  clear: () => void
}

/**
 * The canvas's severity colors, cached so the sigma reducer does not call
 * getComputedStyle for every node on every frame. The canvas owns one and clears
 * it in its appStore.theme watcher, which runs after the theme class is applied.
 */
export const createSeverityColors = (): SeverityColors => {
  const cache = new Map<string, string>()

  const colorFor = (severity?: string): string => {
    if (!severity) {
      return DEFAULT_NODE_COLOR
    }
    const token = severityColorVar(severity)
    const cached = cache.get(token)
    if (cached !== undefined) {
      return cached
    }
    // a token that can't be read yet (theme CSS not loaded) isn't cached, so the next read retries it
    const color = readCssColor(token)
    if (!color) {
      return DEFAULT_NODE_COLOR
    }
    cache.set(token, color)
    return color
  }

  const foregroundFor = (severity?: string): string | undefined => {
    if (!severity) {
      return undefined
    }
    const token = `--onms-severity-${severityKey(severity)}-fg`
    const cached = cache.get(token)
    if (cached !== undefined) {
      return cached
    }
    const color = readCssColor(token)
    if (!color) {
      return undefined
    }
    cache.set(token, color)
    return color
  }

  return { colorFor, foregroundFor, clear: () => cache.clear() }
}

/** What a node's rolled-up severity icon stands for, for its hover text and accessible name. */
export const nodeSeverityHintFor = (severity: string | null | undefined): string =>
  severity ? `Highest alarm severity: ${severityName(severity)}` : 'No active alarms'
