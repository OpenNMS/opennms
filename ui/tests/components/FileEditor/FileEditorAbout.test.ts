import FileEditorAbout from '@/components/FileEditor/FileEditorAbout.vue'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

describe('FileEditorAbout.vue', () => {
  it('renders the help content', () => {
    const wrapper = mount(FileEditorAbout)
    expect(wrapper.text()).toContain('ROLE_FILESYSTEM_EDITOR')
    expect(wrapper.text()).toContain('etc-pristine')
  })
})
