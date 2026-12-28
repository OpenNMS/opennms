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

import { RouteLocationRaw } from 'vue-router'

// The menus of a details page (IP Interface, SNMP Interface), in the style of the node's
// (nodeActionLinks.ts): groups of named items, each a legacy page (`link`, relative to baseHref), a
// Vue page (`to`), or neither, for the page to handle itself (Info, Delete).

export interface DetailsLinkItem {
  name: string
  label: string
  link?: string
  to?: RouteLocationRaw
}

export interface DetailsLinkGroup {
  label: string
  items: DetailsLinkItem[]
}

/** Drops the items that are false, then the empty groups. */
export const compactLinkGroups = (groups: { label: string, items: (DetailsLinkItem | false)[] }[]): DetailsLinkGroup[] =>
  groups
    .map(group => ({ label: group.label, items: group.items.filter((item): item is DetailsLinkItem => !!item) }))
    .filter(group => group.items.length > 0)
