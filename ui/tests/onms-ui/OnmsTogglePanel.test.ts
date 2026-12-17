import { OnmsTogglePanel } from '@opennms/onms-ui'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

const mountPanel = (props: Record<string, unknown> = {}, slots: Record<string, string> = {}) =>
  mount(OnmsTogglePanel, {
    props: { header: 'Advanced', collapsed: true, ...props } as never,
    global: { plugins: [PrimeVue] },
    slots
  })

describe('OnmsTogglePanel contract', () => {
  it('maps header and collapsed, always toggleable', () => {
    const panel = mountPanel().findComponent({ name: 'Panel' })
    expect(panel.props('header')).toBe('Advanced')
    expect(panel.props('collapsed')).toBe(true)
    expect(panel.props('toggleable')).toBe(true)
  })

  it('clicking the header emits update:collapsed with the negated value', async () => {
    const wrapper = mountPanel()
    await wrapper.find('.p-panel-header').trigger('click')
    expect(wrapper.emitted('update:collapsed')).toEqual([[false]])
  })

  it('clicking the built-in toggle button emits exactly once', async () => {
    const wrapper = mountPanel()
    await wrapper.find('.p-panel-toggle-button').trigger('click')
    expect(wrapper.emitted('update:collapsed')).toHaveLength(1)
  })

  it('forwards default and header slots', () => {
    const wrapper = mountPanel({ collapsed: false }, { header: '<h4 class="hdr">Steps</h4>', default: '<p class="body">body</p>' })
    expect(wrapper.find('.hdr').exists()).toBe(true)
    expect(wrapper.find('.body').exists()).toBe(true)
  })

  it('does not declare an unsafePt prop', () => {
    expect(Object.keys((OnmsTogglePanel as { props?: object }).props ?? {})).not.toContain('unsafePt')
  })
})
