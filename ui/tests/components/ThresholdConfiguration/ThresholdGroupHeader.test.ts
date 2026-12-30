import ThresholdGroupHeader from '@/components/ThresholdConfiguration/Group/ThresholdGroupHeader.vue'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

describe('ThresholdGroupHeader.vue', () => {
  const mountComponent = () =>
    mount(ThresholdGroupHeader, {
      props: { group: { name: 'mib2', rrdRepository: '/rrd', thresholds: [], expressions: [] }},
      global: { plugins: [PrimeVue], stubs: { ThresholdHelpDialog: true }}
    })

  it('leaves the way back and the group name to the page header', () => {
    const wrapper = mountComponent()

    expect(wrapper.find('[data-test="threshold-group-back"]').exists()).toBe(false)
    expect(wrapper.find('h2').exists()).toBe(false)
    expect(wrapper.get('[data-test="threshold-group-repository"]').text()).toBe('/rrd')
  })

  it('keeps the help icon local, at HelpBadge size', () => {
    const wrapper = mountComponent()

    expect(wrapper.get('[data-test="threshold-group-info-icon"]').classes()).toContain('onms-local-help')
  })

  it('asks to edit and delete the group', async () => {
    const wrapper = mountComponent()

    await wrapper.get('[data-test="threshold-group-edit"]').trigger('click')
    await wrapper.get('[data-test="threshold-group-delete"]').trigger('click')

    expect(wrapper.emitted('edit')).toHaveLength(1)
    expect(wrapper.emitted('delete')).toHaveLength(1)
  })
})
