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

import { RelativeTimeRange, StartEndTime } from '@/types'
import {
  FlowDimension,
  FlowRateData,
  FlowSankeyData,
  FlowSeriesResponse,
  FlowSummaryColumn,
  FlowSummaryResponse,
  FlowSummaryTable,
  FlowView
} from '@/types/flow'
import { DEFAULT_RANGE, RANGE_UNITS, relativeRangeOf, resolveRelativeRange, TIME_RANGE_OPTIONS } from './timeRangeOptions'

// Pure helpers of the Flow Graphs page: its address, its URL state, and the conversion of the
// flow REST API's responses into what the chart and the table show.

/**
 * The views of the page, in the order of the Visualization control. `dimension` is the part of
 * the flow API that gives the data of the view.
 */
export const FLOW_VIEWS: { id: FlowView, label: string, entry: string, dimension: FlowDimension }[] = [
  { id: 'applications', label: 'Applications', entry: 'application', dimension: 'applications' },
  { id: 'conversations', label: 'Conversations', entry: 'conversation', dimension: 'conversations' },
  { id: 'hosts', label: 'Hosts', entry: 'host', dimension: 'hosts' },
  { id: 'dscp', label: 'DSCP', entry: 'DSCP value', dimension: 'dscp' },
  { id: 'paths', label: 'Conversation Paths', entry: 'conversation path', dimension: 'conversations' }
]

/** The interface selection that applies no interface filter. Not a valid ifIndex. */
export const ALL_INTERFACES = -1

export const TOP_N_OPTIONS = [5, 10, 20, 50]
export const DEFAULT_TOP_N = 10

/** The DSCP dimension has no ranking: the API returns every value, and takes no N. */
export const hasTopN = (view: FlowView): boolean => view !== 'dscp'

/** The title of the chart of a view, as the page and a graph collection show it. */
export const flowChartTitle = (view: FlowView, topN: number): string => {
  const suffix = hasTopN(view) ? ` (Top ${topN})` : ''

  return view === 'paths' ?
    `Data Usage by Conversation Path${suffix}` :
    `Throughput by ${FLOW_VIEWS.find(v => v.id === view)?.label ?? view}${suffix}`
}

/**
 * The route hash of the Flow Graphs page for a node, and optionally one of its interfaces.
 * Callers prepend 'ui/' or the base href.
 */
export const flowGraphsHash = (nodeId: number | string, ifIndex?: number): string => {
  const base = `#/flowgraphs/${encodeURIComponent(String(nodeId))}`
  return ifIndex === undefined ? base : `${base}?ifIndex=${ifIndex}`
}

// ---- step ----

/** The width used for the step when the chart has no width yet. */
export const DEFAULT_CHART_WIDTH = 1000

/**
 * The bucket size for a time range: one bucket for each pixel of the width of the chart.
 *
 * This is the rule of the flow datasource of the OpenNMS plugin for Grafana (the time range
 * divided by the "max data points" of the panel, which is its width), with no minimum. Grafana
 * was the only interface to the flow API before this page, so its charts are the reference:
 * the same step gives the same peaks.
 */
export const chooseFlowStep = (startMs: number, endMs: number, chartWidthPx: number): number => {
  const span = Math.max(0, endMs - startMs)
  const width = chartWidthPx > 0 ? Math.floor(chartWidthPx) : DEFAULT_CHART_WIDTH
  return Math.max(1, Math.floor(span / width))
}

// ---- DSCP, ECN, protocol labels ----

const DSCP_NAMES = new Map<number, string>([[1, 'LE'], [46, 'EF']])

for (let c = 0; c <= 7; c++) {
  DSCP_NAMES.set(c * 8, `CS${c}`)
}

for (let c = 1; c <= 4; c++) {
  for (let d = 1; d <= 3; d++) {
    DSCP_NAMES.set(c * 8 + d * 2, `AF${c}${d}`)
  }
}

/** "CS0 (0)", "AF11 (10)", "EF (46)", or the code alone when it has no standard name. */
export const dscpLabel = (code: number | string): string => {
  const value = Number(code)
  const name = Number.isInteger(value) ? DSCP_NAMES.get(value) : undefined
  return name ? `${name} (${value})` : String(code)
}

// The ECN column of a summary, with the text of the flow datasource of the Grafana plugin.
const ECN_LABELS = ['ect / no ce', 'non-ect / no ce', 'ect / ce', 'non-ect / ce']

const PROTOCOL_NAMES: Record<number, string> = { 1: 'ICMP', 2: 'IGMP', 6: 'TCP', 17: 'UDP', 47: 'GRE', 50: 'ESP', 58: 'ICMPv6', 89: 'OSPF', 132: 'SCTP' }

/** The label of the traffic outside the top N, as the API writes it. */
export const OTHER_LABEL = 'Other'

// A conversation is labeled from its parts, so its "Other" series is "Other <-> Other : Other".
const isOtherLabel = (label: string): boolean => label === OTHER_LABEL || label.startsWith(`${OTHER_LABEL} <-> ${OTHER_LABEL}`)

/**
 * Whether the user can choose to include "Other". The DSCP view has no ranking, so it has no
 * "Other". The paths view always shows the total of "Other" as a note, and never in the diagram.
 */
export const hasIncludeOther = (view: FlowView): boolean => view !== 'dscp' && view !== 'paths'

/**
 * Whether a view includes "Other" when the user did not choose. As in the Flow Deep Dive dashboard
 * of the Grafana plugin, only the applications do: a node has few applications, so "Other" is a
 * small part. It has many conversations and hosts, so there "Other" is almost all of the traffic,
 * and the top N cannot be seen next to it.
 */
export const defaultIncludeOther = (view: FlowView): boolean => view === 'applications'

// ---- number formats ----

const SI_PREFIXES = ['', 'k', 'M', 'G', 'T', 'P']

/** A value with a decimal SI prefix and three significant digits: formatSi(1234567, 'b/s') is "1.23 Mb/s". */
export const formatSi = (value: number, unit: string): string => {
  if (!Number.isFinite(value)) {
    return 'N/A'
  }

  let scaled = Math.abs(value)
  let prefix = 0

  while (scaled >= 1000 && prefix < SI_PREFIXES.length - 1) {
    scaled /= 1000
    prefix++
  }

  let rounded = Number(scaled.toPrecision(3))

  // Rounding can reach the next prefix: 999999 is 1 M, not 1000 k.
  if (rounded >= 1000 && prefix < SI_PREFIXES.length - 1) {
    rounded /= 1000
    prefix++
  }

  const digits = String(rounded)
  return `${value < 0 ? '-' : ''}${digits} ${SI_PREFIXES[prefix]}${unit}`
}

/**
 * A byte count as the Flow Deep Dive dashboard of the Grafana plugin shows it in its tables:
 * a decimal SI prefix and two decimals. formatBytes(41951234) is "41.95 MB".
 */
export const formatBytes = (value: number): string => {
  if (!Number.isFinite(value)) {
    return 'N/A'
  }

  let scaled = Math.abs(value)
  let prefix = 0

  // 999.995 and above would show as "1000.00" after rounding.
  while (scaled >= 999.995 && prefix < SI_PREFIXES.length - 1) {
    scaled /= 1000
    prefix++
  }

  return `${value < 0 ? '-' : ''}${scaled.toFixed(2)} ${SI_PREFIXES[prefix]}B`
}

// ---- series ----

const toNumber = (value: number | string | null | undefined): number | null => {
  if (value === null || value === undefined) {
    return null
  }

  const n = Number(value)
  return Number.isFinite(n) ? n : null
}

/**
 * The bucket size of a response. The server uses the requested step, but it returns only the
 * buckets that have data, so the distance between two timestamps can be a multiple of the step.
 * If the timestamps do not fit the requested step, the smallest distance between them is used.
 */
const responseStep = (timestamps: number[], requestedStepMs: number): number => {
  const distances = timestamps.slice(1).map((t, i) => t - timestamps[i]).filter(d => d > 0)

  if (requestedStepMs > 0 && distances.every(d => d % requestedStepMs === 0)) {
    return requestedStepMs
  }

  return distances.length ? Math.min(...distances) : 0
}

/**
 * The series of a response as rates in bits per second, with egress below zero.
 *
 * The timestamps of the result cover the whole requested time range, as the Resource Graphs do.
 * The server returns only the buckets that have data, and it writes "NaN" for a series that has
 * no data in a returned bucket. Between the first and the last returned bucket, such a value is
 * 0: there were flows, and none of this series. With the small buckets this page asks for, a
 * conversation is often in a few separate buckets, and a value between two empty ones cannot be
 * drawn as an area. Before the first and after the last returned bucket the value is null,
 * which the chart shows as empty: nothing says there were flows at all. The buckets are in step
 * with the ones the server returned.
 *
 * Each value in the response is the number of bytes in the bucket that starts at its timestamp.
 * A bucket that ends after the end of the range is incomplete, and its rate would be too low,
 * so it is dropped. A direction with no traffic at all is dropped too: an exporter that reports
 * one direction only would otherwise put a second, flat entry in the legend for every series.
 * A response with no traffic gives no timestamps and no series.
 */
export const toRateData = (response: FlowSeriesResponse, dimension: FlowDimension, requestedStepMs: number): FlowRateData => {
  const returned = response.timestamps ?? []
  const stepMs = responseStep(returned, requestedStepMs)

  if (!(stepMs > 0) || !returned.length) {
    return { timestamps: [], series: [] }
  }

  // The first bucket of the range that is in step with the returned ones.
  const anchor = returned[0]
  const first = anchor - Math.floor((anchor - response.start) / stepMs) * stepMs

  // Where each returned bucket is in the response, by its position in the range. The position
  // is rounded, so a timestamp that is a fraction off its place is not lost.
  const position = (timestamp: number) => Math.round((timestamp - first) / stepMs)
  const indexOf = new Map(returned.map((timestamp, index) => [position(timestamp), index]))
  const firstData = position(anchor)
  const lastData = position(returned[returned.length - 1])

  const kept: { timestamp: number, index: number | undefined, inData: boolean }[] = []

  for (let n = 0; first + (n + 1) * stepMs <= response.end; n++) {
    kept.push({ timestamp: first + n * stepMs, index: indexOf.get(n), inData: n >= firstData && n <= lastData })
  }

  const bitsPerSecond = 8 / (stepMs / 1000)

  const seriesLabel = (label: string): string => {
    if (isOtherLabel(label)) {
      return OTHER_LABEL
    }

    return dimension === 'dscp' ? dscpLabel(label) : label
  }

  // Which entry each column is for. The server makes the label of a conversation from its hosts
  // and its application only, so two conversations that are different in protocol or location
  // have the same label, and a label does not identify an entry. The server writes the columns
  // of one entry together: a column is thus for the entry of the column before it when it has
  // the same label and the other direction, and that entry has one column. Each other column
  // starts a new entry. A second entry with one label gets a count in its label.
  let previous: { raw: string, ingress: boolean, entry: number, label: string, columns: number } | null = null
  let entryCount = 0
  const labelCount = new Map<string, number>()

  const entryOf = (raw: string, ingress: boolean): { entry: number, label: string } => {
    if (raw === OTHER_LABEL) {
      previous = null
      return { entry: -1, label: raw }
    }

    if (previous && previous.raw === raw && previous.ingress !== ingress && previous.columns === 1) {
      previous.columns = 2
      return { entry: previous.entry, label: previous.label }
    }

    const occurrence = labelCount.get(raw) ?? 0
    labelCount.set(raw, occurrence + 1)
    previous = { raw, ingress, entry: entryCount++, label: occurrence ? `${raw} [${occurrence + 1}]` : raw, columns: 1 }

    return { entry: previous.entry, label: previous.label }
  }

  const series = (response.columns ?? [])
    .map((column, columnIndex) => {
      const sign = column.ingress ? 1 : -1
      const values = kept.map(({ index, inData }) => {
        const bytes = index === undefined ? null : toNumber(response.values?.[columnIndex]?.[index])

        if (bytes === null) {
          return inData ? 0 : null
        }

        // `|| 0` so that an egress bucket of zero is 0 and not -0, which a tooltip would show as "-0".
        return bytes * bitsPerSecond * sign || 0
      })

      return { ...entryOf(seriesLabel(column.label), column.ingress), ingress: column.ingress, values }
    })
    .filter(s => s.values.some(value => value !== null && value !== 0))

  return { timestamps: kept.map(({ timestamp }) => timestamp), series }
}

// ---- summary ----

const BYTES_HEADER = /^Bytes (In|Out)$/

// The API has a short name for this column. The table and the CSV file show the full word.
const COLUMN_TITLES: Record<string, string> = {
  'Dest.': 'Destination'
}

/**
 * The summary as table columns and rows, with protocol, DSCP and ECN codes replaced by names.
 * The "Dest." column of the API has the title "Destination".
 * The rows stay in the order of the API. With `withOther` false, an "Other" row is left out:
 * use that only for a summary that was requested with "Other", because an application can also
 * have that name.
 */
export const toSummaryTable = (response: FlowSummaryResponse, withOther = true): FlowSummaryTable => {
  const headers = response.headers ?? []

  const columns: FlowSummaryColumn[] = headers.map((header, index) => ({
    field: `c${index}`,
    header: COLUMN_TITLES[header] ?? header,
    kind: BYTES_HEADER.test(header) ? 'bytes' : 'text'
  }))

  const cell = (header: string, value: number | string | null): number | string => {
    if (BYTES_HEADER.test(header)) {
      return toNumber(value) ?? 0
    }

    if (value === null || value === undefined) {
      return ''
    }

    switch (header) {
      case 'DSCP': return dscpLabel(value)
      case 'ECN': return ECN_LABELS[Number(value)] ?? String(value)
      // The "Other" row of a conversation summary has no protocol, which the API writes as -1.
      case 'Protocol': return Number(value) < 0 ? '' : (PROTOCOL_NAMES[Number(value)] ?? String(value))
      default: return value
    }
  }

  // With includeOther the API always adds an "Other" row, also when there is no other traffic,
  // or no traffic at all. Such a row says nothing, and it would hide the "no flows" message.
  const isEmptyOther = (row: (number | string | null)[]) =>
    row[0] === OTHER_LABEL && headers.every((header, index) => !BYTES_HEADER.test(header) || !toNumber(row[index]))

  // In a conversation summary the first column is the location, and a location can have the
  // name "Other". The "Other" row has that text for its hosts too.
  const source = headers.indexOf('Source')
  const isOther = (row: (number | string | null)[]) => row[0] === OTHER_LABEL && (source < 0 || row[source] === OTHER_LABEL)

  const rows = (response.rows ?? [])
    .filter(row => !isEmptyOther(row) && (withOther || !isOther(row)))
    .map(row => Object.fromEntries(columns.map((column, index) => [column.field, cell(headers[index], row[index])])))

  return { columns, rows }
}

const csvCell = (value: number | string): string => {
  const text = String(value)
  return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

/** The table as CSV. Byte counts are written as plain numbers. */
export const summaryCsv = (table: FlowSummaryTable): string =>
  [
    table.columns.map(column => csvCell(column.header)).join(','),
    ...table.rows.map(row => table.columns.map(column => csvCell(row[column.field])).join(','))
  ].join('\n') + '\n'

// ---- Sankey ----

/** The application of a conversation that the classification engine gave no name. */
const UNKNOWN_APPLICATION = 'Unknown'

/**
 * The conversations of a summary as a Sankey diagram: host, application, host, with the width of
 * a link equal to the bytes in both directions.
 *
 * The two hosts of a conversation are NOT a source and a destination: the server puts them in
 * the order of their addresses as text, and the API calls them "Source" and "Dest.". That order
 * says nothing, so it is not used. The host of a conversation that has the larger data usage in
 * all of the conversations shown is on the left, and the other host is on the right. Flows of
 * one exporter then read from left to right: the few busy hosts, their applications, and the
 * many hosts they talk with. A host can be in both columns.
 *
 * `swapSides` puts the busier host on the right. The data cannot say which side is the source,
 * so the user, who knows the network, chooses the side.
 *
 * The "Other" row has no hosts. Its bytes are returned as `otherBytes` and are not in the links.
 */
export const toSankeyData = (response: FlowSummaryResponse, swapSides = false): FlowSankeyData => {
  const headers = response.headers ?? []
  const column = (header: string) => headers.indexOf(header)
  const [lower, upper, application, bytesIn, bytesOut] = ['Source', 'Dest.', 'Application', 'Bytes In', 'Bytes Out'].map(column)

  const data: FlowSankeyData = { links: [], labels: {}, columns: {}, shownBytes: 0, otherBytes: 0 }

  if (lower < 0 || upper < 0 || application < 0) {
    return data
  }

  const flows = new Map<string, FlowSankeyData['links'][number]>()

  const node = (columnIndex: number, label: string): string => {
    const key = `${columnIndex}:${label}`
    data.labels[key] = label
    data.columns[key] = columnIndex
    return key
  }

  const add = (from: string, to: string, bytes: number) => {
    const key = `${from}\n${to}`
    const link = flows.get(key)

    if (link) {
      link.flow += bytes
    } else {
      flows.set(key, { from, to, flow: bytes })
    }
  }

  const conversations: { hosts: [string, string], application: string, bytes: number }[] = []
  const usage = new Map<string, number>()

  for (const row of response.rows ?? []) {
    const bytes = (toNumber(row[bytesIn]) ?? 0) + (toNumber(row[bytesOut]) ?? 0)

    if (row[0] === OTHER_LABEL && row[lower] === OTHER_LABEL) {
      data.otherBytes += bytes
      continue
    }

    if (!(bytes > 0) || row[lower] === null || row[upper] === null) {
      continue
    }

    const hosts: [string, string] = [String(row[lower]), String(row[upper])]

    for (const host of hosts) {
      usage.set(host, (usage.get(host) ?? 0) + bytes)
    }

    conversations.push({ hosts, application: String(row[application] ?? UNKNOWN_APPLICATION), bytes })
  }

  for (const { hosts, application: name, bytes } of conversations) {
    // With equal usage the hosts stay in the order of the API, so the result does not change between loads.
    const [busier, other] = (usage.get(hosts[1]) ?? 0) > (usage.get(hosts[0]) ?? 0) ? [hosts[1], hosts[0]] : hosts
    const [left, right] = swapSides ? [other, busier] : [busier, other]

    const applicationNode = node(1, name)
    add(node(0, left), applicationNode, bytes)
    add(applicationNode, node(2, right), bytes)
    data.shownBytes += bytes
  }

  data.links = [...flows.values()]
  return data
}

// ---- URL state ----

export interface FlowGraphsState {
  ifIndex: number
  view: FlowView
  topN: number
  includeOther: boolean
  dscp: number[]
  /** Paths view only: the busier host of each conversation is on the right, not on the left. */
  swapSides: boolean
  /** A relative range, or an absolute start and end in unix seconds. */
  time: StartEndTime
}

export type FlowRouteQuery = Record<string, string | (string | null)[] | null | undefined>

const first = (value: string | (string | null)[] | null | undefined): string =>
  (Array.isArray(value) ? value[0] : value) ?? ''

const MAX_RANGE_AMOUNT = 1000
// An ifIndex is a 32-bit integer.
const MAX_IF_INDEX = 2147483647

const asRange = (text: string): RelativeTimeRange | null => {
  const [unit, amount] = text.split(':')
  const n = Number(amount)

  // The limit keeps a value from a hand-made link inside the range of a date.
  return RANGE_UNITS.includes(unit as RelativeTimeRange['unit']) && Number.isInteger(n) && n > 0 && n <= MAX_RANGE_AMOUNT ?
    { unit: unit as RelativeTimeRange['unit'], amount: n } :
    null
}

export const defaultFlowGraphsState = (): FlowGraphsState => ({
  ifIndex: ALL_INTERFACES,
  view: 'applications',
  topN: DEFAULT_TOP_N,
  includeOther: true,
  dscp: [],
  swapSides: false,
  time: resolveRelativeRange(DEFAULT_RANGE)
})

/** The page state of a route query. A missing or invalid value becomes the default. */
export const decodeFlowGraphsState = (query: FlowRouteQuery): FlowGraphsState => {
  const state = defaultFlowGraphsState()

  const ifIndex = first(query.ifIndex)
  if (/^\d+$/.test(ifIndex) && Number(ifIndex) <= MAX_IF_INDEX) {
    state.ifIndex = Number(ifIndex)
  }

  const view = first(query.view)
  if (FLOW_VIEWS.some(v => v.id === view)) {
    state.view = view as FlowView
  }

  const topN = Number(first(query.n))
  if (TOP_N_OPTIONS.includes(topN)) {
    state.topN = topN
  }

  const other = first(query.other)
  state.includeOther = hasIncludeOther(state.view) && (other === '1' || other === '0') ?
    other === '1' :
    defaultIncludeOther(state.view)

  state.dscp = first(query.dscp).split(',')
    .filter(code => /^\d+$/.test(code))
    .map(Number)
    .filter(code => code <= 63)

  state.swapSides = state.view === 'paths' && first(query.swap) === '1'

  const range = asRange(first(query.range))
  const start = Number(first(query.start))
  const end = Number(first(query.end))

  if (range) {
    state.time = resolveRelativeRange(range)
  } else if (Number.isInteger(start) && Number.isInteger(end) && start > 0 && end > start) {
    state.time = { startTime: start, endTime: end, format: 'hours' }
  }

  return state
}

/** The route query of a page state. A value at its default is left out, so the default page has no query. */
export const encodeFlowGraphsState = (state: FlowGraphsState): Record<string, string> => {
  const query: Record<string, string> = {}

  if (state.ifIndex !== ALL_INTERFACES) {
    query.ifIndex = String(state.ifIndex)
  }

  if (state.view !== 'applications') {
    query.view = state.view
  }

  if (state.topN !== DEFAULT_TOP_N) {
    query.n = String(state.topN)
  }

  if (hasIncludeOther(state.view) && state.includeOther !== defaultIncludeOther(state.view)) {
    query.other = state.includeOther ? '1' : '0'
  }

  if (state.dscp.length) {
    query.dscp = state.dscp.join(',')
  }

  if (state.view === 'paths' && state.swapSides) {
    query.swap = '1'
  }

  // A relative range is written as the range, not as the instants it gave when the link was
  // made: "Last day" must still mean the last day when the link is opened next week.
  const range = state.time.range

  if (!range) {
    query.start = String(state.time.startTime)
    query.end = String(state.time.endTime)
  } else if (range.unit !== DEFAULT_RANGE.unit || range.amount !== DEFAULT_RANGE.amount) {
    query.range = `${range.unit}:${range.amount}`
  }

  return query
}

/** What the time range button reads for a time: the label of its preset, or "Custom Time". */
export const timeLabel = (time: StartEndTime): string => {
  const range = time.range

  if (!range) {
    return 'Custom Time'
  }

  const option = TIME_RANGE_OPTIONS.find((o) => {
    const r = relativeRangeOf(o)
    return r?.unit === range.unit && r.amount === range.amount
  })

  return option?.label ?? `Last ${range.amount} ${range.unit}`
}

/** The time as epoch milliseconds for the flow API. A relative range is resolved against the clock now. */
export const resolveFlowWindow = (time: StartEndTime, now: Date = new Date()): { start: number, end: number } => {
  const resolved = time.range ? resolveRelativeRange(time.range, now) : time
  return { start: Number(resolved.startTime) * 1000, end: Number(resolved.endTime) * 1000 }
}
