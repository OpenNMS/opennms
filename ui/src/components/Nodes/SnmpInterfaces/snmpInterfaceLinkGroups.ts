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

import { compactLinkGroups, DetailsLinkGroup } from '@/components/Nodes/detailsLinkGroups'
import { eventListLink } from '@/lib/linkUtils'
import { graphsLocation } from '@/lib/resourceGraphLinks'

// The SNMP Interface page's menus. Info, Flow Graphs and Delete have no target: the page handles
// them itself. Flow Graphs has none because its URL is looked up only when a user asks for it.

export const SNMP_INTERFACE_INFO_ITEM = 'info'
export const SNMP_INTERFACE_FLOWS_ITEM = 'flow-graphs'
export const SNMP_INTERFACE_DELETE_ITEM = 'delete'

export interface SnmpInterfaceLinkContext {
  nodeId: string
  /** The interface's ifIndex, or undefined when it is not above 0: events and graphs need one. */
  ifIndex?: number
  /** Whether the interface has flow data, in either direction. */
  hasFlows: boolean
  /** Gates the Admin group. */
  isAdmin: boolean
  /** The node's `interfaceSnmp` resource for this ifIndex, when it has one. */
  snmpResourceId?: string
}

/** The page's menus, in order, each with only the items this interface has; empty groups dropped. */
export const createSnmpInterfaceLinkGroups = (context: SnmpInterfaceLinkContext): DetailsLinkGroup[] => {
  const { nodeId, ifIndex, hasFlows, isAdmin, snmpResourceId } = context

  return compactLinkGroups([
    {
      label: 'Inventory',
      items: [{ name: SNMP_INTERFACE_INFO_ITEM, label: 'Info' }]
    },
    {
      label: 'Monitoring',
      items: [
        ifIndex !== undefined && {
          name: 'events-by-ifindex', label: 'View Events by ifIndex', link: eventListLink('', nodeId, { ifIndex })
        }
      ]
    },
    {
      label: 'Graphs',
      items: [
        ifIndex !== undefined && !!snmpResourceId && {
          name: 'snmp-interface', label: 'SNMP Interface Data', to: graphsLocation([snmpResourceId])
        },
        ifIndex !== undefined && hasFlows && { name: SNMP_INTERFACE_FLOWS_ITEM, label: 'Flow Graphs' }
      ]
    },
    {
      label: 'Admin',
      items: [isAdmin && { name: SNMP_INTERFACE_DELETE_ITEM, label: 'Delete' }]
    }
  ])
}
