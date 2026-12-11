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

import { isProblemSeverity } from '@/lib/severity'

// Severity badges: the shared severity icon on the corner of a canvas node, so an
// alarm reads by shape as well as by the node's color.

/** Below this on-screen node radius (px) badges would crowd each other; color carries on alone. */
export const BADGE_MIN_NODE_RADIUS = 8
/** With more than this many on screen they are noise, and a DOM element each is too much to move per frame. */
export const BADGE_MAX_COUNT = 300
/** SeverityIcon's small size, which the badge is scaled down from. */
export const BADGE_ICON_PX = 20
const BADGE_MIN_PX = 12

/**
 * Whether a severity gets a badge: Warning and above. Normal, Cleared and no alarm at
 * all are the quiet majority, and Indeterminate has no icon of its own to show.
 */
export const hasSeverityBadge = (severity: string | null | undefined): boolean => isProblemSeverity(severity)

export interface BadgeGeometry {
  /** Badge center, viewport px. */
  x: number
  y: number
  /** Badge diameter, px. */
  size: number
}

/**
 * Where the badge sits for a node drawn at `center` with on-screen `radius`: centered on
 * the disc's edge up and to the right (the power-state badge has the lower right), sized
 * with the node but never past the shared icon's own size. Null when the node is too small.
 */
export const badgeGeometry = (center: { x: number, y: number }, radius: number): BadgeGeometry | null => {
  if (radius < BADGE_MIN_NODE_RADIUS) {
    return null
  }
  const offset = radius * Math.SQRT1_2
  return {
    x: center.x + offset,
    y: center.y - offset,
    size: Math.max(BADGE_MIN_PX, Math.min(BADGE_ICON_PX, radius))
  }
}
