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

import { encodeFiqlValue } from '@/lib/fiql'

/**
 * What a Node Details or IP Interface records panel shows: one node's records, or those of one of
 * its interfaces, by address or by ifIndex.
 */
export interface RecordScope {
  nodeId: string
  ipAddress?: string
  ifIndex?: number
}

/** A key for the scope's slice in a store: the same for the same scope, different for any other. */
export const recordScopeKey = (scope: RecordScope): string =>
  JSON.stringify([scope.nodeId, scope.ipAddress ?? null, scope.ifIndex ?? null])

/**
 * The v2 /events filter for a scope. The address is the interface's stored form, scope included,
 * encoded as a FIQL value. (`ipAddr` goes through IPLIKE on the server, which does not match a
 * scoped IPv6 address: a known gap, see the IP Interface design.)
 */
export const eventScopeFilter = (scope: RecordScope): string => {
  const clauses = [`node.id==${scope.nodeId}`]

  if (scope.ipAddress) {
    clauses.push(`ipAddr==${encodeFiqlValue(scope.ipAddress)}`)
  }

  if (scope.ifIndex !== undefined) {
    clauses.push(`ifIndex==${scope.ifIndex}`)
  }

  return clauses.join(';')
}

/** The v2 /outages filter for a scope. Outages have no ifIndex, only the interface's address. */
export const outageScopeFilter = (scope: RecordScope): string =>
  scope.ipAddress
    ? `node.id==${scope.nodeId};ipInterface.ipAddress==${encodeFiqlValue(scope.ipAddress)}`
    : `node.id==${scope.nodeId}`

/** A scope filter ANDed with the caller's own `_s`, if any. */
export const andFilter = (scopeFilter: string, callerFilter?: string): string =>
  callerFilter ? `${scopeFilter};(${callerFilter})` : scopeFilter
