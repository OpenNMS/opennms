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

// What /api/v2/bmp returns. Times are milliseconds since the epoch.

export interface BmpSummary {
  routers: number
  routersConnected: number
  peers: number
  peersUp: number
  /** The database's estimate: counting the routes is expensive. */
  routes: number
  pathAttributes: number
}

export interface BmpRouter {
  id: number
  location: string
  sourceAddress: string
  bgpId: string | null
  nodeId: number | null
  nodeLabel: string | null
  name: string | null
  description: string | null
  systemId: string | null
  connected: boolean
  connectedAt: number | null
  disconnectedAt: number | null
  termReason: string | null
  lastSeen: number | null
  peers: number
  peersUp: number
}

export type BmpPeerType = 'global' | 'rd' | 'local' | 'loc-rib'

export interface BmpPeer {
  id: number
  routerId: number
  routerName: string | null
  nodeId: number | null
  nodeLabel: string | null
  type: BmpPeerType
  distinguisher: string | null
  /** Null for the Loc-RIB, which is the router's own table. */
  address: string | null
  asn: number | null
  asName: string | null
  bgpId: string | null
  hostname: string | null
  tableName: string | null
  localAddress: string | null
  localAsn: number | null
  up: boolean
  lastUp: number | null
  lastDown: number | null
  downReason: string | null
  peerNodeId: number | null
  peerNodeLabel: string | null
  capabilitiesSent: string | null
  capabilitiesReceived: string | null
  /** Routes per RIB, only when a single peer is read. */
  routes: Record<string, number> | null
}

export type BmpRpkiState = 'valid' | 'invalid' | 'not-found'

export interface BmpRoute {
  peerId: number
  peerAddress: string | null
  peerAsn: number | null
  routerId: number
  routerName: string | null
  nodeId: number | null
  rib: string
  /** The address family the route was sent in: unicast, labeled-unicast or vpn. */
  safi: string
  distinguisher: string | null
  prefix: string
  pathId: number
  labels: string | null
  /** When the route was last announced, or in the history when it changed. */
  updated: number | null
  /** Only in the history. */
  withdrawn: boolean | null
  origin: string | null
  asPath: string | null
  asPathLength: number | null
  originAs: number | null
  originAsName: string | null
  nextHop: string | null
  med: number | null
  localPref: number | null
  communities: string | null
  extCommunities: string | null
  largeCommunities: string | null
  rpki: BmpRpkiState | null
}

export type BmpRouteMatch = 'covering' | 'exact' | 'more-specific'

export interface BmpRouteQuery {
  prefix?: string
  match?: BmpRouteMatch
  peerId?: number
  routerId?: number
  nodeId?: number
  rib?: string
  originAs?: number
  pathAs?: number
  from?: number
  to?: number
  limit?: number
  offset?: number
}

export type BmpChurnBy = 'prefix' | 'origin-as' | 'peer'

export interface BmpChurn {
  key: string
  label: string | null
  changes: number
  withdrawals: number
}

/** An entry of an address family that is not made of prefixes, such as an EVPN route. */
export interface BmpFamilyEntry {
  peerId: number
  peerAddress: string | null
  peerAsn: number | null
  routerId: number
  routerName: string | null
  nodeId: number | null
  rib: string
  family: string
  pathId: number
  updated: number | null
  /** The fields of the entry, by the names its family gives them */
  data: Record<string, string | number | boolean>
  /** The node the entry itself is about, when the query asked for it */
  entryNodeId: number | null
  entryNodeLabel: string | null
  origin: string | null
  asPath: string | null
  nextHop: string | null
  med: number | null
  localPref: number | null
  communities: string | null
  extCommunities: string | null
  largeCommunities: string | null
}

export interface BmpFamilyQuery {
  peerId?: number
  routerId?: number
  nodeId?: number
  rib?: string
  /** Fields that may hold an address of the device an entry is about, separated by commas */
  nodeBy?: string
  limit?: number
  offset?: number
  /** Any other name is a field the entries must have with this value */
  [field: string]: string | number | undefined
}
