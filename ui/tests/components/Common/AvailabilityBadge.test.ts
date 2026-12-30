import AvailabilityBadge from '@/components/Common/AvailabilityBadge.vue'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

describe('AvailabilityBadge.vue', () => {
  it.each(['normal', 'warning', 'critical'] as const)('marks the %s level', (level) => {
    const wrapper = mount(AvailabilityBadge, { props: { text: '99%', level }})
    const badge = wrapper.get('[data-test="availability-badge"]')

    expect(badge.classes()).toContain('availability-badge')
    expect(badge.classes()).toContain(`availability-badge--${level}`)
    expect(badge.attributes('data-level')).toBe(level)
  })

  it('renders a plain span without a level', () => {
    const wrapper = mount(AvailabilityBadge, { props: { text: 'Unmanaged' }})

    expect(wrapper.element.tagName).toBe('SPAN')
    expect(wrapper.classes()).toEqual(['availability-badge'])
    expect(wrapper.attributes('data-level')).toBeUndefined()
    expect(wrapper.find('[data-test="availability-level"]').exists()).toBe(false)
    expect(wrapper.text()).toBe('Unmanaged')
  })

  it('renders the figure, then its level as text for assistive technology', () => {
    const wrapper = mount(AvailabilityBadge, { props: { text: '98.76%', level: 'warning' }})
    const level = wrapper.get('[data-test="availability-level"]')

    expect(level.classes()).toContain('visually-hidden')
    expect(level.text()).toBe('(warning)')
    expect(wrapper.element.textContent).toBe('98.76% (warning)')
  })
})
