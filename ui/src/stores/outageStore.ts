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

import { defineStore } from 'pinia'
import API from '@/services'
import { RecordScope } from '@/lib/recordScope'
import { useScopedSlices } from '@/stores/scopedSlices'
import { Outage, QueryParameters } from '@/types'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'
import { ref } from 'vue'

/**
 * Service outages in two independent parts, for the same reasons as the event store:
 *
 * - `outages` -- whatever the last unscoped query asked for, for an all-nodes outage list.
 * - `scopedOutages` -- pages of one node's recent outages, or one interface's (lost in the last
 *   week or still open, perspective outages left out, as the legacy Recent Outages panel showed),
 *   keyed by recordScopeKey (see useScopedSlices).
 *
 * Both come from v2 `/outages`, so `totalCount` is the number of matches in either.
 *
 * Not to be confused with scheduled outages (planned maintenance windows), which have their own
 * store. The dashboard's Outages panel calls the service directly and keeps its data out of here.
 */
export const useOutageStore = defineStore('outageStore', () => {
  const outages = ref([] as Outage[])
  const totalCount = ref(0)

  // See the event store.
  let outagesRequestId = 0

  const {
    slices: scopedOutages,
    failed: scopedOutagesFailed,
    load: getScopedOutages
  } = useScopedSlices<Outage>(
    async (scope: RecordScope, queryParameters?: QueryParameters) => {
      const resp = await API.getNodeOutages(scope, queryParameters)

      return resp ? { records: resp.outage, totalCount: resp.totalCount } : false
    },
    scope => (scope.ipAddress
      ? `Unable to load outages for interface ${scope.ipAddress} of node ${scope.nodeId}`
      : `Unable to load outages for node ${scope.nodeId}`)
  )

  const getOutages = async (queryParameters?: QueryParameters): Promise<ValidationResultWithPayload<Outage[]>> => {
    const requestId = ++outagesRequestId

    const resp = await API.getOutages(queryParameters)

    if (requestId !== outagesRequestId) {
      return createResultWithPayload(false, 'Superseded by a newer request')
    }

    if (!resp) {
      return createResultWithPayload(false, 'Unable to load outages')
    }

    outages.value = resp.outage
    totalCount.value = resp.totalCount

    return createResultWithPayload(true, '', resp.outage)
  }

  return {
    outages,
    totalCount,
    scopedOutages,
    scopedOutagesFailed,
    getOutages,
    getScopedOutages
  }
})
