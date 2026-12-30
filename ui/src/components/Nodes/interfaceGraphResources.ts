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

import { GraphResource, NodeGraphResources } from '@/types'

// An interface page's Graphs menu: which of the node's resources are this interface's. The
// node's resource tree (/rest/graphs/fornode) gives each child's type only in its id, after the
// parent's: 'node[143].responseTime[10.0.0.1]', or with a foreign id 'node[FS:web-01].…'.

export interface InterfaceGraphResources {
  responseTimeResourceId?: string
  snmpResourceId?: string
}

// The resource type: what follows the parent's id and '.', up to the '[' that opens its name.
const typeOf = (resource: GraphResource): string | undefined => {
  const prefix = `${resource.parentId}.`

  if (!resource.parentId || !resource.id.startsWith(prefix)) {
    return undefined
  }

  const rest = resource.id.slice(prefix.length)
  const bracket = rest.indexOf('[')

  return bracket > 0 ? rest.slice(0, bracket) : undefined
}

/**
 * This interface's resources among the node's: its response time, named by the stored address, and
 * its SNMP interface data, by ifIndex (an external value, as a string). Without an address or an
 * ifIndex, the matching resource is not looked for; a resource the node does not have is left out.
 */
export const findInterfaceGraphResources = (
  resources: NodeGraphResources,
  ipAddress: string | undefined,
  ifIndex?: number
): InterfaceGraphResources => {
  // A resource with no graphs would open an empty view, so it gets no link.
  const children = (resources.resource.children?.resource ?? []).filter(child => child.graphNames?.length)
  const found: InterfaceGraphResources = {}

  if (ipAddress !== undefined) {
    const responseTime = children.find(child => typeOf(child) === 'responseTime' && child.name === ipAddress)

    if (responseTime) {
      found.responseTimeResourceId = responseTime.id
    }
  }

  if (ifIndex !== undefined) {
    const snmp = children.find(child =>
      typeOf(child) === 'interfaceSnmp' && child.externalValueAttributes?.ifIndex === String(ifIndex))

    if (snmp) {
      found.snmpResourceId = snmp.id
    }
  }

  return found
}
