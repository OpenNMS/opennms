import ThresholdConfiguration from '@/containers/ThresholdConfiguration.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { useThreshdConfigurationStore } from '@/stores/threshdConfigurationStore'
import { useThresholdGroupStore } from '@/stores/thresholdGroupStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import { setActivePinia } from 'pinia'
import PrimeVue from 'primevue/config'
import { createMemoryHistory, createRouter, Router } from 'vue-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const { showSnackBarMock } = vi.hoisted(() => ({ showSnackBarMock: vi.fn() }))

vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({ showSnackBar: showSnackBarMock })
}))

describe('ThresholdConfiguration.vue', () => {
  let groupStore: ReturnType<typeof useThresholdGroupStore>
  let threshdStore: ReturnType<typeof useThreshdConfigurationStore>
  let wrapper: VueWrapper<any>

  const ok = { success: true, message: '' }

  const mountComponent = () => {
    wrapper = mount(ThresholdConfiguration, {
      global: {
        plugins: [PrimeVue],
        stubs: {
          RouterLink: RouterLinkStub,
          ThresholdConfigTabContainer: true
        }
      }
    })
    return wrapper
  }

  // with the real tab container, which keeps the selected tab in the URL
  const mountWithTabs = async (tab: string) => {
    const router: Router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/threshold-config', name: 'ThresholdConfiguration', component: ThresholdConfiguration }]
    })
    await router.push({ path: '/threshold-config', query: { tab }})
    wrapper = mount(ThresholdConfiguration, {
      global: {
        plugins: [PrimeVue, router],
        stubs: {
          ThresholdGroupsTable: true,
          ThresholdPackagesTable: true,
          ThresholdConfigTransferTab: true
        }
      }
    })
    await flushPromises()
    return { wrapper, router }
  }

  const helpButton = () => wrapper.find('[data-test="page-help-button"]')

  beforeEach(() => {
    vi.clearAllMocks()
    setActivePinia(createTestingPinia({ stubActions: true }))
    groupStore = useThresholdGroupStore()
    threshdStore = useThreshdConfigurationStore()
    groupStore.fetchGroups = vi.fn().mockResolvedValue(ok)
    groupStore.fetchMetadata = vi.fn().mockResolvedValue(ok)
    threshdStore.fetchConfiguration = vi.fn().mockResolvedValue(ok)
  })

  afterEach(() => {
    // Unmount so PrimeVue TabList's orphaned setTimeout(updateInkBar) cannot fire against a torn-down DOM.
    wrapper?.unmount()
  })

  it('renders the heading the admin page and menu smoke tests look for, with no trail', () => {
    const wrapper = mountComponent()

    expect(wrapper.find('[data-test="page-title"]').text()).toBe('Threshold Configuration')
    expect(wrapper.findComponent(PageHeader).props('title')).toBe('Threshold Configuration')
    expect(wrapper.findComponent(PageHeader).props('crumbs')).toBeUndefined()
  })

  it('shows the selected tab\'s help in the page header and follows tab switches', async () => {
    const { router } = await mountWithTabs('groups')

    expect(helpButton().attributes('aria-label')).toBe('About Threshold Groups')

    await router.replace({ query: { tab: 'packages' }})
    await flushPromises()

    expect(helpButton().attributes('aria-label')).toBe('About Threshd Packages')

    await router.replace({ query: { tab: 'transfer' }})
    await flushPromises()

    expect(helpButton().exists()).toBe(false)
  })

  it('loads both configurations on mount', async () => {
    mountComponent()
    await new Promise(resolve => setTimeout(resolve))

    expect(groupStore.fetchGroups).toHaveBeenCalledTimes(1)
    expect(threshdStore.fetchConfiguration).toHaveBeenCalledTimes(1)
    expect(groupStore.fetchMetadata).toHaveBeenCalledTimes(1)
  })

  it('reports a failure but still loads the other configuration', async () => {
    // The two documents are independent; one being unreadable should not blank out the whole page.
    groupStore.fetchGroups = vi.fn().mockResolvedValue({ success: false, message: 'No thresholding configuration.' })

    mountComponent()
    await new Promise(resolve => setTimeout(resolve))

    expect(threshdStore.fetchConfiguration).toHaveBeenCalled()
    expect(showSnackBarMock).toHaveBeenCalledWith(
      expect.objectContaining({ msg: 'No thresholding configuration.', error: true })
    )
  })

  it('says nothing when both loads succeed', async () => {
    mountComponent()
    await new Promise(resolve => setTimeout(resolve))

    expect(showSnackBarMock).not.toHaveBeenCalled()
  })
})
