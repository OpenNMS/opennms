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
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import PageHeader from '@/components/Layout/PageHeader.vue'
import ManageOnCallRoles from '@/containers/ManageOnCallRoles.vue'
import { AdminEditMode } from '@/types/adminWrite'

const UNAVAILABLE = 'The on-call roles could not be loaded.'

const store = vi.hoisted(() => ({
  editMode: 'table',
  currentRole: null,
  populate: vi.fn(),
  closeRoleEditor: vi.fn(),
  openRoleEditor: vi.fn(),
  roles: [],
  fullName: vi.fn()
}))
vi.mock('@/stores/onCallRoleAdminStore', () => ({ useOnCallRoleAdminStore: () => store }))

const showSnackBar = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useSnackbar', () => ({ default: () => ({ showSnackBar }) }))
const spinner = vi.hoisted(() => ({ startSpinner: vi.fn(), stopSpinner: vi.fn() }))
vi.mock('@/composables/useSpinner', () => ({ default: () => spinner }))

const mountPage = async () => {
  const wrapper = mount(ManageOnCallRoles, { global: { plugins: [PrimeVue], stubs: { RouterLink: RouterLinkStub, OnCallRolesTable: true, OnCallRoleEditorPanel: true }}})
  await flushPromises()
  return wrapper
}

describe('ManageOnCallRoles.vue (container)', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    store.editMode = AdminEditMode.Table
  })

  it('puts Add New On-Call Role in the page header, opening an empty editor', async () => {
    store.populate.mockResolvedValue({ success: true, message: '' })
    const wrapper = await mountPage()
    const button = wrapper.findComponent(PageHeader).get('[data-test="add-oncall-role-button"]')
    expect(button.text()).toBe('Add New On-Call Role')
    await button.trigger('click')
    expect(store.openRoleEditor).toHaveBeenCalledWith(null)
  })

  it('hides Add New On-Call Role while the editor is open', async () => {
    store.populate.mockResolvedValue({ success: true, message: '' })
    store.editMode = AdminEditMode.Create
    const wrapper = await mountPage()
    expect(wrapper.find('[data-test="add-oncall-role-button"]').exists()).toBe(false)
  })

  it('loads the page under the spinner and says nothing when the load succeeds', async () => {
    store.populate.mockResolvedValue({ success: true, message: '' })
    await mountPage()

    expect(store.populate).toHaveBeenCalledTimes(1)
    expect(spinner.startSpinner).toHaveBeenCalledTimes(1)
    expect(spinner.stopSpinner).toHaveBeenCalledTimes(1)
    expect(showSnackBar).not.toHaveBeenCalled()
  })

  it('hides the table while the editor is open', async () => {
    store.populate.mockResolvedValue({ success: true, message: '' })
    store.editMode = AdminEditMode.Edit
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="oncall-roles-table-wrapper"]').attributes('style')).toContain('display: none')
    expect(wrapper.findComponent({ name: 'OnCallRoleEditorPanel' }).exists()).toBe(true)
  })

  it('really hides the real table, which has several root nodes, without a Vue warning', async () => {
    // tests/setup.ts fails the test on any Vue warning, including the one for
    // v-show on a component with a non-element root.
    store.populate.mockResolvedValue({ success: true, message: '' })
    store.editMode = AdminEditMode.Edit
    const wrapper = mount(ManageOnCallRoles, {
      attachTo: document.body,
      global: { plugins: [PrimeVue], stubs: { RouterLink: RouterLinkStub, OnCallRoleEditorPanel: true }}
    })
    try {
      await flushPromises()

      expect(wrapper.find('[data-test="oncall-roles-table-wrapper"]').isVisible()).toBe(false)
    } finally {
      wrapper.unmount()
    }
  })

  it('shows only the table outside the editor', async () => {
    store.populate.mockResolvedValue({ success: true, message: '' })
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="oncall-roles-table-wrapper"]').attributes('style') ?? '').not.toContain('display: none')
    expect(wrapper.findComponent({ name: 'OnCallRoleEditorPanel' }).exists()).toBe(false)
  })

  it('closes the editor when the page is left', async () => {
    store.populate.mockResolvedValue({ success: true, message: '' })
    const wrapper = await mountPage()
    wrapper.unmount()

    expect(store.closeRoleEditor).toHaveBeenCalledTimes(1)
  })

  it('shows a failed load with the server text', async () => {
    store.populate.mockResolvedValue({ success: false, message: UNAVAILABLE })
    await mountPage()

    expect(showSnackBar.mock.calls).toEqual([[{ msg: UNAVAILABLE, error: true }]])
  })

  it('shows the page title and its help in the page header', async () => {
    store.populate.mockResolvedValue({ success: true, message: '' })
    const wrapper = await mountPage()

    expect(wrapper.findComponent(PageHeader).props('title')).toBe('Manage On-Call Roles')
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About On-Call Roles')
  })
})
