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
import ScheduledOutageEditor from '@/containers/ScheduledOutageEditor.vue'
import { enableAutoUnmount, flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { getNodeLabels, getOutageApplicability, getScheduledOutage, saveScheduledOutage, scheduledOutageExists, setNotificationMembership, setPackageMembership } from '@/services/scheduledOutagesService'
import { pageItemName } from '@/composables/usePageTitle'

const push = vi.fn()
const replace = vi.fn()
let query: Record<string, string> = {}
let leaveGuard: (() => boolean | Promise<boolean>) | null = null
vi.mock('vue-router', () => ({
  useRouter: () => ({ push, replace }),
  useRoute: () => ({ query, fullPath: '/scheduled-outages/edit' }),
  onBeforeRouteLeave: (guard: () => boolean | Promise<boolean>) => {
    leaveGuard = guard
  }
}))

vi.mock('@/services/scheduledOutagesService', async importOriginal => ({
  outageNameProblem: (await importOriginal<typeof import('@/services/scheduledOutagesService')>()).outageNameProblem,
  scheduledOutageExists: vi.fn(),
  getScheduledOutage: vi.fn(),
  getOutageApplicability: vi.fn(),
  getNodeLabels: vi.fn().mockResolvedValue({}),
  saveScheduledOutage: vi.fn(),
  setPackageMembership: vi.fn(),
  setNotificationMembership: vi.fn(),
  scheduledOutageErrorMessage: (_err: any, fallback: string) => fallback
}))

// each editor adds a window beforeunload listener; unmount so they do not pile up
enableAutoUnmount(afterEach)

const EMPTY_APPLIES = { notifications: false, notificationCalendars: [], pollers: [], thresholders: [], collectors: [] }

const mountPage = async () => {
  const wrapper = mount(ScheduledOutageEditor, {
    global: {
      plugins: [PrimeVue],
      stubs: {
        RouterLink: RouterLinkStub,
        NodeInterfacePicker: true,
        TimeSpanEditor: true,
        AppliesToMatrix: true
      }
    }
  })
  await flushPromises()
  return wrapper
}

describe('ScheduledOutageEditor.vue', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    query = { name: 'nightly' }
    vi.mocked(getOutageApplicability).mockResolvedValue(EMPTY_APPLIES as any)
    vi.mocked(getNodeLabels).mockResolvedValue({})
    vi.mocked(scheduledOutageExists).mockResolvedValue(false)
  })

  it('blocks editing when an existing outage fails to load', async () => {
    // a transient read failure must not present an empty form whose Save would
    // whole-object-replace (and so wipe) the real outage
    vi.mocked(getScheduledOutage).mockResolvedValue(null)
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="editor-load-failed"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="editor-error"]').text()).toContain('Editing is disabled')
    expect(wrapper.find('[data-test="save"]').exists()).toBe(false)
    expect(saveScheduledOutage).not.toHaveBeenCalled()
  })

  it('renders the form when the outage loads', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [], interface: [{ address: 'match-any' }]
    } as any)
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="editor-load-failed"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="save"]').exists()).toBe(true)
  })

  it('passes the loaded nodes, interfaces and spans to the pickers', async () => {
    // the reported "fields not populated" symptom: an opened outage must hand
    // its saved selection and spans to the components that list them
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'weekly', time: [{ day: 'monday', begins: '01:00:00', ends: '02:00:00' }], node: [{ id: 5 }], interface: [{ address: '10.0.0.1' }]
    } as any)
    vi.mocked(getNodeLabels).mockResolvedValue({ 5: 'core-router' })
    const wrapper = await mountPage()

    const [nodePicker, ifacePicker] = wrapper.findAllComponents({ name: 'NodeInterfacePicker' })
    expect(nodePicker.props('items')).toEqual([{ id: 5 }])
    expect(nodePicker.props('nodeLabels')).toEqual({ 5: 'core-router' })
    expect(ifacePicker.props('items')).toEqual([{ address: '10.0.0.1' }])
    const spans = wrapper.findComponent({ name: 'TimeSpanEditor' })
    expect(spans.props('type')).toBe('weekly')
    expect(spans.props('times')).toEqual([{ day: 'monday', begins: '01:00:00', ends: '02:00:00' }])
    expect(getNodeLabels).toHaveBeenCalledWith([5])
  })

  it('offers the form help as page help in the header toolstrip', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue({ name: 'nightly', type: 'daily', time: [], node: [], interface: [] } as any)
    const wrapper = await mountPage()

    expect(wrapper.get('[data-test="page-help-button"]').attributes('aria-label')).toBe('About Scheduled Outage Editor')
    expect(wrapper.find('[data-test="about-button"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="editor-help"]').exists()).toBe(false)
  })

  it('titles the editor with the outage and goes back to Scheduled Outages', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue({ name: 'nightly', type: 'daily', time: [], node: [], interface: [] } as any)
    const wrapper = await mountPage()

    const header = wrapper.findComponent(PageHeader)
    expect(header.props('title')).toBe('Edit Scheduled Outage: nightly')
    expect(header.props('back')).toEqual({ label: 'Scheduled Outages', to: { name: 'Scheduled Outages' }})
    expect(header.props('crumbs')).toBeUndefined()
    expect(wrapper.find('[data-test="editor-title"]').exists()).toBe(false)
  })

  it('saves the edited outage and returns to the list', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [{ id: 5 }], interface: []
    } as any)
    vi.mocked(saveScheduledOutage).mockResolvedValue(undefined as any)
    const wrapper = await mountPage()

    await wrapper.find('[data-test="save"]').trigger('click')
    await flushPromises()
    expect(saveScheduledOutage).toHaveBeenCalledWith({
      name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [{ id: 5 }], interface: []
    })
    expect(push).toHaveBeenCalledWith({ path: '/scheduled-outages' })
  })

  it('refuses to save without a selection or a time span', async () => {
    query = { name: 'brand-new', new: 'true' }
    const wrapper = await mountPage()

    await wrapper.find('[data-test="save"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="selection-error"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="time-error"]').exists()).toBe(true)
    expect(saveScheduledOutage).not.toHaveBeenCalled()
  })

  it('adding a node ends "all nodes and interfaces"', async () => {
    // with match-any active the added node would be hidden by the pickers and
    // still be saved next to match-any; the legacy editor stripped it
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'daily', time: [], node: [], interface: [{ address: 'match-any' }]
    } as any)
    const wrapper = await mountPage()
    const [nodePicker, ifacePicker] = wrapper.findAllComponents({ name: 'NodeInterfacePicker' })
    expect(ifacePicker.props('matchAny')).toBe(true)

    nodePicker.vm.$emit('add', { id: 7 }, 'core-router')
    await flushPromises()

    expect(nodePicker.props('items')).toEqual([{ id: 7 }])
    expect(ifacePicker.props('items')).toEqual([])
    expect(ifacePicker.props('matchAny')).toBe(false)
  })

  it('reports an applies-to read failure instead of an empty matrix, and saves without touching memberships', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [], interface: [{ address: 'match-any' }]
    } as any)
    vi.mocked(getOutageApplicability).mockResolvedValue(null)
    vi.mocked(saveScheduledOutage).mockResolvedValue(undefined as any)
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="applies-error"]').exists()).toBe(true)
    expect(wrapper.findComponent({ name: 'AppliesToMatrix' }).exists()).toBe(false)
    // the outage itself is still editable
    expect(wrapper.find('[data-test="save"]').exists()).toBe(true)

    await wrapper.find('[data-test="save"]').trigger('click')
    await flushPromises()
    expect(saveScheduledOutage).toHaveBeenCalled()
    expect(setPackageMembership).not.toHaveBeenCalled()
    expect(setNotificationMembership).not.toHaveBeenCalled()
  })

  it('treats new=true as a blank form without a load guard', async () => {
    query = { name: 'brand-new', new: 'true' }
    const wrapper = await mountPage()

    expect(getScheduledOutage).not.toHaveBeenCalled()
    expect(scheduledOutageExists).toHaveBeenCalledWith('brand-new')
    expect(wrapper.find('[data-test="save"]').exists()).toBe(true)
  })

  it('opens an existing outage for editing instead of creating over it', async () => {
    // browser Back after Create lands on new=true for the outage just saved
    query = { name: 'nightly', new: 'true' }
    vi.mocked(scheduledOutageExists).mockResolvedValue(true)
    vi.mocked(getScheduledOutage).mockResolvedValue({ name: 'nightly', type: 'daily', time: [], node: [{ id: 5 }], interface: [] } as any)
    const wrapper = await mountPage()

    expect(getScheduledOutage).toHaveBeenCalledWith('nightly')
    expect(replace).toHaveBeenCalledWith({ path: '/scheduled-outages/edit', query: { name: 'nightly' }})
    expect(wrapper.find('[data-test="editor-existing-note"]').text()).toContain('already exists')
    expect(wrapper.get('[data-test=page-title]').text()).toContain('Edit Scheduled Outage')
    expect(wrapper.find('[data-test="save"]').text()).toBe('Save')
    expect(getOutageApplicability).toHaveBeenCalledWith('nightly')
  })

  it('blocks creating when it cannot tell whether the name exists', async () => {
    query = { name: 'nightly', new: 'true' }
    vi.mocked(scheduledOutageExists).mockResolvedValue(null)
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="editor-load-failed"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="editor-error"]').text()).toContain('Creating is disabled')
    expect(wrapper.find('[data-test="save"]').exists()).toBe(false)
  })

  it('blocks a reserved name from a hand-typed URL', async () => {
    query = { name: 'applies-to' }
    const wrapper = await mountPage()

    expect(getScheduledOutage).not.toHaveBeenCalled()
    expect(wrapper.find('[data-test="editor-error"]').text()).toContain('is reserved')
    expect(wrapper.find('[data-test="save"]').exists()).toBe(false)
  })

  it('redirects to the list when no name is given', async () => {
    query = {}
    await mountPage()
    expect(replace).toHaveBeenCalledWith({ path: '/scheduled-outages' })
  })

  describe('editing actions', () => {
    const LOADED = {
      name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [{ id: 5 }, { id: 6 }], interface: [{ address: '10.0.0.1' }]
    }
    const APPLIES = {
      notifications: false,
      notificationCalendars: [],
      pollers: [{ name: 'example1', applied: true, calendars: ['nightly'] }, { name: 'strafer', applied: false, calendars: [] }],
      thresholders: [{ name: 'mib2', applied: false, calendars: [] }],
      collectors: [{ name: 'vmware6', applied: false, calendars: [] }]
    }

    beforeEach(() => {
      vi.mocked(getScheduledOutage).mockResolvedValue(structuredClone(LOADED) as any)
      vi.mocked(getOutageApplicability).mockResolvedValue(structuredClone(APPLIES) as any)
    })

    it('removes nodes and interfaces by index', async () => {
      const wrapper = await mountPage()
      const [nodePicker, ifacePicker] = wrapper.findAllComponents({ name: 'NodeInterfacePicker' })
      nodePicker.vm.$emit('remove', 0)
      ifacePicker.vm.$emit('remove', 0)
      await flushPromises()
      expect(nodePicker.props('items')).toEqual([{ id: 6 }])
      expect(ifacePicker.props('items')).toEqual([])
    })

    it('adds an interface once, clearing match-any, and ignores a duplicate node', async () => {
      const wrapper = await mountPage()
      const [nodePicker, ifacePicker] = wrapper.findAllComponents({ name: 'NodeInterfacePicker' })
      ifacePicker.vm.$emit('add', { address: '10.0.0.2' })
      ifacePicker.vm.$emit('add', { address: '10.0.0.2' })
      nodePicker.vm.$emit('add', { id: 5 }, 'core-router')
      await flushPromises()
      expect(ifacePicker.props('items')).toEqual([{ address: '10.0.0.1' }, { address: '10.0.0.2' }])
      expect(nodePicker.props('items')).toEqual([{ id: 5 }, { id: 6 }])
    })

    it('asks before replacing a curated selection with all nodes and interfaces', async () => {
      const wrapper = await mountPage()
      const vm = wrapper.vm as any
      await wrapper.find('[data-test="match-any"]').trigger('click')
      expect(vm.showSelectAllConfirm).toBe(true)
      wrapper.findAllComponents({ name: 'OnmsConfirmationDialog' })[0].vm.$emit('ok')
      await flushPromises()
      const [nodePicker, ifacePicker] = wrapper.findAllComponents({ name: 'NodeInterfacePicker' })
      expect(vm.showSelectAllConfirm).toBe(false)
      expect(nodePicker.props('items')).toEqual([])
      expect(ifacePicker.props('items')).toEqual([{ address: 'match-any' }])
      expect(ifacePicker.props('matchAny')).toBe(true)
    })

    it('applies all nodes and interfaces at once when nothing specific is selected', async () => {
      query = { name: 'brand-new', new: 'true' }
      const wrapper = await mountPage()
      await wrapper.find('[data-test="match-any"]').trigger('click')
      await flushPromises()
      expect((wrapper.vm as any).showSelectAllConfirm).toBe(false)
      expect(wrapper.findAllComponents({ name: 'NodeInterfacePicker' })[1].props('items')).toEqual([{ address: 'match-any' }])
    })

    it('confirms a type change before discarding spans, and restores the type on cancel', async () => {
      const wrapper = await mountPage()
      const vm = wrapper.vm as any
      vm.outage.type = 'weekly'
      vm.onTypeChange()
      expect(vm.showTypeChangeConfirm).toBe(true)
      vm.cancelTypeChange()
      expect(vm.outage.type).toBe('daily')
      expect(vm.outage.time).toHaveLength(1)

      vm.outage.type = 'weekly'
      vm.onTypeChange()
      vm.confirmTypeChange()
      await flushPromises()
      expect(vm.showTypeChangeConfirm).toBe(false)
      expect(vm.outage.time).toEqual([])
      // with no spans left a further change needs no confirmation
      vm.outage.type = 'monthly'
      vm.onTypeChange()
      expect(vm.showTypeChangeConfirm).toBe(false)
    })

    it('adds a time span once and notes a duplicate', async () => {
      const wrapper = await mountPage()
      const spans = wrapper.findComponent({ name: 'TimeSpanEditor' })
      spans.vm.$emit('add', { begins: '01:00:00', ends: '02:00:00' })
      await flushPromises()
      expect(wrapper.find('[data-test="time-note"]').text()).toContain('already in the list')
      spans.vm.$emit('add', { begins: '03:00:00', ends: '04:00:00' })
      await flushPromises()
      expect(wrapper.find('[data-test="time-note"]').exists()).toBe(false)
      expect(spans.props('times')).toHaveLength(2)
      spans.vm.$emit('remove', 0)
      await flushPromises()
      expect(spans.props('times')).toEqual([{ begins: '03:00:00', ends: '04:00:00' }])
    })

    it('only sends the applies-to memberships that changed', async () => {
      vi.mocked(saveScheduledOutage).mockResolvedValue(undefined as any)
      const wrapper = await mountPage()
      const matrix = wrapper.findComponent({ name: 'AppliesToMatrix' })
      matrix.vm.$emit('togglePackage', 'pollerd', 'example1', false)
      matrix.vm.$emit('setAll', 'threshd', true)
      matrix.vm.$emit('togglePackage', 'collectd', 'missing', true)
      matrix.vm.$emit('update:notifications', true)
      await flushPromises()

      await wrapper.find('[data-test="save"]').trigger('click')
      await flushPromises()
      expect(vi.mocked(setPackageMembership).mock.calls).toEqual([
        ['pollerd', 'nightly', 'example1', false],
        ['threshd', 'nightly', 'mib2', true]
      ])
      expect(setNotificationMembership).toHaveBeenCalledWith('nightly', true)
      expect(push).toHaveBeenCalledWith({ path: '/scheduled-outages' })
    })

    it('keeps the form open with an error when the save fails', async () => {
      vi.mocked(saveScheduledOutage).mockRejectedValueOnce(new Error('500'))
      const wrapper = await mountPage()
      await wrapper.find('[data-test="save"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-test="editor-error"]').text()).toContain('Failed to save the scheduled outage.')
      expect(push).not.toHaveBeenCalled()
      expect((wrapper.vm as any).saving).toBe(false)
    })

    it('re-reads applies-to when a membership call fails after the outage saved', async () => {
      vi.mocked(saveScheduledOutage).mockResolvedValue(undefined as any)
      vi.mocked(setPackageMembership).mockRejectedValueOnce(new Error('500'))
      const wrapper = await mountPage()
      wrapper.findComponent({ name: 'AppliesToMatrix' }).vm.$emit('togglePackage', 'pollerd', 'strafer', true)
      await flushPromises()

      await wrapper.find('[data-test="save"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-test="editor-error"]').text()).toContain('The outage was saved')
      expect(getOutageApplicability).toHaveBeenLastCalledWith('nightly')
      expect(push).not.toHaveBeenCalled()
    })

    it('asks for an outage type before saving', async () => {
      const wrapper = await mountPage()
      ;(wrapper.vm as any).outage.type = undefined
      await wrapper.find('[data-test="save"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-test="editor-error"]').text()).toContain('choose an outage type')
      expect(saveScheduledOutage).not.toHaveBeenCalled()
    })

    // NMS-4952 follow-up: Cancel and Go Back used to drop unsaved edits silently
    it('leaves without asking when nothing changed', async () => {
      await mountPage()
      expect(leaveGuard?.()).toBe(true)
    })

    it('asks before leaving with unsaved changes, and stays on Keep editing', async () => {
      const wrapper = await mountPage()
      const vm = wrapper.vm as any
      wrapper.findComponent({ name: 'TimeSpanEditor' }).vm.$emit('add', { begins: '03:00:00', ends: '04:00:00' })
      await flushPromises()

      const stay = leaveGuard?.() as Promise<boolean>
      expect(vm.showLeaveConfirm).toBe(true)
      const dialog = wrapper.findAllComponents({ name: 'OnmsConfirmationDialog' })
        .find(d => d.props('title') === 'Discard Changes')!
      expect(dialog.props('cancelButtonText')).toBe('Keep editing')
      dialog.vm.$emit('cancel')
      expect(await stay).toBe(false)
      expect(vm.showLeaveConfirm).toBe(false)

      const leave = leaveGuard?.() as Promise<boolean>
      dialog.vm.$emit('ok')
      expect(await leave).toBe(true)
    })

    it('settles every navigation that waited on the dialog', async () => {
      const wrapper = await mountPage()
      wrapper.findComponent({ name: 'TimeSpanEditor' }).vm.$emit('add', { begins: '03:00:00', ends: '04:00:00' })
      await flushPromises()
      const first = leaveGuard?.() as Promise<boolean>
      const second = leaveGuard?.() as Promise<boolean>
      ;(wrapper.vm as any).settleLeave(false)
      expect(await Promise.all([first, second])).toEqual([false, false])
    })

    it('holds navigation while a save is running', async () => {
      let finishSave: () => void = () => {}
      vi.mocked(saveScheduledOutage).mockImplementation(() => new Promise<any>((resolve) => {
        finishSave = () => resolve(undefined)
      }))
      const wrapper = await mountPage()
      wrapper.findAllComponents({ name: 'NodeInterfacePicker' })[0].vm.$emit('remove', 0)
      await wrapper.find('[data-test="save"]').trigger('click')
      expect(leaveGuard?.()).toBe(false)
      finishSave()
      await flushPromises()
      expect(leaveGuard?.()).toBe(true)
    })

    it('treats the form as saved after a partial save failure reloads the matrix', async () => {
      vi.mocked(saveScheduledOutage).mockResolvedValue(undefined as any)
      vi.mocked(setPackageMembership).mockRejectedValueOnce(new Error('500'))
      const wrapper = await mountPage()
      wrapper.findComponent({ name: 'AppliesToMatrix' }).vm.$emit('togglePackage', 'pollerd', 'strafer', true)
      await flushPromises()
      await wrapper.find('[data-test="save"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-test="editor-error"]').text()).toContain('The outage was saved')
      expect(leaveGuard?.()).toBe(true)
    })

    it('asks the browser before a full page unload with unsaved changes', async () => {
      const wrapper = await mountPage()
      const clean = new Event('beforeunload', { cancelable: true })
      window.dispatchEvent(clean)
      expect(clean.defaultPrevented).toBe(false)

      wrapper.findComponent({ name: 'TimeSpanEditor' }).vm.$emit('add', { begins: '03:00:00', ends: '04:00:00' })
      await flushPromises()
      const dirty = new Event('beforeunload', { cancelable: true })
      window.dispatchEvent(dirty)
      expect(dirty.defaultPrevented).toBe(true)
    })

    it('counts an Applies To change as unsaved', async () => {
      const wrapper = await mountPage()
      wrapper.findComponent({ name: 'AppliesToMatrix' }).vm.$emit('togglePackage', 'pollerd', 'strafer', true)
      await flushPromises()
      expect(leaveGuard?.()).toBeInstanceOf(Promise)
    })

    it('does not ask again after a successful save', async () => {
      vi.mocked(saveScheduledOutage).mockResolvedValue(undefined as any)
      const wrapper = await mountPage()
      wrapper.findAllComponents({ name: 'NodeInterfacePicker' })[0].vm.$emit('remove', 0)
      await flushPromises()
      await wrapper.find('[data-test="save"]').trigger('click')
      await flushPromises()
      expect(push).toHaveBeenCalledWith({ path: '/scheduled-outages' })
      expect(leaveGuard?.()).toBe(true)
    })

    it('goes back to the list from the header Back and Cancel as router navigations, which the leave guard checks', async () => {
      const wrapper = await mountPage()
      const vm = wrapper.vm as any
      wrapper.findComponent({ name: 'TimeSpanEditor' }).vm.$emit('add', { begins: '03:00:00', ends: '04:00:00' })
      await flushPromises()

      await wrapper.find('[data-test="back-button"]').trigger('click')
      expect(push).toHaveBeenLastCalledWith({ name: 'Scheduled Outages' })
      await wrapper.find('[data-test="cancel-bottom"]').trigger('click')
      expect(push).toHaveBeenLastCalledWith({ path: '/scheduled-outages' })
      expect(push).toHaveBeenCalledTimes(2)

      // the router runs onBeforeRouteLeave on those navigations (push is mocked here, so run it as the router
      // would): with unsaved changes it asks first
      const stay = leaveGuard?.() as Promise<boolean>
      expect(vm.showLeaveConfirm).toBe(true)
      wrapper.findAllComponents({ name: 'OnmsConfirmationDialog' })
        .find(d => d.props('title') === 'Discard Changes')!.vm.$emit('cancel')
      expect(await stay).toBe(false)
    })
  })

  it('lets the page be left while it is still loading', () => {
    vi.mocked(getScheduledOutage).mockReturnValue(new Promise(() => {}))
    mount(ScheduledOutageEditor, { global: { plugins: [PrimeVue], stubs: { RouterLink: RouterLinkStub }}})
    expect(leaveGuard?.()).toBe(true)
  })

  it('lets a page that could not load be left without asking', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue(null)
    await mountPage()
    expect(leaveGuard?.()).toBe(true)
  })

  it('shows a long name in full in the heading', async () => {
    const long = `cc-${'x'.repeat(100)}`
    query = { name: long, new: 'true' }
    vi.mocked(scheduledOutageExists).mockResolvedValue(false)
    vi.mocked(getOutageApplicability).mockResolvedValue(EMPTY_APPLIES as any)
    const wrapper = await mountPage()
    expect(wrapper.get('[data-test=page-title]').text()).toBe(`New Scheduled Outage: ${long}`)
  })

  it('renders the saved nodes, interfaces and spans on the page itself', async () => {
    // unstubbed: the reported symptom was an opened outage that looked empty
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'weekly', time: [{ day: 'monday', begins: '01:00:00', ends: '02:00:00' }], node: [{ id: 5 }], interface: [{ address: '10.0.0.1' }]
    } as any)
    vi.mocked(getNodeLabels).mockResolvedValue({ 5: 'core-router' })
    const wrapper = mount(ScheduledOutageEditor, { global: { plugins: [PrimeVue], stubs: { RouterLink: RouterLinkStub, AppliesToMatrix: true }}})
    await flushPromises()

    expect(wrapper.find('[data-test="picker-node-item"]').text()).toContain('core-router (id 5)')
    expect(wrapper.find('[data-test="picker-interface-item"]').text()).toContain('10.0.0.1')
    expect(wrapper.find('[data-test="time-row"]').text()).toContain('Monday 01:00:00')
    expect(wrapper.find('[data-test="time-empty"]').exists()).toBe(false)
  })

  it('puts the outage name in the page title', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [], interface: [{ address: 'match-any' }]
    } as any)
    await mountPage()

    expect(pageItemName.value).toBe('nightly')
  })

  it('has no item name while the outage is still loading', async () => {
    vi.mocked(getScheduledOutage).mockReturnValue(new Promise(() => {}))
    await mountPage()

    expect(pageItemName.value).toBeNull()
  })

  it('has no item name when the outage cannot be loaded', async () => {
    vi.mocked(getScheduledOutage).mockResolvedValue(null)
    await mountPage()

    expect(pageItemName.value).toBeNull()
  })

  it('has no item name for a new outage', async () => {
    query = { name: 'brand-new', new: 'true' }
    await mountPage()

    expect(pageItemName.value).toBeNull()
  })

  it('names a "new" outage that turns out to exist, once it has loaded', async () => {
    query = { name: 'nightly', new: 'true' }
    vi.mocked(scheduledOutageExists).mockResolvedValue(true)
    vi.mocked(getScheduledOutage).mockResolvedValue({
      name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [], interface: [{ address: 'match-any' }]
    } as any)
    await mountPage()

    expect(pageItemName.value).toBe('nightly')
  })
})
