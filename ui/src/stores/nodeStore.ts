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
import { IpInterface, Node, NodeCriticalPath, QueryParameters, SnmpInterface } from '@/types'
import { DEFAULT_SELECTION, RangeSelection } from '@/lib/availabilityRange'
import { NodeLinkService, SERVICE_LINK_NAMES } from '@/lib/nodeServiceLinks'
import { getNodeIpInterfaceQuery } from '@/services/ipInterfaceService'
import { getNodeSnmpInterfaceQuery } from '@/services/snmpInterfaceService'
import { ref } from 'vue'

export type NodeDetailsTab = 'monitoring' | 'events' | 'neighbors'

export const useNodeStore = defineStore('nodeStore', () => {
  const nodes = ref([] as Node[])
  const totalCount = ref(0)
  const node = ref({} as Node)

  // Whether `node` holds a real node. The store is global and outlives any one page, so
  // consumers cannot tell an unfetched node from a fetched one -- `node` starts as {}, which is
  // truthy and answers undefined for every field.
  const nodeLoaded = ref(false)

  // Whether the last attempt to fetch a node failed, as distinct from not having finished:
  // a page mid-fetch has nothing to say yet, a failed one has nothing to show at all.
  // notFound: the server answered 404. failed: it could not be asked or answered otherwise.
  const nodeLoadError = ref<'notFound' | 'failed' | null>(null)

  // Address of the node's SNMP-primary interface, which the node payload does not carry
  // (OnmsNode.getPrimaryInterface is @Transient @JsonIgnore). Undefined when the node has none.
  const snmpPrimaryIpAddress = ref<string | undefined>(undefined)

  // Whether the node is in its requisition, for the Edit in Requisition action. False until
  // known: offering the link and having it 404 is worse than leaving it out.
  const existsInRequisition = ref(false)
  // The node the requisition check last answered for (yes, no, or could not tell). Undefined
  // while a check is pending, so the page can tell an answer from a check still in flight.
  const existsInRequisitionNodeId = ref<string | undefined>(undefined)

  // The node's own critical path, for the Path Outage panel; undefined when it has none, or until
  // known.
  const criticalPath = ref<NodeCriticalPath | undefined>(undefined)

  // The node's remote-access and web services (Telnet, SSH, HTTP, ...) and where they run, for the
  // links row's Services menu.
  const linkServices = ref<NodeLinkService[]>([])
  const snmpInterfaces = ref([] as SnmpInterface[])
  const snmpInterfacesTotalCount = ref(0)
  const ipInterfaces = ref([] as IpInterface[])
  const ipInterfacesTotalCount = ref(0)
  const nodeQueryParameters = ref({ limit: 50, offset: 0, orderBy: 'label' } as QueryParameters)

  /**
   * The time range the availability panel is showing.
   *
   * Deliberately NOT cleared with the rest when the node changes, and deliberately not held in the
   * panel: the details page rebuilds that panel for each node, so a range kept there is lost the
   * moment the user moves on. How someone chose to look at a node is their choice, not that node's
   * data, so it outlives the node the way a sort order or a column choice would.
   */
  const availabilityRange = ref<RangeSelection>(DEFAULT_SELECTION)

  const setAvailabilityRange = (selection: RangeSelection) => {
    availabilityRange.value = selection
  }

  /**
   * Which of the details page's tabs is showing. Kept here rather than in the page for the same
   * reason as availabilityRange: it is how the user chose to look at nodes, so it carries over
   * from one node to the next instead of resetting each time the page is rebuilt.
   */
  const nodeDetailsTab = ref<NodeDetailsTab>('monitoring')

  const setNodeDetailsTab = (tab: NodeDetailsTab) => {
    nodeDetailsTab.value = tab
  }

  // Whether the details page's System Information panel is open. Kept here for the same reason
  // as nodeDetailsTab: it stays open from one node to the next.
  const nodeSystemInfoExpanded = ref(false)

  const setNodeSystemInfoExpanded = (expanded: boolean) => {
    nodeSystemInfoExpanded.value = expanded
  }

  // The same for the IP Interface page's Info panel, from one interface to the next.
  const ipInterfaceInfoExpanded = ref(false)

  const setIpInterfaceInfoExpanded = (expanded: boolean) => {
    ipInterfaceInfoExpanded.value = expanded
  }

  // And for the SNMP Interface page's.
  const snmpInterfaceInfoExpanded = ref(false)

  const setSnmpInterfaceInfoExpanded = (expanded: boolean) => {
    snmpInterfaceInfoExpanded.value = expanded
  }

  // map of nodeId to IpInterfaces associated with that node
  const nodeToIpInterfaceMap = ref<Map<string, IpInterface[]>>(new Map<string, IpInterface[]>())

  // map of nodeId to SnmpInterfaces associated with that node
  const nodeToSnmpInterfaceMap = ref<Map<string, SnmpInterface[]>>(new Map<string, SnmpInterface[]>())

  const getNodes = async (queryParameters?: QueryParameters, includeIpInterfaces?: boolean) => {
    const resp = await API.getNodes(queryParameters)

    if (resp) {
      totalCount.value = resp.totalCount
      nodes.value = resp.node

      if (includeIpInterfaces === true) {
        const nodeIds = resp.node.map(n => n.id)
        getIpInterfacesForNodes(nodeIds, false)
      }
    }
  }

  // Every fetch below is sequenced the same way, mirroring getIpInterfacesForNodes: the details
  // page fires one per node id as the user moves between nodes, and the paginated ones fire
  // again per page, so responses can come back in any order. A response applies only if no
  // newer call has started since its request was issued.
  let nodeSnmpInterfacesRequestId = 0
  let nodeIpInterfacesRequestId = 0

  // Monotonic id sequencing getNodeById requests, mirroring getIpInterfacesForNodes below: the
  // details page fires one per node id as the user moves between nodes, and the responses can
  // come back in any order. Without this a slow response for the node the user left would
  // overwrite the one they are on -- and a slow FAILURE would wipe every panel's data.
  let nodeRequestId = 0

  const getNodeById = async (n: Node) => {
    const requestId = ++nodeRequestId

    // Clear first: until this resolves there is no node to show, and the previous one belongs
    // to a different page. A failed request leaves nothing loaded rather than the node the
    // user navigated away from.
    node.value = {} as Node
    nodeLoaded.value = false
    nodeLoadError.value = null

    const resp = await API.lookupNodeById(String(n.id))

    if (requestId !== nodeRequestId) {
      return
    }

    if (resp.success && resp.payload) {
      node.value = resp.payload
      nodeLoaded.value = true

      return
    }

    nodeLoadError.value = resp.success ? 'notFound' : 'failed'

    // Every panel fetches by node id on its own and only replaces its rows on a successful
    // response, so without this the previous node's data stays on screen under an id that has
    // no node. Events, alarms and outages live in their own stores, whose node slices are stamped
    // with the node id, so their panels can tell for themselves.
    ipInterfaces.value = []
    ipInterfacesTotalCount.value = 0
    snmpInterfaces.value = []
    snmpInterfacesTotalCount.value = 0
    snmpPrimaryIpAddress.value = undefined
    existsInRequisition.value = false
    existsInRequisitionNodeId.value = undefined
    criticalPath.value = undefined
    linkServices.value = []
  }

  let snmpPrimaryRequestId = 0

  /**
   * Fetch the address of the node's SNMP-primary interface, which the "Update SNMP Information"
   * action needs. Asked for directly rather than read off `ipInterfaces`: that holds whatever
   * page the IP Interfaces table is showing, which need not include the primary.
   */
  const getNodeSnmpPrimaryInterface = async (id: string) => {
    const requestId = ++snmpPrimaryRequestId

    snmpPrimaryIpAddress.value = undefined

    const resp = await API.getNodeIpInterfaces(id, {
      limit: 1,
      offset: 0,
      _s: 'snmpPrimary==P'
    })

    // Sequenced like getNodeById above. A stale address here is worse than a missing one: the
    // Update SNMP action would point at an address that is not this node's, and the form
    // rewrites SNMP configuration for whatever address it is handed.
    if (requestId !== snmpPrimaryRequestId) {
      return
    }

    if (resp) {
      snmpPrimaryIpAddress.value = resp.ipInterface[0]?.ipAddress
    }
  }

  let linkServicesRequestId = 0

  /**
   * Fetch the node's services that the Services menu links to. Sequenced like the fetches above,
   * so a slow answer for the node the user left cannot link this one to another node's address.
   */
  const getNodeLinkServices = async (id: string) => {
    const requestId = ++linkServicesRequestId

    linkServices.value = []

    const result = await API.getNodeServicesByName(id, SERVICE_LINK_NAMES)

    if (requestId === linkServicesRequestId && result.success) {
      linkServices.value = result.payload ?? []
    }
  }

  let criticalPathRequestId = 0

  /**
   * Fetch the node's critical path. Sequenced like the fetches above: a slow answer for the node
   * the user left must not show its critical path under this one.
   */
  const getNodeCriticalPath = async (id: string) => {
    const requestId = ++criticalPathRequestId

    criticalPath.value = undefined

    const result = await API.getNodeCriticalPath(id)

    if (requestId === criticalPathRequestId && result.success) {
      criticalPath.value = result.payload ?? undefined
    }
  }

  let existsInRequisitionRequestId = 0

  /**
   * Find out whether the node is in its requisition, which the Edit in Requisition action needs.
   * A node with no foreign source is in none, so nothing is asked. Sequenced like the fetches
   * above, so a slow answer for the node the user left cannot offer this one a link it does not
   * have.
   */
  const getNodeExistsInRequisition = async (n: Pick<Node, 'id' | 'foreignSource' | 'foreignId'>) => {
    const requestId = ++existsInRequisitionRequestId

    existsInRequisition.value = false
    existsInRequisitionNodeId.value = undefined

    if (!n.foreignSource || !n.foreignId) {
      existsInRequisitionNodeId.value = n.id

      return
    }

    const exists = await API.nodeExistsInRequisition(n.foreignSource, n.foreignId)

    if (requestId === existsInRequisitionRequestId) {
      existsInRequisition.value = exists === true
      existsInRequisitionNodeId.value = n.id
    }
  }

  const getNodeSnmpInterfaces = async (payload: { id: string; queryParameters?: QueryParameters }) => {
    const requestId = ++nodeSnmpInterfacesRequestId

    // Clear first, the same way getNodeById does: until this resolves there are no rows for THIS
    // node, and the rows still up belong to a different one. The details page keeps the table
    // mounted across node ids, so leaving them there renders the previous node's rows while the
    // page (and every link built from the route) has already moved on -- and an ifIndex collides
    // across nodes, so such a link goes somewhere real and wrong rather than 404ing.
    snmpInterfaces.value = []
    snmpInterfacesTotalCount.value = 0

    const resp = await API.getNodeSnmpInterfaces(payload.id, payload.queryParameters)

    if (requestId !== nodeSnmpInterfacesRequestId) {
      return
    }

    if (resp) {
      snmpInterfaces.value = resp.snmpInterface
      snmpInterfacesTotalCount.value = resp.totalCount
    }
  }

  const getNodeIpInterfaces = async (payload: { id: string; queryParameters?: QueryParameters }) => {
    const requestId = ++nodeIpInterfacesRequestId

    // Cleared first for the same reason as getNodeSnmpInterfaces above.
    ipInterfaces.value = []
    ipInterfacesTotalCount.value = 0

    const resp = await API.getNodeIpInterfaces(payload.id, payload.queryParameters)

    if (requestId !== nodeIpInterfacesRequestId) {
      return
    }

    if (resp) {
      ipInterfaces.value = resp.ipInterface
      ipInterfacesTotalCount.value = resp.totalCount

      // Also record them against the node, which is what the node info dialog reads to pick the
      // node's best IP. The details page used to issue a second, near-identical limit=0 request
      // just to fill this; the rows are right here. Replaced wholesale, like
      // getIpInterfacesForNodes: this action only ever serves one node at a time, and the node
      // list uses that one instead, so the two never populate the map on the same page.
      nodeToIpInterfaceMap.value = new Map([[payload.id, resp.ipInterface]])
    }
  }

  // Monotonic id sequencing getIpInterfacesForNodes requests, mirroring
  // getSnmpInterfacesForNodes below: a response only applies if no newer call has started since
  // its request was issued, so a slow response from a superseded request can never overwrite the
  // map after the latest one (or an empty-ids reset) has run. Needed because getNodes(...) fires
  // this off without awaiting it (see getNodes above), so two overlapping getNodes calls (e.g. a
  // fast page-2-then-page-3 click) can race their getIpInterfacesForNodes calls on the wire.
  let ipInterfacesRequestId = 0

  /**
   * Get the IpInterfaces for the given nodes, then REPLACE nodeToIpInterfaceMap wholesale with the
   * newly grouped result (mirroring getSnmpInterfacesForNodes's replace-wholesale semantics, so a
   * shallow watcher on the map ref reliably fires once the batch resolves).
   */
  const getIpInterfacesForNodes = async (nodeIds: string[], managedOnly: boolean) => {
    const requestId = ++ipInterfacesRequestId

    if (nodeIds.length === 0) {
      nodeToIpInterfaceMap.value = new Map<string, IpInterface[]>()
      return
    }

    const query = getNodeIpInterfaceQuery(nodeIds, managedOnly)
    const queryParameters = {
      limit: 0,
      _s: query
    } as QueryParameters

    const resp = await API.getIpInterfaces(queryParameters)

    if (requestId !== ipInterfacesRequestId) {
      return
    }

    const grouped = new Map<string, IpInterface[]>()

    if (resp) {
      // Group the response by nodeId (mirroring getSnmpInterfacesForNodes's grouping below): a
      // node with no returned interfaces simply has no entry, rather than an explicit empty-array
      // entry — callers already treat a missing key the same as an empty array (`?? []`), and an
      // empty response should leave the map empty (size 0), not one empty-array entry per
      // requested id.
      for (const ip of resp.ipInterface) {
        const key = ip.nodeId.toString()
        const ipsThisNode = grouped.get(key) ?? []
        ipsThisNode.push(ip)
        grouped.set(key, ipsThisNode)
      }
    }

    nodeToIpInterfaceMap.value = grouped
  }

  // Monotonic id sequencing getSnmpInterfacesForNodes requests: a response only applies if no
  // newer call has started since its request was issued, so a slow response from a superseded
  // request can never overwrite the map after the latest one (or an empty-ids reset) has run.
  let snmpInterfacesRequestId = 0

  /**
   * Get the SnmpInterfaces for the given nodes, then replace nodeToSnmpInterfaceMap with the
   * newly grouped result (grouped by String(nodeId)).
   */
  const getSnmpInterfacesForNodes = async (nodeIds: string[], narrowing?: string) => {
    const requestId = ++snmpInterfacesRequestId

    if (nodeIds.length === 0) {
      nodeToSnmpInterfaceMap.value = new Map<string, SnmpInterface[]>()
      return
    }

    const query = getNodeSnmpInterfaceQuery(nodeIds, narrowing)
    const queryParameters = {
      limit: 0,
      _s: query
    } as QueryParameters

    const resp = await API.getSnmpInterfaces(queryParameters)

    if (requestId !== snmpInterfacesRequestId) {
      return
    }

    const grouped = new Map<string, SnmpInterface[]>()

    if (resp) {
      for (const snmp of resp.snmpInterface) {
        const key = String(snmp.nodeId)
        const snmpsThisNode = grouped.get(key) ?? []
        snmpsThisNode.push(snmp)
        grouped.set(key, snmpsThisNode)
      }
    }

    nodeToSnmpInterfaceMap.value = grouped
  }

  const setNodeQueryParameters = async (params: QueryParameters) => {
    nodeQueryParameters.value = {
      ...params
    }
  }

  return {
    nodes,
    totalCount,
    node,
    nodeLoaded,
    nodeLoadError,
    snmpPrimaryIpAddress,
    existsInRequisition,
    existsInRequisitionNodeId,
    criticalPath,
    linkServices,
    snmpInterfaces,
    snmpInterfacesTotalCount,
    ipInterfaces,
    ipInterfacesTotalCount,
    nodeToIpInterfaceMap,
    nodeToSnmpInterfaceMap,
    availabilityRange,
    setAvailabilityRange,
    nodeDetailsTab,
    setNodeDetailsTab,
    nodeSystemInfoExpanded,
    ipInterfaceInfoExpanded,
    setIpInterfaceInfoExpanded,
    snmpInterfaceInfoExpanded,
    setSnmpInterfaceInfoExpanded,
    setNodeSystemInfoExpanded,
    nodeQueryParameters,
    getIpInterfacesForNodes,
    getSnmpInterfacesForNodes,
    getNodes,
    getNodeById,
    getNodeSnmpInterfaces,
    getNodeIpInterfaces,
    getNodeSnmpPrimaryInterface,
    getNodeExistsInRequisition,
    getNodeCriticalPath,
    getNodeLinkServices,
    setNodeQueryParameters
  }
})
