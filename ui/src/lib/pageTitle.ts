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


import { RouteLocationNormalizedLoaded } from 'vue-router'

/** The last segment of every browser title, as on the JSP pages (includes/bootstrap.jsp). */
export const APP_TITLE = 'OpenNMS Web Console'

/**
 * Builds a browser title from its segments, most specific first, as the JSP pages do:
 * formatPageTitle('router01', 'Node Details') is 'router01 | Node Details | OpenNMS Web Console'.
 * Blank segments are left out.
 */
export const formatPageTitle = (...segments: Array<string | null | undefined>): string =>
  [...segments, APP_TITLE]
    .map(segment => segment?.trim())
    .filter(segment => !!segment)
    .join(' | ')

/** The title of the deepest matched route that has one, so a child route inherits its parent's. */
export const routeTitle = (route: Pick<RouteLocationNormalizedLoaded, 'matched'>): string | undefined => {
  for (let i = route.matched.length - 1; i >= 0; i--) {
    const title = route.matched[i].meta?.title?.trim()

    if (title) {
      return title
    }
  }

  return undefined
}
