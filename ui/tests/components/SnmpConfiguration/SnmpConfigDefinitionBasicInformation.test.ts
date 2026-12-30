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
import { flushPromises, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

import SnmpConfigDefinitionBasicInformation from '@/components/SnmpConfiguration/SnmpConfigDefinitionBasicInformation.vue'
import { getDefaultSnmpDefinition } from '@/stores/snmpConfigStore'

const mountEditor = (backLabel: string) => mount(SnmpConfigDefinitionBasicInformation, {
  props: {
    isCreate: false,
    definition: { ...getDefaultSnmpDefinition(), specific: ['10.0.0.1'] },
    backLabel
  },
  global: { plugins: [PrimeVue], stubs: { SnmpConfigDetailsPanel: true }}
})

describe('SnmpConfigDefinitionBasicInformation.vue', () => {
  it.each(['Definitions', 'Lookup'])('goes back to the %s tab from the Back button at the top', async (backLabel) => {
    const wrapper = mountEditor(backLabel)
    await flushPromises()
    expect(wrapper.find('.definition-chip').exists()).toBe(true)

    const back = wrapper.get('[data-test="back-button"]')
    expect(back.text()).toBe(backLabel)
    expect(back.attributes('aria-label')).toBe(`Back to ${backLabel}`)

    await back.trigger('click')

    expect(wrapper.emitted('cancel')).toHaveLength(1)
    // the same handler Cancel uses: the definition being edited is reset
    expect(wrapper.find('.definition-chip').exists()).toBe(false)
  })
})
