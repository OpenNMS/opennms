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
import ScheduledOutages from '@/containers/ScheduledOutages.vue'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  deleteScheduledOutage,
  getNodeLabels,
  getOutageApplicability,
  getScheduledOutages
} from '@/services/scheduledOutagesService'

const push = vi.fn()
vi.mock('vue-router', () => ({
  useRouter: () => ({ push })
}))

vi.mock('@/services/scheduledOutagesService', async importOriginal => ({
  outageNameProblem: (await importOriginal<typeof import('@/services/scheduledOutagesService')>()).outageNameProblem,
  getScheduledOutages: vi.fn(),
  getOutageApplicability: vi.fn(),
  getNodeLabels: vi.fn(),
  deleteScheduledOutage: vi.fn(),
  scheduledOutageErrorMessage: (_err: any, fallback: string) => fallback
}))

const OUTAGES = [
  { name: 'nightly', type: 'daily', time: [{ begins: '01:00:00', ends: '02:00:00' }], node: [{ id: 5 }], interface: [{ address: '10.0.0.1' }] },
  { name: 'everything', type: 'weekly', time: [], node: [], interface: [{ address: 'match-any' }] }
]

const APPLIES = {
  notifications: false,
  notificationCalendars: ['nightly'],
  pollers: [{ name: 'example1', applied: false, calendars: ['nightly'] }],
  thresholders: [{ name: 'mib2', applied: false, calendars: [] }],
  collectors: [{ name: 'vmware6', applied: false, calendars: ['everything'] }]
}

const mountPage = async () => {
  const wrapper = mount(ScheduledOutages, {
    global: {
      plugins: [PrimeVue],
      stubs: {
        RouterLink: RouterLinkStub,
        ScheduledOutagesAbout: true,
        // PrimeVue Dialog teleports to body, out of the wrapper's reach
        OnmsDialog: {
          props: ['visible', 'header'],
          template: '<div v-if="visible" class="dialog-stub"><slot /></div>'
        },
        OnmsConfirmationDialog: {
          props: ['visible'],
          emits: ['ok', 'cancel'],
          template: '<div v-if="visible" class="confirm-stub"><slot name="content" /><button data-test="confirm-ok" @click="$emit(\'ok\')">ok</button></div>'
        }
      }
    }
  })
  await flushPromises()
  return wrapper
}

describe('ScheduledOutages.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(getScheduledOutages).mockResolvedValue(OUTAGES as any)
    vi.mocked(getOutageApplicability).mockResolvedValue(APPLIES as any)
    vi.mocked(getNodeLabels).mockResolvedValue({ 5: 'core-router' })
  })

  it('titles the page in the page header, with the subtitle and the create button', async () => {
    const wrapper = await mountPage()

    const header = wrapper.findComponent(PageHeader)
    expect(header.props('title')).toBe('Scheduled Outages')
    expect(header.props('subtitle')).toBe('View and create scheduled outages.')
    expect(header.find('[data-test="create-outage"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About Scheduled Outages')
    expect(wrapper.find('.card-title').exists()).toBe(false)
  })

  it('derives every membership from a single name-less applies-to call', async () => {
    const wrapper = await mountPage()

    expect(getOutageApplicability).toHaveBeenCalledTimes(1)
    expect(getOutageApplicability).toHaveBeenCalledWith()

    const marks = wrapper.findAll('[data-test="applied-mark"]').map(m => m.attributes('aria-label'))
    // nightly: notifications + polling applied; everything: collection applied
    expect(marks.filter(m => m === 'applied').length).toBe(3)
  })

  it('renders memberships as unknown when applies-to cannot be read', async () => {
    vi.mocked(getOutageApplicability).mockResolvedValue(null)
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="outages-table"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="applies-error"]').text()).toContain('unknown')
    const marks = wrapper.findAll('[data-test="applied-mark"]').map(m => m.attributes('aria-label'))
    expect(marks.length).toBe(8)
    expect(marks.every(m => m === 'unknown')).toBe(true)
  })

  it('shows node labels and interface addresses in the selection column', async () => {
    const wrapper = await mountPage()
    const text = wrapper.find('[data-test="outages-table"]').text()
    expect(text).toContain('core-router')
    expect(text).toContain('10.0.0.1')
    expect(text).toContain('All nodes and interfaces')
  })

  // NMS-9646: the list showed only a span count, so a weekly day was never visible
  it('lists the time spans themselves, with the day of a weekly span', async () => {
    vi.mocked(getScheduledOutages).mockResolvedValue([
      ...OUTAGES,
      { name: 'friday', type: 'weekly', time: [
        { day: 'friday', begins: '22:25:00', ends: '22:40:00' },
        { day: 'monday', begins: '01:00:00', ends: '02:00:00' },
        { day: 'tuesday', begins: '01:00:00', ends: '02:00:00' }
      ], node: [{ id: 5 }], interface: [] }
    ] as any)
    const wrapper = await mountPage()
    const times = wrapper.findAll('[data-test="outage-times"]')
    expect(times[0].text()).toBe('01:00:00 → 02:00:00')
    expect(times[1].text()).toBe('--')
    expect(times[2].text()).toBe('Friday 22:25:00 → 22:40:00; Monday 01:00:00 → 02:00:00; +1 more')
    expect(times[2].attributes('title')).toContain('Tuesday 01:00:00 → 02:00:00')
    expect(wrapper.text()).not.toContain('null')
  })

  it('wraps long names instead of widening the table', async () => {
    const wrapper = await mountPage()
    expect(wrapper.find('[data-test="outage-name"]').classes()).toContain('wrap-cell')
  })

  it('reports a first-load failure without claiming a last known list', async () => {
    vi.mocked(getScheduledOutages).mockResolvedValue(null)
    const wrapper = await mountPage()
    expect(wrapper.find('[data-test="load-error"]').text()).toBe('Failed to load scheduled outages.')
    expect(wrapper.find('[data-test="outages-table"]').exists()).toBe(false)
  })

  it('creates through the dialog and routes to the editor', async () => {
    const wrapper = await mountPage()
    await wrapper.find('[data-test="create-outage"]').trigger('click')
    await wrapper.find('[data-test="new-name"]').setValue('maintenance')
    await wrapper.find('[data-test="create-confirm"]').trigger('click')

    expect(push).toHaveBeenCalledWith({ path: '/scheduled-outages/edit', query: { name: 'maintenance', new: 'true' }})
  })

  it('rejects a duplicate name in the create dialog', async () => {
    const wrapper = await mountPage()
    await wrapper.find('[data-test="create-outage"]').trigger('click')
    await wrapper.find('[data-test="new-name"]').setValue('nightly')
    await wrapper.find('[data-test="create-confirm"]').trigger('click')

    expect(push).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('already exists')
  })

  it('rejects a name with a slash, which the REST path cannot read back or delete', async () => {
    const wrapper = await mountPage()
    await wrapper.find('[data-test="create-outage"]').trigger('click')
    await wrapper.find('[data-test="new-name"]').setValue('rack/7')
    await wrapper.find('[data-test="create-confirm"]').trigger('click')

    expect(push).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('cannot contain a slash')
  })

  it('rejects reserved names and clears the error once the name changes', async () => {
    const wrapper = await mountPage()
    await wrapper.find('[data-test="create-outage"]').trigger('click')
    const input = wrapper.find('[data-test="new-name"]')
    for (const reserved of ['applies-to', '..']) {
      await input.setValue(reserved)
      await wrapper.find('[data-test="create-confirm"]').trigger('click')
      expect(wrapper.text()).toContain('is reserved')
    }
    await input.setValue('applies-to-rack')
    expect(wrapper.text()).not.toContain('is reserved')
    expect(push).not.toHaveBeenCalled()
  })

  it('trims the name and creates on Enter', async () => {
    const wrapper = await mountPage()
    await wrapper.find('[data-test="create-outage"]').trigger('click')
    const input = wrapper.find('[data-test="new-name"]')
    expect(input.attributes('autofocus')).toBeDefined()
    await input.setValue('  weekend  ')
    await input.trigger('keyup.enter')

    expect(push).toHaveBeenCalledWith({ path: '/scheduled-outages/edit', query: { name: 'weekend', new: 'true' }})
  })

  it('keeps a failed delete visible after the list reloads', async () => {
    vi.mocked(deleteScheduledOutage).mockRejectedValue(new Error('500'))
    const wrapper = await mountPage()
    await wrapper.findAll('[data-test="delete-outage"]')[0].trigger('click')
    await wrapper.find('[data-test="confirm-ok"]').trigger('click')
    await flushPromises()

    expect(deleteScheduledOutage).toHaveBeenCalledWith('nightly')
    expect(wrapper.find('[data-test="action-error"]').text()).toContain('Failed to delete the scheduled outage "nightly"')
    // the reload succeeded, so the table is still there and no load error shows
    expect(wrapper.find('[data-test="load-error"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="outages-table"]').exists()).toBe(true)
  })

  it('routes edit to the editor with the outage name', async () => {
    const wrapper = await mountPage()
    await wrapper.findAll('[data-test="edit-outage"]')[0].trigger('click')
    expect(push).toHaveBeenCalledWith({ path: '/scheduled-outages/edit', query: { name: 'nightly' }})
  })
})
