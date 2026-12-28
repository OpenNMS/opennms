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
import { parseIfIndex } from '@/lib/snmpInterfaceRoute'
import API from '@/services/index'
import { SnmpInterface } from '@/types'

/** What the SNMP Interface page shows for its ifIndex: the interface, or why there is none. */
export type SnmpInterfaceState = 'loading' | 'found' | 'invalid' | 'notFound' | 'error'

/**
 * Loads one SNMP interface of a node by its ifIndex, following both. Nothing is asked until the
 * node id is known (the page sets it once the node route has resolved), nor for a param that is not
 * an ifIndex. Each new fetch clears the interface first, so nothing of the previous one shows while
 * the next loads, and an answer for a node or ifIndex the page has since left is dropped.
 */
export const useSnmpInterfaceDetails = (nodeId: () => string | undefined, ifIndex: () => string) => {
  const snmpInterface = ref<SnmpInterface>()
  const state = ref<SnmpInterfaceState>('loading')
  let requestId = 0

  const reload = async () => {
    const id = ++requestId
    const node = nodeId()
    const index = parseIfIndex(ifIndex())
    snmpInterface.value = undefined
    state.value = index === undefined ? 'invalid' : 'loading'

    if (!node || index === undefined) {
      return
    }

    const result = await API.getNodeSnmpInterface(node, index)

    if (id !== requestId) {
      return
    }

    if (result.kind === 'found') {
      snmpInterface.value = result.snmpInterface
      state.value = 'found'
    } else {
      state.value = result.kind === 'notFound' ? 'notFound' : 'error'
    }
  }

  watch([nodeId, ifIndex], reload, { immediate: true })

  return { snmpInterface, state, reload }
}
