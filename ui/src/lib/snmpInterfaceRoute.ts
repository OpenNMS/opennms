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

import { RouteLocationNamedRaw } from 'vue-router'

// The one place that knows the shape of the Vue SNMP Interface route, as ipInterfaceRoute.ts is for
// the IP interface's. The node id is the node page's: a foreign id is resolved and replaced with the
// node id. An interface is named by its ifIndex, which is unique on a node.

export const SNMP_INTERFACE_ROUTE_NAME = 'SNMP Interface Details'
export const SNMP_INTERFACE_PATH = '/node/:id/snmpinterface/:ifIndex'

// The server's ifIndex is a Java int.
const MAX_IF_INDEX = 2147483647

export const snmpInterfaceRoute = (nodeId: string | number, ifIndex: string | number): RouteLocationNamedRaw => ({
  name: SNMP_INTERFACE_ROUTE_NAME,
  params: { id: String(nodeId), ifIndex: String(ifIndex) }
})

/**
 * The ifIndex Capsd stored for an address it could not find in the agent's ifTable. Capsd is gone
 * (removed in 16.0) and nothing writes the value now, but a database from that time can still have
 * it. It is the only negative ifIndex with a meaning.
 */
export const IF_INDEX_NOT_FOUND = -100

export const IF_INDEX_NOT_FOUND_TOOLTIP =
  'No ifIndex: the SNMP agent answered, but this interface was not found in its ifTable.'

/** Whether an interface has an SNMP Interface page to link to. A negative or missing ifIndex has none. */
export const hasSnmpInterfacePage = (ifIndex: number | null | undefined): ifIndex is number =>
  Number.isInteger(ifIndex) && Number(ifIndex) >= 0

/** The ifIndex in a route param, or undefined when the param is not one. 0 is an ifIndex. */
export const parseIfIndex = (value: string): number | undefined => {
  if (!/^\d+$/.test(value)) {
    return undefined
  }

  const ifIndex = Number(value)

  return ifIndex <= MAX_IF_INDEX ? ifIndex : undefined
}
