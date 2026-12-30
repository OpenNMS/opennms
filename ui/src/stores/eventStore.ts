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
import { andFilter, eventScopeFilter, RecordScope } from '@/lib/recordScope'
import { useScopedSlices } from '@/stores/scopedSlices'
import { Event, QueryParameters } from '@/types'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'
import { ref } from 'vue'

/**
 * Events in two independent parts:
 *
 * - `events` -- whatever the last unscoped query asked for, for an all-nodes event list.
 * - `scopedEvents` -- pages of one node's events, or of one of its interfaces', keyed by
 *   recordScopeKey, for the Node Details and IP Interface panels (see useScopedSlices).
 *
 * They are kept apart because the store is global and outlives any one page: with a single
 * slice, an event list page and the node page would each leave the other's results behind. The
 * key lets a panel tell its own events from the previous node's, which a failed fetch would
 * otherwise leave on screen.
 */
export const useEventStore = defineStore('eventStore', () => {
  const events = ref([] as Event[])
  const totalCount = ref(0)

  // Monotonic ids sequencing the unscoped requests: a slow response from a superseded request
  // must not land under the current paginator state.
  let eventsRequestId = 0

  const {
    slices: scopedEvents,
    failed: scopedEventsFailed,
    load: getScopedEvents
  } = useScopedSlices<Event>(
    async (scope: RecordScope, queryParameters?: QueryParameters) => {
      const resp = await API.getEvents({ ...queryParameters, _s: andFilter(eventScopeFilter(scope), queryParameters?._s) })

      return resp ? { records: resp.event, totalCount: resp.totalCount } : false
    },
    scope => (scope.ipAddress
      ? `Unable to load events for interface ${scope.ipAddress} of node ${scope.nodeId}`
      : scope.ifIndex !== undefined
        ? `Unable to load events for ifIndex ${scope.ifIndex} of node ${scope.nodeId}`
        : `Unable to load events for node ${scope.nodeId}`)
  )

  const getEvents = async (queryParameters?: QueryParameters): Promise<ValidationResultWithPayload<Event[]>> => {
    const requestId = ++eventsRequestId

    const resp = await API.getEvents(queryParameters)

    if (requestId !== eventsRequestId) {
      return createResultWithPayload(false, 'Superseded by a newer request')
    }

    if (!resp) {
      return createResultWithPayload(false, 'Unable to load events')
    }

    events.value = resp.event
    totalCount.value = resp.totalCount

    return createResultWithPayload(true, '', resp.event)
  }

  return {
    events,
    totalCount,
    scopedEvents,
    scopedEventsFailed,
    getEvents,
    getScopedEvents
  }
})
