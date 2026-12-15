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
 * - Graphs, for chosen resources: `/resource-graphs/graphs?resourceId=<id>[&resourceId=<id>…][&reports=<name>…]`.
 *   `resourceId` is a full resource id as the resource tree gives it, such as
 *   `node[1].responseTime[192.168.1.1]`.
 * - Graphs, for every resource of a node: `/resource-graphs/graphs?node=<nodeCriteria>[&reports=<name>…]`,
 *   the resources the picker lists for that node when the page loads. When both are given, the
 *   `resourceId` values are shown and `node` is ignored.
 * - Picker: `/resource-graphs?node=<nodeCriteria>`.
 *
 * `nodeCriteria` is a database node id or `foreignSource:foreignId`. `reports` names the prefab graphs
 * to show; without it, or with any value `all`, every graph of the resources is shown.
 *
 * Callers outside Vue (Java, JSP) build `/opennms/ui/index.html#` followed by the path, with each
 * value form-encoded. Vue Router reads both `+` and `%20` as a space, so a literal `+` in a value must
 * be sent as `%2B`. Java's `URLEncoder.encode(id, UTF_8)` does all of this; an encoder that leaves `+`
 * as it is (Spring's `UriComponentsBuilder`, for one) turns it into a space.
 */
import type { LocationQuery, LocationQueryValue, RouteLocationRaw } from 'vue-router'

const GRAPHS_PATH = '/resource-graphs/graphs'
const PICKER_PATH = '/resource-graphs'

const withReports = (query: Record<string, string | string[]>, reports?: string[]) =>
  reports && reports.length > 0 ? { ...query, reports: [...reports] } : query

/** The graphs view for these resources, showing only `reports` when given. */
export const graphsLocation = (resourceIds: string[], reports?: string[]): RouteLocationRaw =>
  ({ path: GRAPHS_PATH, query: withReports({ resourceId: [...resourceIds] }, reports) })

/** The graphs view for every resource of the node, showing only `reports` when given. */
export const nodeGraphsLocation = (node: string, reports?: string[]): RouteLocationRaw =>
  ({ path: GRAPHS_PATH, query: withReports({ node }, reports) })

// The label, graph and resource id as path segments: an id such as node[1].hrStorageIndex[/var]
// holds a slash. Vue Router decodes them back into the route's props.
const graphPath = (view: string, label: string, definition: string, resourceId: string) =>
  `/resource-graphs/${view}/${[label, definition, resourceId].map(encodeURIComponent).join('/')}`

/** One graph of one resource, on a page of its own. */
export const singleGraphLocation = (label: string, definition: string, resourceId: string): RouteLocationRaw =>
  ({ path: graphPath('graphs', label, definition, resourceId) })

/** The forecast of one graph of one resource. */
export const forecastLocation = (label: string, definition: string, resourceId: string): RouteLocationRaw =>
  ({ path: graphPath('forecast', label, definition, resourceId) })

/** The picker, with `node` selected when given. */
export const pickerLocation = (node?: string): RouteLocationRaw => {
  return node ? { path: PICKER_PATH, query: { node }} : { path: PICKER_PATH }
}

/**
 * The picker with `node` selected, as the hash part of a URL (`#/resource-graphs?node=…`), for links
 * built as strings outside the router, such as the node menus' (nodeActionLinks.ts).
 */
export const pickerHash = (node: string): string => `#${PICKER_PATH}?node=${encodeURIComponent(node)}`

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

/** What the graphs view shows: every resource of a node, or the resources named. */
export type GraphsRequest =
  | { kind: 'node', node: string, reports: string[] | null }
  | { kind: 'resources', resourceIds: string[], reports: string[] | null }

/** The graphs view's request, as its query gives it; null when the query names nothing to graph. */
export const readGraphsRequest = (query: LocationQuery): GraphsRequest | null => {
  const reports = readReports(query)
  const resourceIds = readQueryList(query.resourceId)
  if (resourceIds.length > 0) {
    return { kind: 'resources', resourceIds, reports }
  }
  const [node] = readQueryList(query.node)
  return node ? { kind: 'node', node, reports } : null
}
