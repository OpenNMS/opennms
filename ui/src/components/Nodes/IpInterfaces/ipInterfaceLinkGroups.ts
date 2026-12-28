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
import { NO_ADDRESS } from '@/components/Nodes/utils'
import { eventListLink } from '@/lib/linkUtils'
import { graphsLocation } from '@/lib/resourceGraphLinks'

// The IP Interface page's menus. Info and Delete have no target: the page handles them itself.

export const IP_INTERFACE_INFO_ITEM = 'info'
export const IP_INTERFACE_DELETE_ITEM = 'delete'

export interface IpInterfaceLinkContext {
  nodeId: string
  /** The address as stored, which for a scoped IPv6 address includes the scope. */
  ipAddress: string
  /** The interface's ifIndex, or undefined when it has no valid one. */
  ifIndex?: number
  // Gates the Admin group, which the server refuses to anyone but ROLE_ADMIN: rescan.jsp has an
  // intercept-url rule of its own, the outage editor is under /admin/**, and the delete is the v1
  // DELETE, admin-only too.
  isAdmin: boolean
  /** The node's `responseTime` resource for this address, when it has one. */
  responseTimeResourceId?: string
  /** The node's `interfaceSnmp` resource for this ifIndex, when it has one. */
  snmpResourceId?: string
}

/** The page's menus, in order, each with only the items this interface has; empty groups dropped. */
export const createIpInterfaceLinkGroups = (context: IpInterfaceLinkContext): DetailsLinkGroup[] => {
  const { nodeId, ipAddress, ifIndex, isAdmin, responseTimeResourceId, snmpResourceId } = context
  const ip = encodeURIComponent(ipAddress)

  return compactLinkGroups([
    {
      label: 'Inventory',
      items: [
        { name: IP_INTERFACE_INFO_ITEM, label: 'Info' },
        { name: 'metadata', label: 'Metadata', link: `element/interface-metadata.jsp?node=${nodeId}&ipAddr=${ip}` }
      ]
    },
    {
      label: 'Monitoring',
      items: [
        ipAddress !== NO_ADDRESS && {
          name: 'events-by-ip', label: 'View Events by IP Address', link: eventListLink('', nodeId, { ipAddress })
        },
        ifIndex !== undefined && {
          name: 'events-by-ifindex', label: 'View Events by ifIndex', link: eventListLink('', nodeId, { ifIndex })
        }
      ]
    },
    {
      label: 'Graphs',
      items: [
        !!responseTimeResourceId && {
          name: 'response-time', label: 'Response Time', to: graphsLocation([responseTimeResourceId])
        },
        !!snmpResourceId && {
          name: 'snmp-interface', label: 'SNMP Interface Data', to: graphsLocation([snmpResourceId])
        }
      ]
    },
    {
      label: 'Admin',
      items: isAdmin
        ? [
          // Not for 0.0.0.0: the DELETE names the interface by address, and Provisiond's lookup by
          // node and address fails when the node has several 0.0.0.0 interfaces, after the REST
          // call has already answered 202, so nothing would be deleted and nothing would say so.
          ipAddress !== NO_ADDRESS && { name: IP_INTERFACE_DELETE_ITEM, label: 'Delete' },
          { name: 'rescan', label: 'Rescan', link: `element/rescan.jsp?node=${nodeId}&ipaddr=${ip}` },
          {
            name: 'schedule-outage',
            label: 'Schedule Outage',
            link: `admin/sched-outages/editoutage.jsp?newName=${ip}&addNew=true&ipAddr=${ip}`
          }
        ]
        : []
    }
  ])
}
