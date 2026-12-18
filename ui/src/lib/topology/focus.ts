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

import type { DiscoveredGraph } from '@/types/topology'
import { nodeIdFromPlacedId, placedIdFor } from '@/lib/topology/nodeIds'

/**
 * Whether a focus names nothing in a graph that has nodes: a link from Node
 * Details for a node with no discovered links, or a focus carried over to a
 * topology none of its nodes are in.
 */
export const isFocusMissing = (graph: DiscoveredGraph, focus: readonly string[]): boolean => {
  if (focus.length === 0 || graph.nodes.length === 0) {
    return false
  }
  const wanted = new Set(focus)
  return !graph.nodes.some(n => wanted.has(n.id))
}

/**
 * The canvas ids of OpenNMS nodes in a graph: every vertex on each node, since
 * a graph can put several on one. A node the graph does not hold keeps its
 * `placed-` id, which names nothing there, so the focus still reads as missing.
 */
export const focusIdsForNodes = (graph: DiscoveredGraph | null, nodeIds: readonly number[]): string[] =>
  nodeIds.flatMap((nodeId) => {
    const ids = graph?.nodes.filter(n => n.nodeId === nodeId).map(n => n.id) ?? []
    return ids.length > 0 ? ids : [placedIdFor(String(nodeId))]
  })

/** The OpenNMS nodes behind a focus, for carrying it to another graph, where canvas ids differ. */
export const nodeIdsForFocus = (graph: DiscoveredGraph | null, focus: readonly string[]): number[] => {
  const byId = new Map(graph?.nodes.map(n => [n.id, n.nodeId]) ?? [])
  const nodeIds = focus
    .map(id => byId.get(id) ?? nodeIdFromPlacedId(id))
    .filter((id): id is number => typeof id === 'number')
  return [...new Set(nodeIds)]
}

/**
 * Reduce a discovered graph to its focus nodes plus everything within a given
 * number of hops of any of them (the legacy "Semantic Zoom Level"). This keeps
 * the on-screen node count bounded on large discovered topologies: pick the
 * nodes of interest, see their neighborhoods, step the radius out as needed.
 *
 * Pure and non-mutating. With no focus the same graph is returned unchanged.
 * Focus ids the graph does not hold are ignored; with none left nothing is
 * drawn, since the whole graph would answer "where is this node" with a
 * network it is not part of. hops <= 0 yields just the focus nodes.
 */
export const focusSubgraph = (
  graph: DiscoveredGraph,
  focus: string | readonly string[] | null,
  hops: number
): DiscoveredGraph => {
  const wanted = new Set(focus === null ? [] : typeof focus === 'string' ? [focus] : focus)
  if (wanted.size === 0) {
    return graph
  }
  const focusIds = graph.nodes.filter(n => wanted.has(n.id)).map(n => n.id)
  if (focusIds.length === 0) {
    return { ...graph, nodes: [], links: [] }
  }

  // Undirected adjacency over the node set (edges to unknown nodes ignored).
  const adjacency = new Map<string, string[]>()
  for (const n of graph.nodes) {
    adjacency.set(n.id, [])
  }
  for (const e of graph.links) {
    if (adjacency.has(e.sourceId) && adjacency.has(e.targetId)) {
      adjacency.get(e.sourceId)!.push(e.targetId)
      adjacency.get(e.targetId)!.push(e.sourceId)
    }
  }

  // BFS out to `hops` rings.
  const reached = new Set<string>(focusIds)
  let frontier = focusIds
  for (let ring = 0; ring < Math.max(0, hops); ring++) {
    const next: string[] = []
    for (const u of frontier) {
      for (const v of adjacency.get(u) ?? []) {
        if (!reached.has(v)) {
          reached.add(v)
          next.push(v)
        }
      }
    }
    if (next.length === 0) {
      break
    }
    frontier = next
  }

  return {
    ...graph,
    nodes: graph.nodes.filter(n => reached.has(n.id)),
    links: graph.links.filter(e => reached.has(e.sourceId) && reached.has(e.targetId))
  }
}

/**
 * Pick a default anchor for a graph too large to render whole: the vertex with
 * the most links, which in practice lands on an aggregation device rather than
 * a leaf. Structural on purpose. The API does offer the provider's own
 * `defaultFocus`, but its enlinkd pick is a global "highest summed ifSpeed"
 * node that falls back to an arbitrary vertex when it isn't in the graph being
 * shown, and the response gives no way to tell the two apart.
 *
 * Ties break on the lowest id so the choice is stable across loads. Returns
 * null for an empty graph; a graph with no links yields its lowest id.
 */
export const highestDegreeVertexId = (graph: DiscoveredGraph): string | null => {
  const degree = new Map<string, number>()
  for (const n of graph.nodes) {
    degree.set(n.id, 0)
  }
  for (const e of graph.links) {
    // Edges to vertices outside this graph don't count towards degree, matching
    // what focusSubgraph will actually be able to traverse.
    if (degree.has(e.sourceId) && degree.has(e.targetId)) {
      degree.set(e.sourceId, degree.get(e.sourceId)! + 1)
      degree.set(e.targetId, degree.get(e.targetId)! + 1)
    }
  }

  let best: string | null = null
  let bestDegree = -1
  for (const [id, d] of degree) {
    if (d > bestDegree || (d === bestDegree && best !== null && id < best)) {
      best = id
      bestDegree = d
    }
  }
  return best
}
