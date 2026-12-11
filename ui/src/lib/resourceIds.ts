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

/**
 * The grammar of resource ids, such as `node[1].responseTime[10.0.0.1]` or
 * `nodeSource[FS:FID].interfaceSnmp[eth0]`, in one place for every page that reads them.
 */

// The first `type[name]` segment, where the name may hold \[, \] and \\ (as ResourceId escapes them).
const NODE_SEGMENT = /^(node|nodeSource)\[((?:[^[\]\\]|\\.)*)\](?:\.|$)/

/** The node a resource id belongs to, as a node id or `foreignSource:foreignId`; null when it isn't under a node. */
export const nodeCriteriaOf = (resourceId: string): string | null => {
  const match = NODE_SEGMENT.exec(resourceId)
  return match ? match[2].replace(/\\(.)/g, '$1') : null
}

/** The id without its node segment: `interfaceSnmp[eth0]` from `node[1].interfaceSnmp[eth0]`. */
export const stripNodeSegment = (resourceId: string): string => resourceId.replace(NODE_SEGMENT, '')
