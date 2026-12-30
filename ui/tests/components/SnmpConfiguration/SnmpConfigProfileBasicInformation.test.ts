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
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it, vi } from 'vitest'

import SnmpConfigProfileBasicInformation from '@/components/SnmpConfiguration/SnmpConfigProfileBasicInformation.vue'
import { useSnmpConfigStore } from '@/stores/snmpConfigStore'

vi.mock('@/composables/useSnackbar', () => ({ default: () => ({ showSnackBar: vi.fn() }) }))

const mountEditor = () => {
  const pinia = createTestingPinia({ createSpy: vi.fn })
  const store = useSnmpConfigStore(pinia)
  store.config = { profiles: { profile: [{ label: 'datacenter-v3', filter: 'IPADDR IPLIKE 10.*.*.*' }] }} as never

  return mount(SnmpConfigProfileBasicInformation, {
    props: { isCreate: false, profileLabel: 'datacenter-v3' },
    global: { plugins: [pinia, PrimeVue], stubs: { SnmpConfigDetailsPanel: true }}
  })
}

describe('SnmpConfigProfileBasicInformation.vue', () => {
  it('goes back to the Profiles table from the Back button at the top', async () => {
    const wrapper = mountEditor()
    await flushPromises()
    const label = wrapper.get<HTMLInputElement>('[data-test="snmp-profile-label"]')
    expect(label.element.value).toBe('datacenter-v3')

    const back = wrapper.get('[data-test="back-button"]')
    expect(back.text()).toBe('Profiles')
    expect(back.attributes('aria-label')).toBe('Back to Profiles')

    await back.trigger('click')

    expect(wrapper.emitted('cancel')).toHaveLength(1)
    // the same handler Cancel uses: the form is cleared
    expect(label.element.value).toBe('')
  })
})
