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

import { ref, watch } from 'vue'
import API from '@/services/index'
import { IpInterface } from '@/types'

/** What the IP Interface page shows for its address: the interface, or why there is none. */
export type IpInterfaceState = 'loading' | 'found' | 'invalid' | 'notFound' | 'error'

/**
 * Loads one interface of a node by its stored address, following both. Nothing is asked until the
 * node id is known (the page sets it once the node route has resolved). Each new fetch clears the
 * interface first, so nothing of the previous one shows while the next loads, and an answer for a
 * node or address the page has since left is dropped.
 */
export const useIpInterfaceDetails = (nodeId: () => string | undefined, ipAddress: () => string) => {
  const ipInterface = ref<IpInterface>()
  const state = ref<IpInterfaceState>('loading')
  // The server's reason for a notFound, when it gives one.
  const notFoundMessage = ref<string>()
  let requestId = 0

  const reload = async () => {
    const id = ++requestId
    const node = nodeId()
    ipInterface.value = undefined
    notFoundMessage.value = undefined
    state.value = 'loading'

    if (!node) {
      return
    }

    const result = await API.getNodeIpInterface(node, ipAddress())

    if (id !== requestId) {
      return
    }

    if (result.kind === 'found') {
      ipInterface.value = result.ipInterface
      state.value = 'found'
    } else if (result.kind === 'notFound') {
      notFoundMessage.value = result.message
      state.value = 'notFound'
    } else {
      state.value = result.kind === 'failed' ? 'error' : result.kind
    }
  }

  watch([nodeId, ipAddress], reload, { immediate: true })

  return { ipInterface, state, notFoundMessage, reload }
}
