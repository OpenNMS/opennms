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

import { BmpPeer, BmpRoute, BmpRouter } from '@/types/bmp'

const RIB_LABELS: Record<string, string> = {
  'adj-rib-in-pre-policy': 'Adj-RIB-In (pre-policy)',
  'adj-rib-in-post-policy': 'Adj-RIB-In (post-policy)',
  'adj-rib-out-pre-policy': 'Adj-RIB-Out (pre-policy)',
  'adj-rib-out-post-policy': 'Adj-RIB-Out (post-policy)',
  'loc-rib': 'Loc-RIB'
}

export const BMP_RIBS = Object.entries(RIB_LABELS).map(([value, label]) => ({ value, label }))

export const ribLabel = (rib: string) => RIB_LABELS[rib] ?? rib

const SAFI_LABELS: Record<string, string> = {
  'labeled-unicast': 'labeled unicast',
  vpn: 'VPN'
}

/** The RIB of a route, with its address family when that is not plain unicast. */
export const routeRibLabel = (route: Pick<BmpRoute, 'rib' | 'safi'>) =>
  !route.safi || route.safi === 'unicast' ? ribLabel(route.rib) : `${ribLabel(route.rib)}, ${SAFI_LABELS[route.safi] ?? route.safi}`

export const routerLabel = (router: Pick<BmpRouter, 'nodeLabel' | 'name' | 'sourceAddress'>) =>
  router.nodeLabel || router.name || router.sourceAddress

/** A peer by its address, its VRF when it has one, or as the router's own table. */
export const peerLabel = (peer: Pick<BmpPeer, 'type' | 'address' | 'distinguisher' | 'tableName'>) => {
  if (peer.type === 'loc-rib') {
    return peer.tableName ? `Loc-RIB (${peer.tableName})` : 'Loc-RIB'
  }

  return peer.distinguisher ? `${peer.address} (${peer.distinguisher})` : peer.address ?? ''
}

export const asLabel = (asn: number | null, name: string | null) => {
  if (asn === null || asn === undefined) {
    return ''
  }

  return name ? `AS${asn} ${name}` : `AS${asn}`
}

export const formatBmpTime = (millis: number | null) => (millis ? new Date(millis).toLocaleString() : '')

// A message the server gave with a 400 is about the input and worth showing as it is
export const bmpErrorMessage = (error: unknown, fallback: string) => {
  const response = (error as { response?: { status?: number, data?: unknown }})?.response

  if (response?.status === 400 && typeof response.data === 'string' && response.data) {
    return response.data
  }

  if (response?.status === 503) {
    return 'The BMP store is not available.'
  }

  return fallback
}
