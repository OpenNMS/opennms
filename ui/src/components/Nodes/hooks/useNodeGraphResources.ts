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

import { computed, ref, watch } from 'vue'
import API from '@/services'
import { NodeGraphResources } from '@/types'

/**
 * A node's resource tree, for the Graphs menu of an interface page: fetched once per node, since
 * every interface's resources are in it. Undefined while there is no node or no answer yet, and
 * after a failure, which gets no message: the menu then has no graphs, as for a node with none.
 */
export const useNodeGraphResources = (nodeId: () => string | undefined) => {
  const loaded = ref<{ nodeId: string, resources: NodeGraphResources | null }>()
  let requestId = 0

  watch(nodeId, async (node) => {
    const id = ++requestId
    loaded.value = undefined

    if (!node) {
      return
    }

    const resources = await API.getGraphResourcesForNode(node)

    // An answer for a node the page has since left is dropped.
    if (id === requestId) {
      loaded.value = { nodeId: node, resources }
    }
  }, { immediate: true })

  // Checked against the node, so the last one's never show before the watcher has cleared them.
  return computed<NodeGraphResources | undefined>(() =>
    (loaded.value?.nodeId === nodeId() ? loaded.value?.resources ?? undefined : undefined))
}
