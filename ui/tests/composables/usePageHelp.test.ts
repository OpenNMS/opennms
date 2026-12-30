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

import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { defineComponent, h, nextTick, ref } from 'vue'
import usePageHelp, { injectPageHelp, providePageHelp, PageHelpContext } from '@/composables/usePageHelp'
import { PageHelpEntry } from '@/types'
import { muteAppWarnings } from '../vueWarnings'

const entry = (title: string): PageHelpEntry => ({ title, component: defineComponent({ render: () => h('div') }) })

let ctx: PageHelpContext | undefined

afterEach(() => {
  vi.restoreAllMocks()
})

const Child = defineComponent({
  props: { help: { type: Object, required: true }, active: { type: Boolean, default: true }},
  setup(props) {
    usePageHelp(() => props.help as PageHelpEntry, { active: () => props.active })
    return () => h('span')
  }
})

const mountTree = (page: any, children: () => any[]) =>
  mount(defineComponent({
    setup() {
      ctx = providePageHelp(page)
      return () => h('div', children())
    }
  }))

describe('usePageHelp', () => {
  it('exposes the page entry and follows ref changes', async () => {
    const page = ref<PageHelpEntry | undefined>(entry('P1'))
    mountTree(page, () => [])
    expect(ctx!.page.value?.title).toBe('P1')
    page.value = entry('P2')
    await nextTick()
    expect(ctx!.page.value?.title).toBe('P2')
  })

  it('uses the most recent section and falls back on unmount', async () => {
    const showB = ref(false)
    mountTree(undefined, () => [
      h(Child, { help: entry('A') }),
      ...(showB.value ? [h(Child, { help: entry('B') })] : [])
    ])
    expect(ctx!.section.value?.title).toBe('A')
    showB.value = true
    await nextTick()
    expect(ctx!.section.value?.title).toBe('B')
    showB.value = false
    await nextTick()
    expect(ctx!.section.value?.title).toBe('A')
  })

  it('registers and unregisters as active toggles', async () => {
    const active = ref(true)
    mountTree(undefined, () => [
      h(Child, { help: entry('A') }),
      h(Child, { help: entry('B'), active: active.value })
    ])
    expect(ctx!.section.value?.title).toBe('B')
    active.value = false
    await nextTick()
    expect(ctx!.section.value?.title).toBe('A')
    active.value = true
    await nextTick()
    expect(ctx!.section.value?.title).toBe('B')
  })

  it('skips a top registration whose entry is undefined', async () => {
    const top = ref<PageHelpEntry | undefined>(undefined)
    mountTree(undefined, () => [
      h(Child, { help: entry('A') }),
      h(defineComponent({
        setup() {
          usePageHelp(() => top.value)
          return () => h('span')
        }
      }))
    ])
    expect(ctx!.section.value?.title).toBe('A')
    top.value = entry('B')
    await nextTick()
    expect(ctx!.section.value?.title).toBe('B')
  })

  it('does nothing and does not warn without a provider', () => {
    const wrapper = mount(Child, { props: { help: entry('A') }})
    expect(wrapper.exists()).toBe(true)
  })

  it('warns when called in the component that provides the registry, which registers nothing', () => {
    const warn = muteAppWarnings()
    mount(defineComponent({ setup() {
      ctx = providePageHelp()
      usePageHelp(entry('A'))
      return () => h('div')
    } }))
    expect(warn).toHaveBeenCalledWith(expect.stringContaining('usePageHelp: called in the component that calls providePageHelp'))
    expect(ctx!.section.value).toBeUndefined()
  })

  it('injectPageHelp returns undefined without a provider', () => {
    let result: PageHelpContext | undefined = ctx
    mount(defineComponent({ setup() {
      result = injectPageHelp(); return () => h('div')
    } }))
    expect(result).toBeUndefined()
  })
})
