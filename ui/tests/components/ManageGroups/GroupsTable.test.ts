import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { nextTick } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import GroupsAbout from '@/components/ManageGroups/GroupsAbout.vue'
import GroupsTable from '@/components/ManageGroups/GroupsTable.vue'
import { adminWriteSuccess } from '@/types/adminWrite'

const store = vi.hoisted(() => ({
  openGroupEditor: vi.fn(),
  deleteGroup: vi.fn(),
  groups: [] as unknown[]
}))

vi.mock('@/stores/groupAdminStore', async () => {
  const { reactive } = await import('vue')
  const live = reactive(store)
  return { useGroupAdminStore: () => live }
})

vi.mock('@/composables/useSnackbar', () => ({ default: () => ({ showSnackBar: vi.fn() }) }))
vi.mock('@/composables/useSpinner', () => ({ default: () => ({ startSpinner: vi.fn(), stopSpinner: vi.fn() }) }))

enableAutoUnmount(afterEach)

const groups = [
  { name: 'ops/east', comments: 'East coast operators', users: ['alice'], version: 1 },
  { name: 'Admin', comments: 'Administrators', users: ['admin'], version: 2 },
  { name: 'Night', comments: 'Overnight cover', users: ['bob', 'Carol'], version: 3 }
]

// records the tooltip text on the element, so that a test can read it
const tooltipStub = {
  mounted: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value)),
  updated: (el: HTMLElement, binding: { value: string }) => el.setAttribute('data-tooltip', String(binding.value))
}

const mountTable = () => mount(GroupsTable, {
  global: { plugins: [PrimeVue] }
})

const names = (wrapper: ReturnType<typeof mountTable>) => wrapper.findAll('.group-name').map(e => e.text())

describe('GroupsTable', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    store.groups = groups
  })

  it('cuts a long comment short, with the full text as the tooltip, and shows nothing for none', () => {
    const long = 'x'.repeat(300)
    store.groups = [{ name: 'long', comments: long, users: [], version: 1 }, { name: 'bare', users: [], version: 2 }]
    const wrapper = mount(GroupsTable, { global: { plugins: [PrimeVue], directives: { 'onms-tooltip': tooltipStub }}})

    const cells = wrapper.findAll('[data-test="group-comments"]')
    expect(cells).toHaveLength(1)
    expect(cells[0].text()).toBe(long)
    expect(cells[0].classes()).toContain('comments')
    expect(cells[0].attributes('data-tooltip')).toBe(long)
  })

  it('offers Edit, Delete and the menu on a group name with a slash, without a file-managed note', () => {
    const wrapper = mountTable()
    const row = wrapper.findAll('tbody tr').find(r => r.text().includes('ops/east'))!

    expect(row.find('[data-test="edit-group-button"]').exists()).toBe(true)
    expect(row.find('[data-test="delete-group-button"]').exists()).toBe(true)
    expect(row.find('[data-test="group-actions-menu-button"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="unaddressable-note"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('file-managed')
  })

  describe('delete', () => {
    // the confirmation dialog is teleported to the body
    const dialogButton = (label: string) => Array.from(document.body.querySelectorAll('.p-dialog button'))
      .find(e => e.textContent?.trim() === label) as HTMLElement | undefined

    const askDelete = async (wrapper: ReturnType<typeof mountTable>) => {
      const row = wrapper.findAll('tbody tr').find(r => r.text().includes('Night'))!
      await row.find('[data-test="delete-group-button"]').trigger('click')
      await nextTick()
    }

    it('asks first and only then deletes with the name and version', async () => {
      store.deleteGroup.mockResolvedValue(adminWriteSuccess())
      await askDelete(mountTable())
      expect(document.body.textContent).toContain('Are you sure you want to delete the group')
      expect(store.deleteGroup).not.toHaveBeenCalled()

      dialogButton('Delete')!.click()
      await flushPromises()
      expect(store.deleteGroup).toHaveBeenCalledWith('Night', 3)
      expect(document.body.querySelector('.p-dialog')).toBeNull()
    })

    it('does not delete when the confirmation is cancelled', async () => {
      await askDelete(mountTable())

      dialogButton('Cancel')!.click()
      await flushPromises()
      expect(store.deleteGroup).not.toHaveBeenCalled()
      expect(document.body.querySelector('.p-dialog')).toBeNull()
    })
  })

  describe('filter', () => {
    const type = async (wrapper: ReturnType<typeof mountTable>, value: string) => {
      await wrapper.find('[data-test="groups-filter"]').setValue(value)
      await nextTick()
    }

    it.each([
      ['name, ignoring case', 'OPS', ['ops/east']],
      ['comments', 'overnight', ['Night']],
      ['member ids', 'CAROL', ['Night']]
    ])('matches the %s', async (_what, term, expected) => {
      const wrapper = mountTable()
      await type(wrapper, term)
      expect(names(wrapper)).toEqual(expected)
    })

    it('treats markup as text', async () => {
      const wrapper = mountTable()
      await type(wrapper, '<b>')
      expect(names(wrapper)).toEqual([])
      expect(wrapper.find('b').exists()).toBe(false)
    })

    it('renders markup in stored comments and members as text, and filters on it', async () => {
      store.groups = [...groups, { name: 'marked', comments: '<b>Bold</b> ops', users: ['<i>legacy</i>'], version: 4 }]
      const wrapper = mountTable()
      const row = wrapper.findAll('tbody tr').find(r => r.text().includes('marked'))!

      expect(row.text()).toContain('<b>Bold</b> ops')
      expect(row.text()).toContain('<i>legacy</i>')
      expect(wrapper.find('tbody b').exists()).toBe(false)
      expect(wrapper.find('tbody i').exists()).toBe(false)

      await type(wrapper, '<i>')
      expect(names(wrapper)).toEqual(['marked'])
    })

    it('says that nothing matches, and not that there are no groups', async () => {
      const wrapper = mountTable()
      await type(wrapper, 'nobody-has-this')

      expect(names(wrapper)).toEqual([])
      expect(wrapper.find('[data-test="no-match"]').text()).toBe('No groups match the filter.')
      expect(wrapper.find('[data-test="empty-list"]').exists()).toBe(false)
    })
  })
})

describe('GroupsAbout', () => {
  const text = () => mount(GroupsAbout).text()

  it('describes the database store, not groups.xml', () => {
    expect(text()).not.toContain('groups.xml')
  })

  it('says a delete is refused while an on-call role or a destination path uses the group', () => {
    expect(text()).toMatch(/refused while an on-call role or a destination path uses/)
  })

  it('warns that destination paths do not follow a rename', () => {
    expect(text().replace(/\s+/g, ' ')).toContain('Destination paths that target the group by name do not follow a rename; update them afterwards.')
  })

  it('names the tabs of the editor and what a rename carries', () => {
    const t = text().toLowerCase()
    for (const word of ['duty schedules', 'categories', 'members', 'comments', 'on-call roles']) {
      expect(t).toContain(word)
    }
  })
})
