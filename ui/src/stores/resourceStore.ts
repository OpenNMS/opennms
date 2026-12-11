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
import { Resource } from '@/types'
import { ref } from 'vue'

export const useResourceStore = defineStore('resourceStore', () => {
  const resources = ref([] as Resource[])
  const nodeResource = ref({} as Resource)
  const searchValue = ref('')
  // Numbers each getResourcesForNode call, so an older one finishing late doesn't replace a newer node.
  let latestNodeLoad = 0

  const getResources = async () => {
    const resp = await API.getResources()

    if (resp) {
      resources.value = resp.resource
    }
  }

  /**
   * Loads the node's resources; on failure clears them, so a previous node's don't stay on screen.
   * A call that a newer one overtook returns its answer without changing the store.
   */
  const getResourcesForNode = async (name: string): Promise<boolean> => {
    const load = ++latestNodeLoad
    const resp = await API.getResourceForNode(name)

    if (load === latestNodeLoad) {
      nodeResource.value = resp ?? ({} as Resource)
    }
    return resp !== null
  }

  const clearNodeResource = () => {
    latestNodeLoad++
    nodeResource.value = {} as Resource
  }

  const getFilteredResourcesList = (): Resource[] => {
    return resources.value.filter(resource => resource.label.includes(searchValue.value))
  }

  const setSearchValue = (value: string) => {
    searchValue.value = value
  }

  return {
    resources,
    nodeResource,
    searchValue,
    getFilteredResourcesList,
    getResources,
    getResourcesForNode,
    clearNodeResource,
    setSearchValue
  }
})
