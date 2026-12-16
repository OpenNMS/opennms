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

// The one place that knows the shape of the Vue IP Interface routes, as nodeDetailsRoute.ts is for
// the node's. Vue code links with ipInterfaceRoute() through vue-router, which encodes the address
// in the path (a scoped IPv6 address's '%' becomes '%25') and gives it back decoded as the param.
//
// The node id is the node page's: a foreign id is resolved and replaced with the node id. The
// address is the one stored, which for a scoped IPv6 address includes the scope.

export const IP_INTERFACE_ROUTE_NAME = 'IP Interface Details'
export const IP_INTERFACE_LOOKUP_ROUTE_NAME = 'IP Interface Lookup'

// The address names one interface of the node, with one exception: a node can have any number of
// 0.0.0.0 (non-IP) interfaces, and the route, like the REST endpoints it calls, finds the first.
// Links to a 0.0.0.0 interface go to its SNMP interface page by ifIndex instead (noAddressIfIndex
// in components/Nodes/utils.ts).
export const IP_INTERFACE_PATH = '/node/:id/interface/:ip'
// The legacy page's ?ipinterfaceid= form: an interface by its database id, replaced with the
// node-and-address route once it is found.
export const IP_INTERFACE_LOOKUP_PATH = '/interface/:ipInterfaceId'

export const ipInterfaceRoute = (nodeId: string | number, ipAddress: string): RouteLocationNamedRaw => ({
  name: IP_INTERFACE_ROUTE_NAME,
  params: { id: String(nodeId), ip: ipAddress }
})

export const ipInterfaceByIdRoute = (ipInterfaceId: string | number): RouteLocationNamedRaw => ({
  name: IP_INTERFACE_LOOKUP_ROUTE_NAME,
  params: { ipInterfaceId: String(ipInterfaceId) }
})
