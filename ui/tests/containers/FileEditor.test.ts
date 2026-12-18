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

import PageHeader from '@/components/Layout/PageHeader.vue'
import FileEditor from '@/containers/FileEditor.vue'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it, vi } from 'vitest'

const mountPage = () => mount(FileEditor, {
  global: {
    plugins: [PrimeVue, createTestingPinia({ createSpy: vi.fn, stubActions: true })],
    stubs: { Editor: true, FileSidebar: true, Help: true, TopBar: true, RouterLink: RouterLinkStub }
  }
})

describe('FileEditor.vue (container)', () => {
  it('renders the page title', async () => {
    const wrapper = mountPage()
    await flushPromises()
    expect(wrapper.findComponent(PageHeader).props('title')).toBe('File Editor')
  })

  it('offers the file editor help from the page header', async () => {
    const wrapper = mountPage()
    await flushPromises()
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About File Editor')
  })
})
