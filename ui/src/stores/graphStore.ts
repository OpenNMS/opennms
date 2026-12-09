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
import { nodeCriteriaOf } from '@/lib/resourceGraphLinks'
import { compareValues } from '@/lib/sorting'
import { createResultWithPayload, ValidationResultWithPayload } from '@/types/validation'
import { ref } from 'vue'

export interface GraphDefinition {
  id: string
  definitions: string[]
  label: string
}

export const useGraphStore = defineStore('graphStore', () => {
  const definitions = ref<GraphDefinition[]>([])
  const definitionDataObjects = ref<PreFabGraph[]>([])
  const graphMetrics = ref<GraphMetricsResponse[]>([])
  const definitionsList = ref<string[]>([])
  const nameOrderMap = ref(new Map<string, number>())
  // Numbers each loadGraphsForResourceIds call, so only the latest one writes the lists.
  let latestLoad = 0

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

  const clearDefinitions = () => {
    definitions.value = []
    definitionsList.value = []
  }

  const sortByPrefabOrder = (names: string[], order: Map<string, number>) => names
    .map(name => ({ name, order: order.get(name) }))
    .sort((a, b) => compareValues(a.order, b.order))
    .map(definition => definition.name)

  /**
   * Loads the graphs of these resources, needing nothing the picker loaded: each resource for its
   * label, the prefab graph order of each node they belong to, then each resource's graph names,
   * filtered to `reports` unless it is null. A resource left without graphs is not shown.
   *
   * Fails only when none of the ids could be loaded; `payload.missing` names those that couldn't.
   * A call that a newer one overtook returns its result without changing the store.
   */
  const loadGraphsForResourceIds = async (
    ids: string[],
    reports: string[] | null
  ): Promise<ValidationResultWithPayload<{ missing: string[] }>> => {
    const load = ++latestLoad
    const isLatest = () => load === latestLoad
    clearDefinitions()

    const loaded = await Promise.all(ids.map(id => API.getResourceById(id)))
    const missing = ids.filter((_id, i) => loaded[i] === null)
    const found = ids
      .map((id, i) => ({ id, resource: loaded[i] }))
      .filter((item): item is { id: string, resource: Resource } => item.resource !== null)

    if (found.length === 0) {
      return createResultWithPayload(false, 'None of the requested resources could be loaded.', { missing })
    }

    const nodes = [...new Set(found.map(item => nodeCriteriaOf(item.id)).filter((node): node is string => node !== null))]
    const prefabs = await Promise.all(nodes.map(node => API.getPreFabGraphs(node)))
    const merged = new Map<string, number>()
    for (const graph of prefabs.flat()) {
      merged.set(graph.name, graph.order)
    }
    if (isLatest()) {
      nameOrderMap.value = merged
    }

    const names = await Promise.all(found.map(item => API.getGraphDefinitionsByResourceId(item.id)))
    const loadedDefinitions: GraphDefinition[] = []
    found.forEach((item, i) => {
      const sorted = sortByPrefabOrder(names[i].name, merged)
      const shown = reports === null ? sorted : sorted.filter(name => reports.includes(name))
      if (shown.length > 0) {
        loadedDefinitions.push({ id: item.id, label: item.resource.label, definitions: shown })
      }
    })

    if (isLatest()) {
      definitions.value = loadedDefinitions
      definitionsList.value = [...new Set(loadedDefinitions.flatMap(item => item.definitions))]
    }
    return createResultWithPayload(true, '', { missing })
  }

  const getDefinitionData = async (definition: string): Promise<PreFabGraph | null> => {
    const definitionData = await API.getDefinitionData(definition)

    if (definitionData) {
      definitionDataObjects.value = [...definitionDataObjects.value, definitionData]
    }

    return definitionData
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
    definitionDataObjects,
    graphMetrics,
    definitionsList,
    nameOrderMap,
    getGraphDefinitionsByResourceIds,
    loadGraphsForResourceIds,
    clearDefinitions,
    getDefinitionData,
    getPreFabGraphs,
    getGraphMetrics
  }
})
