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

/**
 * Links into the Resource Graphs page. The route query is the only input to its two views:
 *
 * - Graphs: `/resource-graphs/graphs?resourceId=<id>[&resourceId=<id>…][&reports=<name>…]`.
 *   `resourceId` is a full resource id as the resource tree gives it, such as
 *   `node[1].responseTime[192.168.1.1]`. `reports` names the prefab graphs to show; without it, or
 *   with any value `all`, every graph of the resources is shown.
 * - Picker: `/resource-graphs?node=<nodeCriteria>`, a database node id or `foreignSource:foreignId`.
 *
 * Callers outside Vue (Java, JSP) build `/opennms/ui/index.html#` followed by the path, with each
 * value form-encoded. Vue Router reads both `+` and `%20` as a space, so a literal `+` in a value must
 * be sent as `%2B`. Java's `URLEncoder.encode(id, UTF_8)` does all of this; an encoder that leaves `+`
 * as it is (Spring's `UriComponentsBuilder`, for one) turns it into a space.
 */
import type { LocationQuery, LocationQueryValue, RouteLocationRaw } from 'vue-router'

const GRAPHS_PATH = '/resource-graphs/graphs'
const PICKER_PATH = '/resource-graphs'

/** The graphs view for these resources, showing only `reports` when given. */
export const graphsLocation = (resourceIds: string[], reports?: string[]): RouteLocationRaw => {
  const query: Record<string, string[]> = { resourceId: [...resourceIds] }
  if (reports && reports.length > 0) {
    query.reports = [...reports]
  }
  return { path: GRAPHS_PATH, query }
}

/** The picker, with `node` selected when given. */
export const pickerLocation = (node?: string): RouteLocationRaw => {
  return node ? { path: PICKER_PATH, query: { node }} : { path: PICKER_PATH }
}

/** A query parameter's values: trimmed, without blanks or duplicates, in first-seen order. */
export const readQueryList = (value: LocationQueryValue | LocationQueryValue[] | undefined): string[] => {
  const values = Array.isArray(value) ? value : [value]
  const result: string[] = []
  for (const v of values) {
    const trimmed = v?.trim()
    if (trimmed && !result.includes(trimmed)) {
      result.push(trimmed)
    }
  }
  return result
}

/** The reports to show, or null for all of them. */
export const readReports = (query: LocationQuery): string[] | null => {
  const reports = readQueryList(query.reports)
  return reports.length === 0 || reports.includes('all') ? null : reports
}

// The first `type[name]` segment, where the name may hold \[, \] and \\ (as ResourceId escapes them).
const FIRST_SEGMENT = /^(node|nodeSource)\[((?:[^[\]\\]|\\.)*)\](?:\.|$)/

/** The node a resource id belongs to, as a node id or `foreignSource:foreignId`; null when it isn't under a node. */
export const nodeCriteriaOf = (resourceId: string): string | null => {
  const match = FIRST_SEGMENT.exec(resourceId)
  return match ? match[2].replace(/\\(.)/g, '$1') : null
}
