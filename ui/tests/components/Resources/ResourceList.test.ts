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

import { describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createTestingPinia } from '@pinia/testing'
import PrimeVue from 'primevue/config'
import { createMemoryHistory, createRouter } from 'vue-router'
import ResourceList from '@/components/Resources/ResourceList.vue'

describe('ResourceList.vue', () => {
  it('clicking a node selects it by name', async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/resource-graphs', component: { render: () => null }}]
    })
    await router.push('/resource-graphs')
    await router.isReady()
    const wrapper = mount(ResourceList, {
      global: {
        plugins: [
          router,
          createTestingPinia({
            stubActions: false,
            initialState: { resourceStore: { resources: [{ id: 'nodeSource[FS:FID]', label: 'web01', name: 'FS:FID' }] }}
          }),
          PrimeVue
        ]
      }
    })

    await wrapper.get('.list-item').trigger('click')
    await flushPromises()

    expect(wrapper.emitted('select')).toEqual([['FS:FID']])
    expect(router.currentRoute.value.fullPath).toBe('/resource-graphs')
  })
})
