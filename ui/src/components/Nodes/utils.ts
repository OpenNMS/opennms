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

import {
  Node,
  NodeColumnSelectionItem,
  SnmpIfStatus,
  SnmpInterface
} from '@/types'
import type { OnmsTagSeverity } from '@opennms/onms-ui'
import { RouteLocationNamedRaw } from 'vue-router'
import { encodeFiqlPattern } from '@/lib/fiql'
import { ipInterfaceByIdRoute, ipInterfaceRoute } from '@/lib/ipInterfaceRoute'
import { isNumber } from '@/lib/utils'
import { normalizeMacSearch } from '@/lib/macAddress'
import { IF_INDEX_NOT_FOUND } from '@/lib/snmpInterfaceRoute'
import type { InterfaceListMode } from './hooks/useInterfaceListing'

/**
 * Construct an array of Feather Table CSS classes for the given configured node table columns.
 * These start with 't', then ('l', 'r', 'c') for (left, right, center), then the 1 based column index.
 * e.g. 'tl1': left-align 1st column
 * 'tr7': right-align 7th colunn
 */
export const getTableCssClasses = (columns: NodeColumnSelectionItem[]) => {
  const classes: string[] = columns.filter(col => col.selected).map((col, i) => {
    let t = 'tl'

    if (col.id === 'flows') {
      t = 'tc'
    }

    // +2 : one since Feather table column classes are 1-based, one for the first action column which isn't in 'columns'
    return `${t}${i + 2}`
  })

  // add 'action' column
  return ['tl1', ...classes]
}

export const hasIngressFlow = (node: Node) => {
  return node.lastIngressFlow && isNumber(node.lastIngressFlow)
}

export const hasEgressFlow = (node: Node) => {
  return node.lastEgressFlow && isNumber(node.lastEgressFlow)
}

// How old a node's last flow may be and still count, matching the server's default for
// org.opennms.features.telemetry.maxFlowAgeSeconds (7 days).
export const MAX_FLOW_AGE_MS = 7 * 24 * 60 * 60 * 1000

const isRecentFlow = (lastFlow: unknown, now: number) =>
  isNumber(lastFlow) && lastFlow > 0 && now - lastFlow < MAX_FLOW_AGE_MS

/**
 * Whether the node has flow data, as the legacy node page's "flow data" badge decided it: a flow
 * in either direction within the last 7 days. This mirrors OnmsNode.getHasFlows, which the REST
 * payload does not carry, with the server's default settings; it will disagree only where an
 * admin changed maxFlowAgeSeconds or set ingressAndEgressRequired.
 */
export const hasRecentFlows = (node: Node, now = Date.now()): boolean =>
  isRecentFlow(node.lastIngressFlow, now) || isRecentFlow(node.lastEgressFlow, now)

export const getNodeStatusString = (node: Node) => {
  const status = (node?.type ?? ' ').toUpperCase()

  if (status.length === 0) {
    return 'Unknown'
  }

  const firstChar = status.charAt(0)

  switch (firstChar) {
    case 'A':
      return 'Active'
    case 'D':
      return 'Deleted'
    default:
      return 'Unknown'
  }
}

// Build the FIQL narrowing expression passed to nodeStore.getSnmpInterfacesForNodes so we only
// fetch the SNMP interfaces relevant to the active maclike/snmpParm mode (see
// getNodeSnmpInterfaceQuery). The narrowing must return every interface that the client-side match
// (useInterfaceListing.ts's matchesSnmpParm) accepts. It does: both treat '*' as a wildcard and
// every other character as literal, and both ignore case (ilike, see SnmpInterfaceRestService).
// encodeFiqlPattern keeps '*' and encodes the FIQL characters (',' ';' '(' ')') and the URL
// characters ('&' '#' '+' space). The node.id scoping limits the fetch to the current page, and
// the client-side match then applies the exact contains/equals rule.
export const buildSnmpNarrowing = (mode: InterfaceListMode): string | undefined => {
  if (mode.mode === 'maclike') {
    // normalizeMacSearch strips every non-hex character, so the value needs no encoding.
    return `physAddr==*${normalizeMacSearch(mode.mac)}*`
  }

  if (mode.mode === 'snmpParm') {
    return `${mode.attr}==*${encodeFiqlPattern(mode.value)}*`
  }

  return undefined
}

const SNMP_IF_STATUS_LABELS: Record<SnmpIfStatus, string> = {
  [SnmpIfStatus.UP]: 'Up',
  [SnmpIfStatus.DOWN]: 'Down',
  [SnmpIfStatus.TESTING]: 'Testing',
  [SnmpIfStatus.UNKNOWN]: 'Unknown',
  [SnmpIfStatus.DORMANT]: 'Dormant',
  [SnmpIfStatus.NOT_PRESENT]: 'Not Present',
  [SnmpIfStatus.LOWER_LAYER_DOWN]: 'Lower Layer Down'
}

export type SnmpInterfaceStatus = 'UP' | 'DOWN' | 'DISABLED' | 'TESTING' | 'UNKNOWN'

/**
 * Status shown in the SNMP interfaces table.
 *
 * This is deliberately finer-grained than the legacy node page's AngularJS interfaces table, which
 * had only up / down / unknown and folded every non-up ifAdminStatus into 'unknown'. An
 * interface that is administratively down was deliberately turned off, and one under test is
 * mid-change; neither is unknown, and neither is a fault. Separating them leaves UNKNOWN meaning
 * what it says: the agent gave us no ifAdminStatus, or one outside the MIB's range.
 *
 * ifAdminStatus decides first, since it says what the interface is being ASKED to do. Note the
 * label for that case is DISABLED rather than the MIB's own 'down', so it cannot be misread as
 * the operational down that DOWN means here:
 *   down     -> DISABLED, whatever it is operationally
 *   testing  -> TESTING
 *   up       -> ifOperStatus decides: up -> UP, testing -> TESTING, anything else -> DOWN
 *   missing  -> UNKNOWN
 *
 * Note this is NOT the isManaged/isDown rule the JSP applies to IP interfaces -- SNMP
 * interfaces carry neither field.
 */
export const snmpInterfaceStatus = (snmpInterface: SnmpInterface): SnmpInterfaceStatus => {
  const { ifAdminStatus, ifOperStatus } = snmpInterface

  if (ifAdminStatus === SnmpIfStatus.DOWN) {
    return 'DISABLED'
  }

  if (ifAdminStatus === SnmpIfStatus.TESTING) {
    return 'TESTING'
  }

  if (ifAdminStatus !== SnmpIfStatus.UP) {
    return 'UNKNOWN'
  }

  // Meant to be up, so what it is actually doing decides. Testing is called out rather than
  // lumped in with down: the interface is mid-change, not broken.
  if (ifOperStatus === SnmpIfStatus.TESTING) {
    return 'TESTING'
  }

  return ifOperStatus === SnmpIfStatus.UP ? 'UP' : 'DOWN'
}

// DISABLED is a warning rather than a danger: the interface is down because somebody turned it
// off, which is not a fault. TESTING is informational for the same reason -- mid-change.
export const snmpInterfaceStatusSeverity: Record<SnmpInterfaceStatus, OnmsTagSeverity> = {
  UP: 'success',
  DOWN: 'danger',
  DISABLED: 'warn',
  TESTING: 'info',
  UNKNOWN: 'info'
}

/**
 * The snmpinterface.snmpPollFlag codes, as the legacy SNMP interface page words them. A code other
 * than 'P' or 'I', or none, is an interface that SNMP polling does not cover.
 */
export const snmpPollingStatus = (pollFlag?: string | null): string => {
  switch (pollFlag) {
    case 'P':
      return 'Polled'
    case 'I':
      return 'Not Polled'
    default:
      return 'Not Monitored'
  }
}

/**
 * One IF-MIB status as '<value> (<label>)', e.g. '5 (Dormant)'.
 *
 * A value outside the MIB's range is shown bare rather than guessed at -- an
 * agent reporting 9 is telling us something, and labelling it 'Unknown' would
 * conflate it with ifOperStatus 4, which means exactly that. An interface the
 * poller has not reached yet carries no status at all.
 */
export const snmpIfStatusText = (status: number | undefined | null) => {
  if (status === undefined || status === null) {
    return 'N/A'
  }

  const label = SNMP_IF_STATUS_LABELS[status as SnmpIfStatus]

  return label ? `${status} (${label})` : `${status}`
}

/** Tooltip behind the status tag: the two raw IF-MIB statuses the status is derived from. */
export const snmpInterfaceStatusTooltip = (snmpInterface: SnmpInterface) =>
  [
    `Admin Status: ${snmpIfStatusText(snmpInterface.ifAdminStatus)}`,
    `Operational Status: ${snmpIfStatusText(snmpInterface.ifOperStatus)}`
  ].join('\n')

/**
 * The address a non-IP interface is stored as. The events for it are not one interface's, and a
 * node can have any number of such interfaces (the schema's unique index on node and address leaves
 * 0.0.0.0 out), so the address alone names none of them.
 */
export const NO_ADDRESS = '0.0.0.0'

/** An ifIndex as the REST API gives it (a number or a string), when it is a positive integer. */
export const validIfIndex = (value: unknown): number | undefined => {
  const ifIndex = Number(value)

  return Number.isInteger(ifIndex) && ifIndex > 0 ? ifIndex : undefined
}

/** Whether an ifIndex, as the REST API gives it, is the code for "not in the agent's ifTable". */
export const isIfIndexNotFound = (value: unknown): boolean => Number(value) === IF_INDEX_NOT_FOUND

/**
 * The ifIndex to link a 0.0.0.0 interface by, or undefined for an interface with a real address or
 * without a valid ifIndex. An address URL cannot pick one of a node's 0.0.0.0 interfaces, so links
 * to one go to its SNMP interface page instead, which the ifIndex names exactly.
 */
export const noAddressIfIndex = (ipAddress: string, ifIndex: unknown): number | undefined =>
  (ipAddress === NO_ADDRESS ? validIfIndex(ifIndex) : undefined)

/**
 * The route to an interface's page, for a row that has the interface's database id but not its
 * ifIndex (an outage, an availability group): by address, or for a 0.0.0.0 interface by its id, as
 * the address names none of the node's 0.0.0.0 interfaces. The by-id page then sends it to its SNMP
 * interface page. Undefined without an address, or for a 0.0.0.0 interface without an id.
 */
export const ipInterfaceRouteWithId = (
  nodeId: string | number,
  ipAddress: string | null | undefined,
  ipInterfaceId: number | string | null | undefined
): RouteLocationNamedRaw | undefined => {
  if (!ipAddress) {
    return undefined
  }
  if (ipAddress !== NO_ADDRESS) {
    return ipInterfaceRoute(nodeId, ipAddress)
  }

  return ipInterfaceId !== null && ipInterfaceId !== undefined && ipInterfaceId !== ''
    ? ipInterfaceByIdRoute(ipInterfaceId)
    : undefined
}

/**
 * The ipinterface.isManaged codes, spelled out. This is now the only place in the product that
 * turns these codes into words (the labels came from ElementUtil's map for the legacy interface
 * page, removed with that page) -- the column is an unconstrained char(1) with no enum behind it,
 * and OnmsIpInterface.isManaged() treats everything that is not 'M' as unmanaged.
 *
 * Who writes what: 'M' provisiond and the admin Manage action; 'U' a scan that found the
 * interface at status 3; 'F' the admin Unmanage action, an operator's explicit choice, which is
 * what separates it from 'U'; 'D' a soft delete, removed later by the nightly vacuum; 'N' is
 * read-only legacy, written by nothing in the tree today.
 *
 * 'A' is the odd one. It is the ifservices code for Managed, and it appears in an ipinterface
 * query (GetInterfacesServlet) that looks copy-pasted
 * from the service one, so nothing should ever write it here. It is listed rather than left to
 * the fallback below only to record that it is reachable and that we know it is wrong.
 */
export const IP_INTERFACE_STATUS_LABELS: Record<string, string> = {
  M: 'Managed',
  U: 'Unmanaged',
  F: 'Forced Unmanaged',
  N: 'Not Monitored',
  D: 'Deleted',
  A: 'Unknown (A)'
}

/**
 * The label for one isManaged code. An unrecognised code reads 'Unknown (X)' rather than
 * rendering blank the way the JSP does -- ElementUtil returns null for anything not in its map,
 * and a column that is empty for a code nobody has seen before hides the surprise instead of
 * showing it.
 */
export const ipInterfaceStatus = (isManaged?: string | null) => {
  if (!isManaged) {
    return 'Unknown'
  }

  return IP_INTERFACE_STATUS_LABELS[isManaged] ?? `Unknown (${isManaged})`
}

/**
 * The ifservices status codes, as the legacy availability box worded them. Only 'A' has a figure;
 * every other code is a reason there is none.
 *
 * The source of truth is OnmsMonitoredService.STATUS_MAP (opennms-model). Keep these in step with it.
 */
export const MONITORED_SERVICE_STATUS_LABELS: Record<string, string> = {
  A: 'Managed',
  U: 'Unmanaged',
  D: 'Deleted',
  F: 'Forced Unmanaged',
  N: 'Not Monitored',
  R: 'Rescan to Resume',
  S: 'Rescan to Suspend',
  X: 'Remotely Monitored'
}

/** The label for one ifservices status code; an unrecognised code reads 'Unknown (X)' as above. */
export const monitoredServiceStatus = (code?: string | null) => {
  if (!code) {
    return 'Unknown'
  }

  return MONITORED_SERVICE_STATUS_LABELS[code] ?? `Unknown (${code})`
}

/**
 * Which directions of flow data an interface carries, as a label that doubles as the Flows
 * column's sort key -- '' (none) < 'Egress' < 'Ingress' < 'Ingress/Egress' sorts the interfaces
 * with flows together at one end, which is the point of sorting that column.
 *
 * Derived entirely from the row: whether flows exist is a property of the interface, and needs
 * none of the per-interface requests that resolving a flow graph URL does.
 */
export type SnmpInterfaceFlows = '' | 'Ingress' | 'Egress' | 'Ingress/Egress'

export const snmpInterfaceFlows = (snmpInterface: SnmpInterface): SnmpInterfaceFlows => {
  const { hasIngressFlows, hasEgressFlows } = snmpInterface

  if (hasIngressFlows && hasEgressFlows) {
    return 'Ingress/Egress'
  }

  if (hasIngressFlows) {
    return 'Ingress'
  }

  return hasEgressFlows ? 'Egress' : ''
}

// Spelled out rather than built from the label above: the two-direction case reads
// 'Ingress/egress', which no capitalisation rule applied to 'Ingress/Egress' would produce.
const FLOWS_TOOLTIPS: Record<SnmpInterfaceFlows, string> = {
  '': '',
  Ingress: 'Ingress flow data available',
  Egress: 'Egress flow data available',
  'Ingress/Egress': 'Ingress/egress flow data available'
}

/** Tooltip behind each flow tag. Both tags on a row carry the same text. */
export const snmpInterfaceFlowsTooltip = (snmpInterface: SnmpInterface) =>
  FLOWS_TOOLTIPS[snmpInterfaceFlows(snmpInterface)]

/** Tooltip behind the button that opens the external flow graphs. */
export const snmpInterfaceFlowGraphsTooltip = (snmpInterface: SnmpInterface) => {
  const flows = snmpInterfaceFlows(snmpInterface)

  return flows ? `View ${flows} flow graphs.` : ''
}

/**
 * Case-insensitive "does any of these values contain the term" match, for the client-side table
 * filters. `term` is expected already trimmed and lowercased (useDebouncedSearch does it once).
 *
 * Absent values simply do not match -- the tables render those cells as 'N/A', but matching that
 * placeholder would make 'a' pick up every row with a missing field.
 */
export const matchesSearchTerm = (term: string, values: Array<string | number | null | undefined>) => {
  if (!term) {
    return true
  }

  return values.some(value =>
    value !== null && value !== undefined && String(value).toLowerCase().includes(term))
}

// Thresholds and unit names from SIUtils.getHumanReadableIfSpeed
// (opennms-util/src/main/java/org/opennms/core/utils/SIUtils.java), which is the platform's
// canonical rendering of an ifSpeed. Decimal, not binary: a megabit is 1000000 bits.
const IF_SPEED_UNITS = [
  { divisor: 1000000000, units: 'Gbps' },
  { divisor: 1000000, units: 'Mbps' },
  { divisor: 1000, units: 'kbps' }
]

/**
 * An ifSpeed in bits per second as a readable string -- '100 Mbps', '2.5 Gbps', '0 bps'.
 *
 * Follows SIUtils.getHumanReadableIfSpeed: an exact multiple of the unit prints with no decimals
 * at all (DecimalFormat "0"), anything else with one to three (DecimalFormat "0.0##"), and
 * grouping is off in both, so a very large value reads '5000 Gbps' rather than '5,000 Gbps'.
 *
 * This is display only. The column still sorts on the raw number, since sorting these strings
 * would put '1 Gbps' before '100 Mbps'.
 */
export const formatIfSpeed = (ifSpeed: number | null | undefined) => {
  if (ifSpeed === null || ifSpeed === undefined) {
    return 'N/A'
  }

  for (const { divisor, units } of IF_SPEED_UNITS) {
    if (ifSpeed >= divisor) {
      const scaled = ifSpeed / divisor

      const text = ifSpeed % divisor === 0
        ? String(scaled)
        : scaled.toLocaleString('en-US', {
          minimumFractionDigits: 1,
          maximumFractionDigits: 3,
          useGrouping: false
        })

      return `${text} ${units}`
    }
  }

  return `${ifSpeed} bps`
}
