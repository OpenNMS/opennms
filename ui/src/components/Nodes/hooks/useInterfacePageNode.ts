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

import { computed } from 'vue'
import { RouteLocationNamedRaw } from 'vue-router'
import { useNodeRouteResolution } from '@/components/Nodes/hooks/useNodeRouteResolution'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'
import { useNodeStore } from '@/stores/nodeStore'
import { Node, PageCrumb } from '@/types'

/**
 * The node of an interface's page (IP or SNMP): follows the route's node id, loads the node for its
 * label, and gives the crumbs down to the node.
 *
 * @param id the route's node id
 * @param interfaceKey what names the interface on its node: its address or its ifIndex
 * @param routeFor the page's own route for a node id, keeping the interface
 */
export const useInterfacePageNode = (
  id: () => string,
  interfaceKey: () => string,
  routeFor: (id: string | number) => RouteLocationNamedRaw
) => {
  const nodeStore = useNodeStore()

  // The node, for its label: the panels fetch by id themselves.
  const loadNode = (nodeId: string) => nodeStore.getNodeById({ id: nodeId } as Node)

  // A foreign id is resolved and replaced with the node id on the same page.
  const { lookupValue, pageState, followRoute } = useNodeRouteResolution(id, routeFor, loadNode)

  const nodeId = computed<string>(id)

  // The store's node, once it is the route's: on a move to another node it still holds the last one.
  const nodeLabel = computed<string | undefined>(() =>
    (nodeStore.nodeLoaded && String(nodeStore.node?.id) === nodeId.value ? nodeStore.node.label : undefined))

  // Another value is another interface, on this node or another.
  const panelKey = computed<string>(() => `${nodeId.value}|${interfaceKey()}`)

  const nodeCrumbs = computed<PageCrumb[]>(() => [
    { label: 'Nodes', to: '/nodes' },
    // An empty id cannot fill the route's param, and has no node to go back to: the crumb is then plain text.
    {
      label: nodeLabel.value ?? 'Node Details',
      to: lookupValue.value ? nodeDetailsRoute(lookupValue.value) : undefined
    }
  ])

  return { nodeId, nodeLabel, lookupValue, pageState, followRoute, panelKey, nodeCrumbs }
}
