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

// The data of the flow REST API (/rest/flows) and of the Flow Graphs page built on it.

/** What the traffic is grouped by. Each one is a path segment of /rest/flows. */
export type FlowDimension = 'applications' | 'conversations' | 'hosts' | 'dscp'

/** One node that has flows: an item of GET /rest/flows/exporters. */
export interface FlowExporterNode {
  id: number
  label?: string | null
  'foreign-source'?: string | null
  'foreign-id'?: string | null
}

/** One SNMP interface of an exporter node that has flows: GET /rest/flows/exporters/{nodeId}. */
export interface FlowInterface {
  index: number
  name?: string | null
  descr?: string | null
}

export interface FlowExporter {
  id: number
  interface?: FlowInterface[] | null
}

export interface FlowSeriesColumn {
  label: string
  ingress: boolean
}

/**
 * GET /rest/flows/<dimension>/series. `values[column][timestamp]` is the number of bytes in the
 * bucket that starts at that timestamp. A bucket with no data is the string "NaN".
 */
export interface FlowSeriesResponse {
  start: number
  end: number
  columns: FlowSeriesColumn[]
  timestamps: number[]
  values: (number | string | null)[][]
}

/** GET /rest/flows/<dimension>: totals for the whole time range. */
export interface FlowSummaryResponse {
  start: number
  end: number
  headers: string[]
  rows: (number | string | null)[][]
}

/**
 * What the Flow Graphs page shows: one of the dimensions as a chart over time, or the paths of
 * the top conversations (host, application, host) as a Sankey diagram.
 */
export type FlowView = FlowDimension | 'paths'

/** The filters every flow query takes. Times are in epoch milliseconds. */
export interface FlowQuery {
  exporterNode: number | string
  /** Leave out for all interfaces of the node. */
  ifIndex?: number
  start: number
  end: number
  /** Leave empty for all DSCP values. */
  dscp?: number[]
  /** Top N entries. Not applicable to the dscp dimension. */
  topN?: number
  /** Adds the traffic outside the top N as "Other". Not applicable to the dscp dimension. */
  includeOther?: boolean
}

/** One direction of one entry, as a rate in bits per second. Egress values are negative. */
export interface FlowRateSeries {
  label: string
  ingress: boolean
  /**
   * The entry (application, conversation, host or DSCP value) of this series, counted from 0 in
   * the order of the response. The In and the Out series of one entry have the same number.
   * "Other" is not an entry and has -1.
   */
  entry: number
  values: (number | null)[]
}

export interface FlowRateData {
  timestamps: number[]
  series: FlowRateSeries[]
}

export type FlowSummaryColumnKind = 'text' | 'bytes'

export interface FlowSummaryColumn {
  /** The row property that holds this column's value. */
  field: string
  header: string
  kind: FlowSummaryColumnKind
}

export interface FlowSummaryTable {
  columns: FlowSummaryColumn[]
  rows: Record<string, number | string>[]
}

/** One link of the Sankey diagram. `from` and `to` are node keys. */
export interface FlowSankeyLink {
  from: string
  to: string
  /** Bytes in both directions. */
  flow: number
}

/**
 * The top conversations as a Sankey diagram with three columns: host, application, host.
 * A node key is unique in the diagram. A host that is in both host columns has two keys and
 * one label.
 */
export interface FlowSankeyData {
  links: FlowSankeyLink[]
  /** Node key to the text shown for the node. */
  labels: Record<string, string>
  /** Node key to its column: 0, 1 or 2. */
  columns: Record<string, number>
  /** The bytes of the conversations in the diagram. */
  shownBytes: number
  /** The bytes of all other conversations, which are not in the diagram. */
  otherBytes: number
}
