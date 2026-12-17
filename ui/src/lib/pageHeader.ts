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


import type { PageCrumb } from '@/types'

export const CRUMB_TOOLTIP_THRESHOLD = 24

/** The full label when it is long enough to be truncated visually, else undefined. */
export const crumbTooltip = (label: string): string | undefined =>
  label.length > CRUMB_TOOLTIP_THRESHOLD ? label : undefined

export type TrailItem =
  | { kind: 'crumb'; crumb: PageCrumb; current: boolean }
  | { kind: 'fold'; hidden: PageCrumb[] }

/**
 * Builds the trail items to render. When folded and there are more than 3 crumbs, the middle
 * crumbs collapse into one fold item, leaving the first crumb and the last two.
 */
export const buildTrail = (crumbs: PageCrumb[], folded: boolean): TrailItem[] => {
  const last = crumbs.length - 1
  const crumbItem = (crumb: PageCrumb, index: number): TrailItem => ({ kind: 'crumb', crumb, current: index === last })

  if (!folded || crumbs.length <= 3) {
    return crumbs.map(crumbItem)
  }

  return [
    crumbItem(crumbs[0]!, 0),
    { kind: 'fold', hidden: crumbs.slice(1, last - 1) },
    crumbItem(crumbs[last - 1]!, last - 1),
    crumbItem(crumbs[last]!, last)
  ]
}
