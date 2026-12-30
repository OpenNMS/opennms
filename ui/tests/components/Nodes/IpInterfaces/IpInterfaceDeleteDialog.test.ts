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

import IpInterfaceDeleteDialog from '@/components/Nodes/IpInterfaces/IpInterfaceDeleteDialog.vue'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

// Render the dialog's content inline rather than teleported, as other dialog tests do.
const ConfirmStub = {
  name: 'OnmsConfirmationDialog',
  props: ['visible', 'title', 'actionButtonText'],
  emits: ['ok', 'cancel'],
  template: '<div v-if="visible"><h3>{{ title }}</h3><slot name="content" /><button class="ok" @click="$emit(\'ok\')">{{ actionButtonText }}</button><button class="cancel" @click="$emit(\'cancel\')" /></div>'
}

const mountDialog = (lastInterface: 'yes' | 'no' | 'unknown' = 'no', visible = true) =>
  mount(IpInterfaceDeleteDialog, {
    props: { visible, ipAddress: 'fe80::1%5', nodeLabel: 'web-01', lastInterface },
    global: { plugins: [PrimeVue], stubs: { OnmsConfirmationDialog: ConfirmStub }}
  })

const LAST = 'This is the node\'s last interface, so the node will be deleted too.'
const MAYBE_LAST = 'The node\'s interfaces could not be counted. If this is its last interface, the node will be deleted too.'

describe('IpInterfaceDeleteDialog.vue', () => {
  it('asks before deleting, as the legacy page did', () => {
    const text = mountDialog().text()

    expect(text).toContain('Delete Interface')
    expect(text).toContain('Are you sure you want to delete interface fe80::1%5 from node web-01? This permanently deletes it and cannot be undone.')
    expect(text).not.toContain(LAST)
    expect(text).not.toContain(MAYBE_LAST)
  })

  it('warns that deleting the last interface deletes the node', () => {
    const text = mountDialog('yes').text()

    expect(text).toContain(LAST)
    expect(text).not.toContain(MAYBE_LAST)
  })

  it('warns that the node may be deleted too when its interfaces could not be counted', () => {
    const text = mountDialog('unknown').text()

    expect(text.replace(/\s+/g, ' ')).toContain(MAYBE_LAST)
    expect(text).not.toContain(LAST)
  })

  it('emits ok and cancel', async () => {
    const wrapper = mountDialog()

    await wrapper.find('.ok').trigger('click')
    await wrapper.find('.cancel').trigger('click')

    expect(wrapper.emitted('ok')).toHaveLength(1)
    expect(wrapper.emitted('cancel')).toHaveLength(1)
  })
})
