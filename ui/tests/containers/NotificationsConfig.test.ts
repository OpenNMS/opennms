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
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useRoute, useRouter } from 'vue-router'

import PageHeader from '@/components/Layout/PageHeader.vue'
import NotificationsConfig from '@/containers/NotificationsConfig.vue'
import { useNotificationConfigStore } from '@/stores/notificationConfigStore'

vi.mock('vue-router', () => ({ useRoute: vi.fn(), useRouter: vi.fn() }))

let wrapper: VueWrapper<any>

const mountPage = async (query: Record<string, string> = {}) => {
  vi.mocked(useRoute).mockReturnValue({ query } as never)
  vi.mocked(useRouter).mockReturnValue({ push: vi.fn() } as never)
  const pinia = createTestingPinia({ createSpy: vi.fn })
  const store = useNotificationConfigStore(pinia)
  const ok = vi.fn().mockResolvedValue({ success: true, message: '' })
  store.getEventNotifications = ok
  store.getDestinationPaths = ok
  store.getPathOutages = ok
  store.getStatus = ok

  wrapper = mount(NotificationsConfig, {
    global: {
      plugins: [pinia, PrimeVue],
      stubs: { RouterLink: RouterLinkStub, EventNotificationsTab: true, DestinationPathsTab: true }
    }
  })
  await flushPromises()
  return wrapper
}

const helpButton = () => wrapper.find('[data-test="page-help-button"]')

describe('NotificationsConfig.vue', () => {
  afterEach(() => {
    // Unmount so PrimeVue TabList's orphaned setTimeout(updateInkBar) cannot fire against a torn-down DOM.
    wrapper?.unmount()
  })

  it('titles the page with a way back to Notifications', async () => {
    await mountPage()

    const header = wrapper.findComponent(PageHeader)
    expect(header.props('title')).toBe('Configure Notifications')
    expect(header.props('back')).toEqual({ label: 'Notifications', to: { name: 'Notifications' }})
    expect(header.props('crumbs')).toBeUndefined()
  })

  it('has no View Notifications control, since Back already goes there', async () => {
    await mountPage()

    expect(wrapper.find('[data-test="view-notifications-button"]').exists()).toBe(false)
  })

  it('shows the Path Outages help in the page header only while that tab is selected', async () => {
    await mountPage({ tab: 'path-outages' })

    expect(helpButton().attributes('aria-label')).toBe('About Path Outages')

    await wrapper.find('[data-test="tab-general"]').trigger('click')
    await flushPromises()

    expect(helpButton().attributes('aria-label')).toBe('About Notifications and Escalation')
  })

  it('opens the combined help on Path Outages: the page help in a panel, the tab help below it', async () => {
    await mountPage({ tab: 'path-outages' })

    await helpButton().trigger('click')
    await flushPromises()

    const stack = document.body.querySelector('[data-test="page-help-dialog"] [data-test="page-help-stack"]')
    expect(stack).not.toBeNull()
    const [panel, sectionHelp] = Array.from(stack!.children)
    expect(panel?.getAttribute('data-test')).toBe('page-help-page-panel')
    expect(panel?.textContent).toContain('About Notifications and Escalation')
    expect(sectionHelp?.querySelector('.path-outages-help')).not.toBeNull()
  })
})
