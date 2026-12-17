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

import { enableAutoUnmount, mount } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { defineComponent, h, markRaw, nextTick } from 'vue'
import { afterEach, describe, expect, it } from 'vitest'

import PageHelpDialog from '@/components/Layout/PageHelpDialog.vue'

enableAutoUnmount(afterEach)

const PageHelp = defineComponent({ render: () => h('p', { class: 'page-help' }, 'page help text') })
const SectionHelp = defineComponent({ render: () => h('p', { class: 'section-help' }, 'section help text') })

const page = { title: 'Page', component: markRaw(PageHelp) }
const section = { title: 'Tab', component: markRaw(SectionHelp) }

// the dialog teleports to document.body
const mountDialog = async (props: Record<string, unknown>) => {
  const wrapper = mount(PageHelpDialog, {
    props: { visible: false, pageTitle: 'Manage SNMP Configuration', ...props } as never,
    global: { plugins: [PrimeVue] },
    attachTo: document.body
  })
  await wrapper.setProps({ visible: true })
  await nextTick()
  return wrapper
}

const body = () => document.body

const panel = () => body().querySelector('[data-test=page-help-page-panel]')

const expanded = () => panel()?.querySelector('.p-panel-toggle-button')?.getAttribute('aria-expanded')

describe('PageHelpDialog', () => {
  it('shows only the page help, without a panel', async () => {
    await mountDialog({ page })
    expect(body().querySelector('.page-help')).not.toBeNull()
    expect(body().querySelector('.section-help')).toBeNull()
    expect(panel()).toBeNull()
  })

  it('shows only the section help, headed by its title', async () => {
    await mountDialog({ section })
    expect(body().querySelector('.section-help')).not.toBeNull()
    expect(body().querySelector('.page-help')).toBeNull()
    expect(body().querySelector('[data-test=page-help-dialog]')?.textContent).toContain('About Tab')
  })

  it('puts the page help in a collapsed panel above the section help', async () => {
    await mountDialog({ page, section })
    expect(panel()).not.toBeNull()
    expect(panel()?.textContent).toContain('About Page')
    expect(expanded()).toBe('false')
    expect(body().querySelector('.section-help')).not.toBeNull()
  })

  it('stacks the section help under the page panel, not beside it in the help row', async () => {
    await mountDialog({ page, section })
    const stack = body().querySelector('[data-test=page-help-stack]')
    expect(stack).not.toBeNull()
    // the panel and the section help are the column's two children, in that order
    const [first, second] = Array.from(stack!.children)
    expect(first).toBe(panel())
    expect(second?.classList.contains('about-content')).toBe(true)
    expect(second?.querySelector('.section-help')).not.toBeNull()
    // the page help in the panel keeps its own help row, for its multi-column sections
    expect(panel()?.querySelector('.about-content .page-help')).not.toBeNull()
  })

  it('renders a single entry straight in the help row, without the stack', async () => {
    await mountDialog({ page })
    expect(body().querySelector('[data-test=page-help-stack]')).toBeNull()
    expect(body().querySelector('.about-content > .page-help')).not.toBeNull()
  })

  it('collapses the page panel again when reopened', async () => {
    const wrapper = await mountDialog({ page, section })
    panel()?.querySelector<HTMLElement>('.p-panel-header')?.click()
    await nextTick()
    expect(expanded()).toBe('true')

    await wrapper.setProps({ visible: false })
    await wrapper.setProps({ visible: true })
    await nextTick()
    expect(expanded()).toBe('false')
  })
})
