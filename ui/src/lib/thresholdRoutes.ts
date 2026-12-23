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

import type { ThresholdDefinitionKind } from '@/lib/thresholdValidator'
import type { PageBack, PageCrumb } from '@/types'
import type { RouteLocationNormalized, RouteLocationRaw } from 'vue-router'

/**
 * Paths of the threshold configuration pages, for links and for navigation down to a child page. Names are encoded
 * once, which Vue Router undoes when it reads the params.
 */
const encode = (name: string) => encodeURIComponent(name)

export const GROUP_CREATE_PATH = '/threshold-config/create-group'
export const PACKAGE_CREATE_PATH = '/threshold-config/create-package'

export const groupPath = (name: string) => `/threshold-config/group/${encode(name)}`
export const groupEditPath = (name: string) => `${groupPath(name)}/edit`
export const definitionCreatePath = (name: string, kind: ThresholdDefinitionKind) => `${groupPath(name)}/${kind}/create`
export const definitionEditPath = (name: string, kind: ThresholdDefinitionKind, index: number) =>
  `${groupPath(name)}/${kind}/${index}/edit`

export const packagePath = (name: string) => `/threshold-config/package/${encode(name)}`
export const serviceCreatePath = (name: string) => `${packagePath(name)}/service/create`
export const serviceEditPath = (name: string, index: number) => `${packagePath(name)}/service/${index}/edit`

/**
 * Named-route locations of the tabs and of a group or package page. The page header's Back and trail use them, and
 * so does every navigation up to these pages (Cancel, after a save, a rename), so that Back and Cancel go the same
 * way. Vue Router encodes the name param itself, so a name like 'a/b c' reaches its page.
 */
export const GROUPS_TAB_LOCATION: RouteLocationRaw = { name: 'Threshold Configuration', query: { tab: 'groups' }}
export const PACKAGES_TAB_LOCATION: RouteLocationRaw = { name: 'Threshold Configuration', query: { tab: 'packages' }}

export const groupLocation = (name: string): RouteLocationRaw => ({ name: 'Threshold Group Detail', params: { name }})
export const packageLocation = (name: string): RouteLocationRaw => ({ name: 'Threshold Package Detail', params: { name }})

type ThresholdParent = 'group' | 'package'

const parentLocation = (parent: ThresholdParent, name: string) =>
  parent === 'group' ? groupLocation(name) : packageLocation(name)

const tabCrumb = (parent: ThresholdParent): PageCrumb => ({
  label: 'Threshold Configuration',
  to: parent === 'group' ? GROUPS_TAB_LOCATION : PACKAGES_TAB_LOCATION
})

/** The trail of a group or package page: the tab it is listed on, then the group or package itself. */
export const detailCrumbs = (parent: ThresholdParent, name: string): PageCrumb[] => [tabCrumb(parent), { label: name }]

/**
 * The header of a page that creates or edits something in a group or package (or edits the group itself): Back to
 * the group or package, then the full trail down to this page.
 */
export const childEditorHeader = (
  parent: ThresholdParent,
  name: string,
  isCreate: boolean
): { back: PageBack, crumbs: PageCrumb[] } => {
  const to = parentLocation(parent, name)

  return {
    back: { label: name, to },
    crumbs: [tabCrumb(parent), { label: name, to }, { label: isCreate ? 'Create' : 'Edit' }]
  }
}

/**
 * Reads a group or package name from a route param. Vue Router has already decoded it; decoding it again would
 * throw on a name like 'CPU 90%' and turn the name 'CPU%20load' into another one.
 */
export const nameFromParam = (param: unknown) => String(param ?? '')

/** Reads an index from a route param; -1 for a create route. */
export const indexFromParam = (param: unknown) => (param === undefined || param === '' ? -1 : Number(param))

const SERVICE_ROUTE_NAMES = ['Threshold Service Create', 'Threshold Service Edit']

/** Whether a route is a service page of the given package. */
export const isServicePageOf = (to: RouteLocationNormalized, packageName: string | null) =>
  !!packageName && SERVICE_ROUTE_NAMES.includes(String(to.name)) && nameFromParam(to.params.name) === packageName

/** Whether a route is the detail page of the given package. */
export const isPackagePageOf = (to: RouteLocationNormalized, packageName: string | null) =>
  !!packageName && to.name === 'Threshold Package Detail' && nameFromParam(to.params.name) === packageName
