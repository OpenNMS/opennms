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
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { nextTick } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import OnCallRoleRenameDialog from '@/components/OnCallRoles/OnCallRoleRenameDialog.vue'
import OnCallRolesAbout from '@/components/OnCallRoles/OnCallRolesAbout.vue'
import OnCallRolesTable from '@/components/OnCallRoles/OnCallRolesTable.vue'
import { adminWriteSuccess } from '@/types/adminWrite'
import { STALE_ONCALL_ROLE_MESSAGE } from '@/types/onCallRoleAdmin'

const store = vi.hoisted(() => ({
  openRoleEditor: vi.fn(),
  deleteRole: vi.fn(),
  fullName: vi.fn((id: string) => id === 'alice' ? 'Alice Liddell' : undefined),
  roles: [] as unknown[]
}))

vi.mock('@/stores/onCallRoleAdminStore', async () => {
  const { reactive } = await import('vue')
  const live = reactive(store)
  return { useOnCallRoleAdminStore: () => live }
})

const showSnackBar = vi.hoisted(() => vi.fn())
vi.mock('@/composables/useSnackbar', () => ({ default: () => ({ showSnackBar }) }))
vi.mock('@/composables/useSpinner', () => ({ default: () => ({ startSpinner: vi.fn(), stopSpinner: vi.fn() }) }))

enableAutoUnmount(afterEach)

const roles = [
  { name: 'Ops', description: 'Operations rota', membershipGroup: 'Night', supervisor: 'alice', schedules: [], onCallNow: ['bob', 'Carol'], onCallNowIsSupervisor: false, version: 1 },
  { name: 'Network', description: 'Network <b>team</b>', membershipGroup: 'Day', supervisor: 'dave', schedules: [], onCallNow: ['dave'], onCallNowIsSupervisor: true, version: 2 },
  { name: 'Idle', description: '', membershipGroup: 'Day', supervisor: 'erin', schedules: [], version: 3 },
  { name: 'Loose', description: '', membershipGroup: 'Day', supervisor: null, schedules: [], onCallNow: [], onCallNowIsSupervisor: false, version: 4 }
]

// records the tooltip text on the element, so that a test can read it
const tooltipStub = {
  mounted: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value)),
  updated: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value))
}

const mountTable = () => mount(OnCallRolesTable, {
  global: { plugins: [PrimeVue] }
})

const names = (wrapper: ReturnType<typeof mountTable>) => wrapper.findAll('.role-name').map(e => e.text())
const rowOf = (wrapper: ReturnType<typeof mountTable>, name: string) => wrapper.findAll('tbody tr').find(r => r.text().includes(name))!

describe('OnCallRolesTable', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    store.roles = roles
  })

  it('renders a row per role with its columns', () => {
    const wrapper = mountTable()
    expect(names(wrapper)).toEqual(['Ops', 'Network', 'Idle', 'Loose'])
    const ops = rowOf(wrapper, 'Ops')
    expect(ops.text()).toContain('alice')
    expect(ops.text()).toContain('bob, Carol')
    expect(ops.text()).toContain('Night')
    expect(ops.text()).toContain('Operations rota')
    expect(ops.find('[data-test="edit-oncall-role-button"]').exists()).toBe(true)
    expect(ops.find('[data-test="delete-oncall-role-button"]').exists()).toBe(true)
  })

  it('shows the fallback tag only when the supervisor is on call as the fallback', () => {
    const wrapper = mountTable()
    expect(rowOf(wrapper, 'Network').find('.fallback-tag').text()).toBe('fallback')
    expect(rowOf(wrapper, 'Ops').find('.fallback-tag').exists()).toBe(false)
    expect(rowOf(wrapper, 'Idle').find('.fallback-tag').exists()).toBe(false)
  })

  it('shows -- for a role without a supervisor', () => {
    const wrapper = mountTable()
    expect(rowOf(wrapper, 'Loose').find('[data-test="no-supervisor"]').text()).toBe('--')
    expect(rowOf(wrapper, 'Ops').find('[data-test="no-supervisor"]').exists()).toBe(false)
  })

  it('cuts a long description short, with the full text as the tooltip', () => {
    const long = 'x'.repeat(300)
    store.roles = [{ ...roles[0], description: long }]
    const wrapper = mount(OnCallRolesTable, { global: { plugins: [PrimeVue], directives: { 'onms-tooltip': tooltipStub }}})

    const cell = wrapper.find('.description')
    expect(cell.text()).toBe(long)
    expect(cell.attributes('data-tooltip')).toBe(long)
  })

  it('renders markup in a description as text', () => {
    const wrapper = mountTable()
    expect(rowOf(wrapper, 'Network').text()).toContain('Network <b>team</b>')
    expect(wrapper.find('tbody b').exists()).toBe(false)
  })

  it('opens the editor for Edit; Add is in the page header', async () => {
    const wrapper = mountTable()
    await rowOf(wrapper, 'Idle').find('[data-test="edit-oncall-role-button"]').trigger('click')
    expect(store.openRoleEditor).toHaveBeenLastCalledWith(roles[2])
    expect(wrapper.find('[data-test="add-oncall-role-button"]').exists()).toBe(false)
  })

  describe('filter', () => {
    const type = async (wrapper: ReturnType<typeof mountTable>, value: string) => {
      await wrapper.find('[data-test="oncall-roles-filter"]').setValue(value)
      await nextTick()
    }

    it.each([
      ['name, ignoring case', 'NETW', ['Network']],
      ['supervisor', 'ERIN', ['Idle']],
      ['membership group', 'night', ['Ops']],
      ['description', 'operations', ['Ops']]
    ])('matches the %s', async (_what, term, expected) => {
      const wrapper = mountTable()
      await type(wrapper, term)
      expect(names(wrapper)).toEqual(expected)
    })

    it('says that nothing matches', async () => {
      const wrapper = mountTable()
      await type(wrapper, 'nobody-has-this')
      expect(wrapper.find('[data-test="no-match"]').text()).toBe('No on-call roles match the filter.')
    })
  })

  it('opens the rename dialog for the role of the row menu', async () => {
    const wrapper = mountTable()
    expect(wrapper.findComponent(OnCallRoleRenameDialog).props('visible')).toBe(false)

    await rowOf(wrapper, 'Network').find('[data-test="oncall-role-actions-menu-button"]').trigger('click')
    await nextTick()
    // the popup menu is teleported to the body
    const rename = Array.from(document.body.querySelectorAll('[role="menuitem"] a, [role="menuitem"] .p-menu-item-link'))
      .find(e => e.textContent?.trim() === 'Rename') as HTMLElement
    expect(rename).toBeTruthy()
    rename.click()
    await nextTick()

    const dialog = wrapper.findComponent(OnCallRoleRenameDialog)
    expect(dialog.props('visible')).toBe(true)
    expect(dialog.props('roleName')).toBe('Network')
    expect(dialog.props('version')).toBe(2)
  })

  describe('delete', () => {
    // the confirmation dialog is teleported to the body
    const dialogButton = (label: string) => Array.from(document.body.querySelectorAll('.p-dialog button'))
      .find(e => e.textContent?.trim() === label) as HTMLElement | undefined

    const askDelete = async (wrapper: ReturnType<typeof mountTable>) => {
      await rowOf(wrapper, 'Ops').find('[data-test="delete-oncall-role-button"]').trigger('click')
      await nextTick()
    }

    it('asks first and only then deletes with the name and version', async () => {
      store.deleteRole.mockResolvedValue(adminWriteSuccess())
      const wrapper = mountTable()
      await askDelete(wrapper)
      expect(document.body.textContent).toContain('Are you sure you want to delete the on-call role')
      expect(store.deleteRole).not.toHaveBeenCalled()

      dialogButton('Delete')!.click()
      await flushPromises()
      expect(store.deleteRole).toHaveBeenCalledWith('Ops', 1)
      expect(showSnackBar.mock.calls).toEqual([[{ msg: 'On-call role \'Ops\' deleted.' }]])
      expect(document.body.querySelector('.p-dialog')).toBeNull()
    })

    it('does not delete when the confirmation is cancelled', async () => {
      const wrapper = mountTable()
      await askDelete(wrapper)

      dialogButton('Cancel')!.click()
      await flushPromises()
      expect(store.deleteRole).not.toHaveBeenCalled()
      expect(document.body.querySelector('.p-dialog')).toBeNull()
    })

    it('shows a conflict message and closes the confirmation', async () => {
      store.deleteRole.mockResolvedValue({ success: false, message: STALE_ONCALL_ROLE_MESSAGE, stale: true })
      await askDelete(mountTable())

      dialogButton('Delete')!.click()
      await flushPromises()
      expect(showSnackBar.mock.calls).toEqual([[{ msg: STALE_ONCALL_ROLE_MESSAGE, error: true }]])
      expect(document.body.querySelector('.p-dialog')).toBeNull()
    })
  })
})

describe('OnCallRolesAbout', () => {
  it('explains the group, the supervisor and the schedules', () => {
    const t = mount(OnCallRolesAbout).text().toLowerCase()
    for (const word of ['membership group', 'supervisor', 'schedule']) {
      expect(t).toContain(word)
    }
  })
})
