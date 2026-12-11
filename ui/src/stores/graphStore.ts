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
import {
  GraphMetricsPayload,
  GraphMetricsResponse,
  PreFabGraph,
  Resource,
  ResourceDefinitionsApiResponse
} from '@/types'
import { compareValues } from '@/lib/sorting'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'
import { ref } from 'vue'

export interface GraphDefinition {
  id: string
  definitions: string[]
  label: string
}

/** What the graphs view shows: each resource with its graphs, and the requested ids that could not be loaded. */
export interface LoadedGraphs {
  definitions: GraphDefinition[]
  missing: string[]
}

type LoadResult = ValidationResultWithPayload<LoadedGraphs>

export const useGraphStore = defineStore('graphStore', () => {
  const definitions = ref<GraphDefinition[]>([])
  const graphMetrics = ref<GraphMetricsResponse[]>([])
  const definitionsList = ref<string[]>([])
  const nameOrderMap = ref(new Map<string, number>())
  // Prefab graph definitions by name, so the loader and every graph drawn ask for each once. A page
  // view starts afresh (a load of the graphs view, a Graph Collection opened), so an edited
  // definition shows on the next one.
  const definitionCache = new Map<string, Promise<PreFabGraph | null>>()

  /** Ask for every definition again from now on. */
  const forgetDefinitions = () => {
    definitionCache.clear()
  }

  const getGraphDefinitionsByResourceIds = async (ids: string[], nodeResources: Resource[]) => {
    let idsWithDefinitions: GraphDefinition[] = []
    const resourceAndPromises: { [x: string]: Promise<ResourceDefinitionsApiResponse>[] } = {}

    const resources: Resource[] = JSON.parse(
      JSON.stringify(nodeResources)
    )

    const getLabelFromId = (id: string) => {
      for (const resource of resources) {
        if (resource.id === id) {
          return resource.label
        }
      }
      return ''
    }

    for (const id of ids) {
      if (resourceAndPromises[id]) {
        resourceAndPromises[id] = [...resourceAndPromises[id], API.getGraphDefinitionsByResourceId(id)]
      } else {
        resourceAndPromises[id] = [API.getGraphDefinitionsByResourceId(id)]
      }
    }

    for (const id in resourceAndPromises) {
      let defs: string[] = []
      const promises = resourceAndPromises[id]
      const results = await Promise.all(promises)

      for (const result of results) {
        defs = [...defs, ...result.name]
      }

      // sorts by preFabGraph order value
      const sortedDefinitions = defs
        .map(definition => ({ name: definition, order: nameOrderMap.value.get(definition) }))
        .sort((a, b) => compareValues(a.order, b.order))
        .map(definition => definition.name)

      idsWithDefinitions = [...idsWithDefinitions, { id, definitions: sortedDefinitions, label: getLabelFromId(id) }]
    }

    const totalDefinitionsList = [...new Set(idsWithDefinitions.flatMap(item => item.definitions))]

    definitionsList.value = totalDefinitionsList
    definitions.value = idsWithDefinitions
  }

  /** A prefab graph's definition, asked for once; a failed lookup is asked for again next time. */
  const getDefinitionData = (definition: string): Promise<PreFabGraph | null> => {
    const cached = definitionCache.get(definition)
    if (cached) {
      return cached
    }
    const loading = API.getDefinitionData(definition)
    definitionCache.set(definition, loading)
    loading.then((data) => {
      if (data === null && definitionCache.get(definition) === loading) {
        definitionCache.delete(definition)
      }
    })
    return loading
  }

  /** Each resource with its graph names in prefab order, filtered to `reports` unless it is null; a resource left without graphs is dropped. */
  const toDefinitions = (
    items: { id: string, label: string, graphNames: string[] }[],
    order: Map<string, number | undefined>,
    reports: string[] | null
  ): GraphDefinition[] => items
    .map(item => ({
      id: item.id,
      label: item.label,
      definitions: [...item.graphNames]
        .sort((a, b) => compareValues(order.get(a), order.get(b)))
        .filter(name => reports === null || reports.includes(name))
    }))
    .filter(item => item.definitions.length > 0)

  /**
   * Loads the graphs of these resources: each resource for its label and its graph names, all at
   * once, then the definition of each graph to show, for its order.
   *
   * Fails only when none of the ids could be loaded; `payload.missing` names those that couldn't.
   */
  const loadGraphsForResourceIds = async (ids: string[], reports: string[] | null): Promise<LoadResult> => {
    forgetDefinitions()
    const [loaded, names] = await Promise.all([
      // Only the label is needed: an id with children would otherwise bring its whole subtree.
      Promise.all(ids.map(id => API.getResourceById(id, 0))),
      Promise.all(ids.map(id => API.getGraphDefinitionsByResourceId(id)))
    ])
    const missing = ids.filter((_id, i) => loaded[i] === null)
    const found = ids
      .map((id, i) => ({ id, resource: loaded[i], graphNames: names[i].name }))
      .filter((item): item is { id: string, resource: Resource, graphNames: string[] } => item.resource !== null)

    if (found.length === 0) {
      return createResultWithPayload(false, 'None of the requested resources could be loaded.', { definitions: [], missing })
    }

    const graphs = [...new Set(found.flatMap(item => item.graphNames))].filter(name => reports === null || reports.includes(name))
    const prefabs = await Promise.all(graphs.map(getDefinitionData))
    const order = new Map(graphs.map((name, i) => [name, prefabs[i]?.order]))
    const definitions = toDefinitions(found.map(item => ({ id: item.id, label: item.resource.label, graphNames: item.graphNames })), order, reports)
    return createResultWithPayload(true, '', { definitions, missing })
  }

  /**
   * Loads the graphs of every resource the node has, as the picker lists them, from one request
   * that also gives each graph's definition.
   */
  const loadGraphsForNode = async (node: string, reports: string[] | null): Promise<LoadResult> => {
    forgetDefinitions()
    const tree = await API.getGraphResourcesForNode(node)
    if (tree === null) {
      return createResultWithPayload(false, `Could not load the resources of node ${node}.`, { definitions: [], missing: [] })
    }

    for (const graph of tree.prefabGraphs) {
      definitionCache.set(graph.name, Promise.resolve(graph))
    }
    const order = new Map(tree.prefabGraphs.map(graph => [graph.name, graph.order]))
    const children = tree.resource.children?.resource ?? []
    return createResultWithPayload(true, '', { definitions: toDefinitions(children, order, reports), missing: [] })
  }

  const saveNameOrderMap = (graphs: PreFabGraph[]) => {
    const newMap = new Map<string, number>()

    for (const graph of graphs) {
      newMap.set(graph.name, graph.order)
    }

    nameOrderMap.value = newMap
  }

  const getPreFabGraphs = async (node: string) => {
    const preFabGraphs = await API.getPreFabGraphs(node)

    saveNameOrderMap(preFabGraphs)
  }

  const getGraphMetrics = async (payload: GraphMetricsPayload): Promise<GraphMetricsResponse | null> => {
    const metrics = await API.getGraphMetrics(payload)

    if (metrics) {
      graphMetrics.value = [...graphMetrics.value, metrics]
    }

    return metrics
  }

  return {
    definitions,
    graphMetrics,
    definitionsList,
    nameOrderMap,
    getGraphDefinitionsByResourceIds,
    loadGraphsForResourceIds,
    loadGraphsForNode,
    getDefinitionData,
    forgetDefinitions,
    getPreFabGraphs,
    getGraphMetrics
  }
})
