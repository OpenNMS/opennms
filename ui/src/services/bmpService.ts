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

import { v2 } from './axiosInstances'
import { BmpChurn, BmpChurnBy, BmpFamilyEntry, BmpFamilyQuery, BmpPeer, BmpRoute, BmpRouteQuery, BmpRouter, BmpSummary } from '@/types/bmp'

const endpoint = '/bmp'

// Unset filters are left out of the query instead of being sent empty
const params = (values: object) =>
  Object.fromEntries(Object.entries(values).filter(([, value]) => value !== undefined && value !== null && value !== ''))

export const getBmpSummary = async () => (await v2.get<BmpSummary>(`${endpoint}/summary`)).data

export const getBmpRouters = async (query: { nodeId?: number, limit?: number, offset?: number } = {}) =>
  (await v2.get<BmpRouter[]>(`${endpoint}/routers`, { params: params(query) })).data ?? []

export const getBmpPeers = async (query: { routerId?: number, nodeId?: number, asn?: number, up?: boolean, limit?: number, offset?: number } = {}) =>
  (await v2.get<BmpPeer[]>(`${endpoint}/peers`, { params: params(query) })).data ?? []

export const getBmpPeer = async (id: number) => (await v2.get<BmpPeer>(`${endpoint}/peers/${id}`)).data

export const getBmpRoutes = async (query: BmpRouteQuery) =>
  (await v2.get<BmpRoute[]>(`${endpoint}/routes`, { params: params(query) })).data ?? []

export const getBmpRouteHistory = async (query: BmpRouteQuery) =>
  (await v2.get<BmpRoute[]>(`${endpoint}/routes/history`, { params: params(query) })).data ?? []

export const getBmpChurn = async (by: BmpChurnBy, windowSeconds: number, limit = 20) =>
  (await v2.get<BmpChurn[]>(`${endpoint}/routes/churn`, { params: { by, window: windowSeconds, limit }})).data ?? []

/** The number of entries of each address family that is not made of prefixes. */
export const getBmpFamilies = async () => (await v2.get<Record<string, number>>(`${endpoint}/families`)).data ?? {}

export const getBmpFamilyEntries = async (family: string, query: BmpFamilyQuery = {}) =>
  (await v2.get<BmpFamilyEntry[]>(`${endpoint}/families/${encodeURIComponent(family)}`, { params: params(query) })).data ?? []
