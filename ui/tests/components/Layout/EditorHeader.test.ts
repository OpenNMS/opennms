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

import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { h } from 'vue'
import { describe, expect, it } from 'vitest'

import EditorHeader from '@/components/Layout/EditorHeader.vue'

describe('EditorHeader', () => {
  const mountHeader = (props: { backLabel: string, title?: string }, slots = {}) =>
    mount(EditorHeader, { props, slots, global: { plugins: [PrimeVue] }})

  it('puts Back above the heading of the form, and emits back from it', async () => {
    const wrapper = mountHeader({ backLabel: 'Users', title: 'Add New User' })
    const back = wrapper.get('[data-test="back-button"]')
    expect(back.text()).toContain('Users')
    expect(wrapper.get('[data-test="editor-title"]').element.tagName).toBe('H2')
    expect(wrapper.get('[data-test="editor-title"]').text()).toBe('Add New User')
    expect(back.element.compareDocumentPosition(wrapper.get('[data-test="editor-title"]').element) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()

    await back.trigger('click')
    expect(wrapper.emitted('back')).toHaveLength(1)
  })

  it('lets the default slot replace the title', () => {
    const wrapper = mountHeader({ backLabel: 'Users', title: 'prop' }, { default: () => h('span', 'slot title') })
    expect(wrapper.get('[data-test="editor-title"]').text()).toBe('slot title')
  })
})
