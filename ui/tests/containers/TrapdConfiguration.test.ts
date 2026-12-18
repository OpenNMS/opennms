import PageHeader from '@/components/Layout/PageHeader.vue'
import TrapdConfiguration from '@/containers/TrapdConfiguration.vue'
import { validateTrapdXml } from '@/lib/trapdValidator'
import { useTrapdConfigStore } from '@/stores/trapdConfigStore'
import { createTestingPinia } from '@pinia/testing'
import { flushPromises, mount, RouterLinkStub, VueWrapper } from '@vue/test-utils'
import { setActivePinia } from 'pinia'
import PrimeVue from 'primevue/config'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const { showSnackBarMock } = vi.hoisted(() => ({
  showSnackBarMock: vi.fn()
}))

vi.mock('@/composables/useSnackbar', () => ({
  default: () => ({
    showSnackBar: showSnackBarMock
  })
}))

vi.mock('@/lib/trapdValidator', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/lib/trapdValidator')>()
  return {
    ...actual,
    validateTrapdXml: vi.fn()
  }
})

describe('TrapdConfiguration.vue', () => {
  let trapStore: ReturnType<typeof useTrapdConfigStore>

  const validateTrapdXmlMock = vi.mocked(validateTrapdXml)
  let wrapper: VueWrapper<any>
  const mountComponent = () => {
    wrapper = mount(TrapdConfiguration, {
      global: {
        plugins: [PrimeVue],
        stubs: {
          GeneralConfiguration: true,
          SnmpV3UserManagement: true,
          CreateSnmpV3User: true,
          TrapdAdvancedConfiguration: true,
          RouterLink: RouterLinkStub
        }
      }
    })
    return wrapper
  }

  // with the real tabs that register help
  const mountWithTabHelp = async () => {
    wrapper = mount(TrapdConfiguration, {
      global: {
        plugins: [PrimeVue],
        stubs: {
          CreateSnmpV3User: true,
          TrapdAdvancedConfiguration: true,
          RouterLink: RouterLinkStub
        }
      }
    })
    await flushPromises()
    return wrapper
  }

  const helpButton = () => wrapper.find('[data-test="page-help-button"]')

  beforeEach(() => {
    vi.clearAllMocks()
    setActivePinia(createTestingPinia({ stubActions: true }))
    trapStore = useTrapdConfigStore()
    trapStore.fetchTrapConfig = vi.fn().mockResolvedValue(undefined)
    validateTrapdXmlMock.mockReturnValue({ valid: true, errors: [] })
  })

  afterEach(() => {
    // Unmount so PrimeVue TabList's template refs are cleared before its
    // orphaned mounted() setTimeout(updateInkBar, 150) fires. Without this the
    // timer outlives the test file and runs against the torn-down happy-dom
    // environment, throwing "HTMLElement is not defined" (flaky on CI).
    wrapper?.unmount()
  })

  it('renders the page title in the page header, with no trail', () => {
    const wrapper = mountComponent()

    expect(wrapper.find('[data-test="page-title"]').text()).toBe('Trap Configuration')
    expect(wrapper.findComponent(PageHeader).props('title')).toBe('Trap Configuration')
    expect(wrapper.findComponent(PageHeader).props('crumbs')).toBeUndefined()
  })

  it('shows the selected tab\'s help in the page header and follows tab switches', async () => {
    trapStore.activeTab = 0
    await mountWithTabHelp()

    expect(helpButton().attributes('aria-label')).toBe('About Trap Listener Settings')

    trapStore.activeTab = 1
    await flushPromises()

    expect(helpButton().attributes('aria-label')).toBe('About SNMPv3 User Management')

    trapStore.activeTab = 2
    await flushPromises()

    expect(helpButton().exists()).toBe(false)
  })

  it('keeps the SNMPv3 user help while the user editor is open', async () => {
    trapStore.activeTab = 1
    trapStore.createUserDrawerState.visible = true
    await mountWithTabHelp()

    expect(helpButton().attributes('aria-label')).toBe('About SNMPv3 User Management')
  })

  it('calls fetchTrapConfig on mount', () => {
    mountComponent()
    expect(trapStore.fetchTrapConfig).toHaveBeenCalledTimes(1)
  })

  it('shows snackbar when initial fetch fails with Error', async () => {
    trapStore.fetchTrapConfig = vi.fn().mockRejectedValue(new Error('initial fetch failed'))

    mountComponent()
    await Promise.resolve()

    expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'initial fetch failed', error: true })
  })

  it('shows snackbar when initial fetch fails with non-Error', async () => {
    trapStore.fetchTrapConfig = vi.fn().mockRejectedValue('boom')

    mountComponent()
    await Promise.resolve()

    expect(showSnackBarMock).toHaveBeenCalledWith({ msg: 'Failed to retrieve trapd configuration.', error: true })
  })
})
