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

import { ref } from 'vue'
import { RecordScope, recordScopeKey } from '@/lib/recordScope'
import { nodePageOf } from '@/services/serviceHelpers'
import { NodePage, QueryParameters } from '@/types'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'

/** One page of a scope's records, as a store holds it. */
export interface ScopedSlice<T> {
  records: T[]
  totalCount: number
  // The page the slice holds, so a table's paginator can match the rows on screen.
  page: NodePage
}

/** One page of a scope's records and the scope's total, as a fetch answers them. */
export interface ScopedPage<T> {
  records: T[]
  totalCount: number
}

/**
 * Pages of records kept per scope (see RecordScope), for stores whose panels show one node's
 * records, or one interface's: the Node Details panels, and the IP Interface page, which shows two
 * event panels at once. Keyed by recordScopeKey.
 *
 * - A slice is replaced only on success. A failed fetch keeps the slice and marks the scope in
 *   `failed`, until a fetch for it succeeds.
 * - One request counter per scope: a slow answer never overwrites a newer request for its scope,
 *   and a request for one scope never voids another's.
 * - Only the node most recently asked for is kept. An answer for a node the user has moved on from
 *   is dropped, as before, and storing a slice drops the slices of every other node, so the store
 *   stays small. A fetch for a new node clears the other nodes' failures at once.
 */
export const useScopedSlices = <T>(
  fetchPage: (scope: RecordScope, queryParameters?: QueryParameters) => Promise<ScopedPage<T> | false>,
  failureMessage: (scope: RecordScope) => string
) => {
  const slices = ref<Record<string, ScopedSlice<T>>>({})
  const failed = ref<Record<string, boolean>>({})

  const requestIds = new Map<string, number>()
  let latestNodeId: string | undefined

  const ofNode = <V>(record: Record<string, V>, nodeId: string): Record<string, V> =>
    Object.fromEntries(Object.entries(record).filter(([key]) => (JSON.parse(key) as string[])[0] === nodeId))

  const load = async (scope: RecordScope, queryParameters?: QueryParameters): Promise<ValidationResultWithPayload<T[]>> => {
    const key = recordScopeKey(scope)
    const requestId = (requestIds.get(key) ?? 0) + 1
    requestIds.set(key, requestId)

    if (latestNodeId !== scope.nodeId) {
      latestNodeId = scope.nodeId
      failed.value = ofNode(failed.value, scope.nodeId)
    }

    const resp = await fetchPage(scope, queryParameters)

    if (requestIds.get(key) !== requestId || latestNodeId !== scope.nodeId) {
      return createResultWithPayload<T[]>(false, 'Superseded by a newer request')
    }

    if (!resp) {
      failed.value = { ...failed.value, [key]: true }

      return createResultWithPayload<T[]>(false, failureMessage(scope))
    }

    slices.value = {
      ...ofNode(slices.value, scope.nodeId),
      [key]: { records: resp.records, totalCount: resp.totalCount, page: nodePageOf(queryParameters) }
    }

    const { [key]: _done, ...stillFailed } = failed.value
    failed.value = stillFailed

    return createResultWithPayload(true, '', resp.records)
  }

  return { slices, failed, load }
}
