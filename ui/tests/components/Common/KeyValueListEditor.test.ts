import KeyValueListEditor from '@/components/Common/KeyValueListEditor.vue'
import { mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'

type Entry = { key: string, value: string }

const mountEditor = (modelValue: Entry[], props: Record<string, unknown> = {}) =>
  mount(KeyValueListEditor, { props: { modelValue, idPrefix: 'kv', ...props }, global: { plugins: [PrimeVue] }})

describe('KeyValueListEditor.vue', () => {
  it('edits, adds and removes entries', async () => {
    const wrapper = mountEditor([{ key: 'a', value: '1' }, { key: 'b', value: '2' }])

    await wrapper.find('[data-test="kv-value-0"]').setValue('10')
    await wrapper.find('[data-test="kv-add"]').trigger('click')
    await wrapper.find('[data-test="kv-remove-0"]').trigger('click')

    const emitted = wrapper.emitted('update:modelValue') as Entry[][][]
    expect(emitted[0][0]).toEqual([{ key: 'a', value: '10' }, { key: 'b', value: '2' }])
    expect(emitted[1][0]).toEqual([{ key: 'a', value: '1' }, { key: 'b', value: '2' }, { key: '', value: '' }])
    expect(emitted[2][0]).toEqual([{ key: 'b', value: '2' }])
  })

  it('names the entries by itemLabel and keyLabel', () => {
    const wrapper = mountEditor([], { itemLabel: 'header', keyLabel: 'Name' })

    expect(wrapper.text()).toContain('No headers configured.')
    expect(wrapper.find('[data-test="kv-add"]').text()).toBe('Add header')
  })

  it('validates rows unless they are locked', () => {
    const validateEntry = (key: string) => (key ? undefined : 'Key is required.')
    const wrapper = mountEditor([{ key: '', value: 'x' }, { key: 'locked', value: '' }], { validateEntry, lockedKeys: ['locked'] })

    expect(wrapper.text()).toContain('Key is required.')
    expect(wrapper.find('[data-test="kv-key-1"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="kv-remove-1"]').attributes('disabled')).toBeDefined()
  })

  it('shows a message about the whole list', () => {
    const wrapper = mountEditor([], { error: 'Header \'a\' is defined more than once.' })

    expect(wrapper.find('[role="alert"]').text()).toBe('Header \'a\' is defined more than once.')
  })
})
