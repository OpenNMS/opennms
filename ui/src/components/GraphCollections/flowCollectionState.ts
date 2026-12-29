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
import {
  ALL_INTERFACES,
  decodeFlowGraphsState,
  encodeFlowGraphsState,
  flowChartTitle,
  FlowGraphsState,
  FlowRouteQuery,
  hasIncludeOther,
  hasTopN
} from '@/lib/flowGraphs'
import { StartEndTime } from '@/types'

/**
 * A flow entry of a collection stores the selection of the Flow Graphs page as the query string
 * of the page address, with the node added (the page has the node in its path) and without the
 * time window: the timespan of the entry gives the window, as for each other graph of the
 * collection. These helpers go between that string and the state of the page.
 */

/** The address keys that carry the window. The server refuses an entry that has them. */
export const FLOW_TIME_KEYS = ['range', 'start', 'end']

const NODE_KEY = 'node'

/**
 * The node as an entry stores it: foreignSource:foreignId when the node has the two, because
 * these stay the same when the node is deleted and added again, and the database id if not.
 * A foreign source or foreign ID that contains a colon cannot be written in that form.
 */
export const flowNodeCriteria = (node: { id: number | string, foreignSource?: string | null, foreignId?: string | null }): string => {
  const { foreignSource, foreignId } = node

  return foreignSource && foreignId && !foreignSource.includes(':') && !foreignId.includes(':') ?
    `${foreignSource}:${foreignId}` :
    String(node.id)
}

/**
 * The page state as the string an entry stores: the node, then the selection without the window.
 *
 * A page address leaves out a value that is the default. A stored entry has each value that
 * applies to its view, so the entry does not change if a default of the page changes in a later
 * release.
 */
export const flowStateFrom = (node: string, state: FlowGraphsState): string => {
  const params = new URLSearchParams({ [NODE_KEY]: node, view: state.view })

  if (state.ifIndex !== ALL_INTERFACES) {
    params.set('ifIndex', String(state.ifIndex))
  }

  if (hasTopN(state.view)) {
    params.set('n', String(state.topN))
  }

  if (hasIncludeOther(state.view)) {
    params.set('other', state.includeOther ? '1' : '0')
  }

  if (state.dscp.length) {
    params.set('dscp', state.dscp.join(','))
  }

  if (state.view === 'paths' && state.swapSides) {
    params.set('swap', '1')
  }

  return params.toString()
}

/**
 * The node and the page state of a stored string, or null when the string names no node. A
 * missing or invalid value of the selection becomes the default, as for a page address.
 */
export const decodeFlowState = (text: string | null | undefined): { node: string, state: FlowGraphsState } | null => {
  const params = new URLSearchParams(text ?? '')
  const node = params.get(NODE_KEY)

  if (!node) {
    return null
  }

  const query: FlowRouteQuery = {}

  for (const [key, value] of params) {
    if (key !== NODE_KEY && !FLOW_TIME_KEYS.includes(key) && query[key] === undefined) {
      query[key] = value
    }
  }

  return { node, state: decodeFlowGraphsState(query) }
}

/** The chart title of a stored selection. The title of the entry comes first. */
export const flowStateTitle = (text: string | null | undefined): string => {
  const decoded = decodeFlowState(text)

  return decoded ? flowChartTitle(decoded.state.view, decoded.state.topN) : ''
}

/**
 * Where the Flow Graphs page opens the stored selection. With a window, the page opens on that
 * absolute window and not on its default time range.
 */
export const flowGraphsRoute = (nodeId: number, text: string, window?: StartEndTime): RouteLocationRaw | null => {
  const decoded = decodeFlowState(text)

  if (!decoded) {
    return null
  }

  const query: Record<string, string> = {}

  for (const [key, value] of Object.entries(encodeFlowGraphsState(decoded.state))) {
    if (!FLOW_TIME_KEYS.includes(key)) {
      query[key] = value
    }
  }

  if (window) {
    query.start = String(window.startTime)
    query.end = String(window.endTime)
  }

  return { path: `/flowgraphs/${nodeId}`, query }
}
