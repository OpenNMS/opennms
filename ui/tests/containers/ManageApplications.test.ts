import PageHeader from '@/components/Layout/PageHeader.vue'
import ManageApplications from '@/containers/ManageApplications.vue'
import API from '@/services'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/services', () => ({
  default: {
    listApplicationSummaries: vi.fn()
  }
}))

const mountPage = async () => {
  const pinia = createPinia()
  setActivePinia(pinia)
  const wrapper = mount(ManageApplications, {
    global: {
      plugins: [PrimeVue, pinia],
      stubs: { RouterLink: RouterLinkStub, ApplicationCreateDialog: true, ApplicationEditorDialog: true, ApplicationDeleteDialog: true }
    }
  })
  await flushPromises()
  return wrapper
}

describe('ManageApplications.vue (container)', () => {
  beforeEach(() => vi.clearAllMocks())

  it('loads the applications once and lists them under the page title', async () => {
    vi.mocked(API.listApplicationSummaries).mockResolvedValue({
      success: true,
      message: '',
      payload: [
        { id: 1, name: 'Billing', serviceCount: 0, perspectiveLocations: [] },
        { id: 2, name: 'Web Store', serviceCount: 3, perspectiveLocations: ['RDU'] }
      ]
    })
    const wrapper = await mountPage()
    expect(API.listApplicationSummaries).toHaveBeenCalledTimes(1)
    expect(wrapper.findComponent(PageHeader).props('title')).toBe('Manage Service Groups')
    expect(wrapper.findComponent(PageHeader).props('crumbs')).toBeUndefined()
    expect(wrapper.find('[data-test="page-help-button"]').attributes('aria-label')).toBe('About Service Groups')
    expect(wrapper.findAll('[data-test="application-name"]').map(name => name.text())).toEqual(['Billing', 'Web Store'])
    expect(wrapper.findAll('[data-test="service-count"]').map(count => count.text())).toEqual(['0', '3'])
  })

  it('says the list could not be loaded instead of showing an empty one', async () => {
    vi.mocked(API.listApplicationSummaries).mockResolvedValue({ success: false, message: 'Failed to load service groups.' })
    const wrapper = await mountPage()
    expect(wrapper.find('[data-test="empty-list"]').text()).toContain('Could not load service groups.')
    expect(wrapper.find('[data-test="application-name"]').exists()).toBe(false)
  })
})
