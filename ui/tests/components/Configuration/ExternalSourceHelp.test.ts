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

import ExternalSourceHelp from '@/components/Configuration/ExternalSourceHelp.vue'
import { externalSourceHelpTopic } from '@/components/Configuration/copy/externalSourceHelp'
import { enableAutoUnmount, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, describe, expect, it } from 'vitest'

enableAutoUnmount(afterEach)

// PrimeVue Dialog teleports to <body>; render it in place, with its header
const OnmsDialogStub = {
  props: ['visible', 'header'],
  template: '<div v-if="visible" data-test="dialog"><h2 data-test="dialog-header">{{ header }}</h2><slot /></div>'
}

const mountHelp = (type: string, subType = '') => mount(ExternalSourceHelp, {
  props: { type, subType },
  global: { plugins: [PrimeVue], stubs: { OnmsDialog: OnmsDialogStub }}
})

const openHelp = async (type: string, subType = '') => {
  const wrapper = mountHelp(type, subType)
  await wrapper.find('[data-test="external-source-help"]').trigger('click')
  return wrapper
}

const titles = (wrapper: ReturnType<typeof mountHelp>) => wrapper.findAll('.section-title').map(t => t.text())

describe('ExternalSourceHelp.vue', () => {
  it('shows only the icon until it is clicked', () => {
    const wrapper = mountHelp('DNS')
    expect(wrapper.find('[data-test="external-source-help"]').attributes('aria-label')).toBe('About DNS requisitions')
    expect(wrapper.find('[data-test="dialog"]').exists()).toBe(false)
  })

  it('shows the selected type\'s help', async () => {
    const wrapper = await openHelp('VMware')
    expect(wrapper.find('[data-test="dialog-header"]').text()).toBe('About VMware requisitions')
    expect(titles(wrapper)).toEqual(['VMware'])
  })

  it('shows HTTP and HTTPS under the one HTTP(S) topic', async () => {
    const wrapper = await openHelp('HTTPS')
    expect(wrapper.find('[data-test="external-source-help"]').attributes('aria-label')).toBe('About HTTP(S) requisitions')
    expect(titles(wrapper)).toEqual(['HTTP(S)'])
  })

  it('shows a picked plugin\'s help, and the plugins overview before one is picked', async () => {
    expect(titles(await openHelp('Requisition Plugin', 'Zabbix'))).toEqual(['Zabbix'])

    const overview = await openHelp('Requisition Plugin')
    expect(overview.find('[data-test="external-source-help"]').attributes('aria-label')).toBe('About requisition plugins')
    expect(titles(overview)).toEqual(['Requisition Plugin'])
  })

  it('shows every source while none is selected', async () => {
    const wrapper = await openHelp('')
    expect(wrapper.find('[data-test="external-source-help"]').attributes('aria-label')).toBe('About external sources')
    expect(titles(wrapper)).toHaveLength(11)
  })
})

describe('externalSourceHelpTopic', () => {
  it('has no topic without a type', () => {
    expect(externalSourceHelpTopic('')).toBeUndefined()
  })

  it('maps both HTTP types to HTTP(S)', () => {
    expect(externalSourceHelpTopic('HTTP')?.title).toBe('HTTP(S)')
    expect(externalSourceHelpTopic('HTTPS')?.title).toBe('HTTP(S)')
  })
})
