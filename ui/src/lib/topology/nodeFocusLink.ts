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

// Where "view this node in the topology map" lands, for every page that offers it: the nodes and
// their direct neighbors, in the graph of every discovered protocol. That is the one enlinkd graph
// any node with a discovered link is in, and what the legacy link showed (Enhanced Linkd, szl=1).
const SOURCE = 'all-protocols'
const HOPS = '1'

// The focus travels as OpenNMS node ids (?nodes=<id>,<id>): the map's own ids for a node
// depend on the graph being shown, which a link written elsewhere cannot know.
type NodeId = string | number

/** For vue-router: router-link, or useRouter().resolve(...).href where a string is needed. */
export const nodeTopologyRoute = (nodeIds: NodeId | readonly NodeId[]) => ({
  name: 'Topology',
  params: { source: SOURCE },
  query: { nodes: [nodeIds].flat().join(','), szl: HOPS }
})

/** The same place as a link relative to the webapp's base href, for code with no router. */
export const nodeTopologyHref = (nodeId: NodeId): string =>
  `ui/index.html#/topology/${SOURCE}?nodes=${nodeId}&szl=${HOPS}`
