import ThresholdEditPage from '@/components/ThresholdConfiguration/Common/ThresholdEditPage.vue'
import PageHeader from '@/components/Layout/PageHeader.vue'
import { mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const { pushMock } = vi.hoisted(() => ({ pushMock: vi.fn() }))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: pushMock })
}))

describe('ThresholdEditPage.vue', () => {
  const back = { label: 'mib2', to: { name: 'Threshold Group Detail', params: { name: 'mib2' }}}
  const crumbs = [
    { label: 'Threshold Configuration', to: { name: 'Threshold Configuration', query: { tab: 'groups' }}},
    { label: 'mib2', to: back.to },
    { label: 'Edit' }
  ]

  const mountComponent = (props: Record<string, unknown> = {}) =>
    mount(ThresholdEditPage, {
      props: { title: 'Create New Threshold Group', sectionTitle: 'Basic Information', saveLabel: 'Create Threshold Group', back, crumbs, ...props },
      slots: { default: '<div data-test="slot-content">fields</div>' },
      global: { plugins: [PrimeVue], stubs: { RouterLink: RouterLinkStub }}
    })

  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows the title in the page header, then the section and the fields', () => {
    const wrapper = mountComponent()

    expect(wrapper.get('[data-test="page-title"]').text()).toBe('Create New Threshold Group')
    expect(wrapper.text()).toContain('Basic Information')
    expect(wrapper.find('[data-test="slot-content"]').exists()).toBe(true)
  })

  it('passes Back and the trail to the page header', () => {
    const header = mountComponent().findComponent(PageHeader)

    expect(header.props('title')).toBe('Create New Threshold Group')
    expect(header.props('back')).toEqual(back)
    expect(header.props('crumbs')).toEqual(crumbs)
  })

  it('has no Go Back button of its own: the header Back goes to the parent', async () => {
    const wrapper = mountComponent()

    expect(wrapper.find('[data-test="threshold-edit-back"]').exists()).toBe(false)

    await wrapper.get('[data-test="back-button"]').trigger('click')
    expect(pushMock).toHaveBeenCalledWith(back.to)
  })

  it('takes Back alone, with no trail, for a page with one parent', () => {
    const wrapper = mountComponent({ crumbs: undefined })

    expect(wrapper.find('[data-test="back-button"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="page-trail"]').exists()).toBe(false)
  })

  it('labels the buttons like the other edit pages', () => {
    const wrapper = mountComponent()

    expect(wrapper.find('[data-test="threshold-edit-cancel"]').text()).toBe('Cancel')
    expect(wrapper.find('[data-test="threshold-edit-save"]').text()).toBe('Create Threshold Group')
  })

  it('emits cancel and save', async () => {
    const wrapper = mountComponent()

    await wrapper.find('[data-test="threshold-edit-cancel"]').trigger('click')
    await wrapper.find('[data-test="threshold-edit-save"]').trigger('click')

    expect(wrapper.emitted('cancel')).toHaveLength(1)
    expect(wrapper.emitted('save')).toHaveLength(1)
  })

  it('disables save on request', () => {
    const wrapper = mountComponent({ saveDisabled: true })

    expect(wrapper.find('[data-test="threshold-edit-save"]').attributes('disabled')).toBeDefined()
  })

  it('shows only the not-found state with a way back', async () => {
    const wrapper = mountComponent({ notFoundMessage: 'Nothing here.' })

    expect(wrapper.find('[data-test="threshold-edit-not-found"]').text()).toContain('Nothing here.')
    expect(wrapper.find('[data-test="slot-content"]').exists()).toBe(false)

    await wrapper.find('[data-test="threshold-edit-not-found-back"]').trigger('click')
    expect(wrapper.emitted('back')).toHaveLength(1)
  })
})
