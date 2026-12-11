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


import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { EffectScope, KeepAlive, MaybeRefOrGetter, defineComponent, effectScope, h, nextTick, ref } from 'vue'
import { RouterView, createMemoryHistory, createRouter } from 'vue-router'
import usePageTitle, { installPageTitle, pageItemName, pageTitleOverride } from '@/composables/usePageTitle'

const scopes: EffectScope[] = []

/** Runs usePageTitle in its own scope, as a mounted page would. */
const publish = (...args: Parameters<typeof usePageTitle>) => {
  const scope = effectScope()
  scope.run(() => usePageTitle(...args))
  scopes.push(scope)
  return scope
}

describe('usePageTitle', () => {
  afterEach(() => {
    scopes.splice(0).forEach(scope => scope.stop())
  })

  it('publishes the getter value and follows its changes', async () => {
    const name = ref('a')
    publish(() => name.value)

    expect(pageItemName.value).toBe('a')

    name.value = 'b'
    await nextTick()

    expect(pageItemName.value).toBe('b')
  })

  it('treats blank names as none', () => {
    publish(() => '  ')

    expect(pageItemName.value).toBeNull()
  })

  it('clears the name when its scope is disposed', () => {
    const scope = publish(() => 'gone')
    scope.stop()

    expect(pageItemName.value).toBeNull()
  })

  it('does not clear a name another page has since published', () => {
    const oldPage = publish(() => 'old')
    publish(() => 'new')
    oldPage.stop()

    expect(pageItemName.value).toBe('new')
  })

  it('publishes a page title, and none when it is blank or not given', async () => {
    const title = ref('Edit Event Configuration')
    publish(() => 'Link Down', () => title.value)

    expect(pageTitleOverride.value).toBe('Edit Event Configuration')

    title.value = ' '
    await nextTick()
    expect(pageTitleOverride.value).toBeNull()

    publish(() => 'other')
    expect(pageTitleOverride.value).toBeNull()
  })
})

describe('installPageTitle', () => {
  afterEach(() => {
    scopes.splice(0).forEach(scope => scope.stop())
  })

  it('writes document.title after navigation', async () => {
    const page = { render: () => null }
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/', component: page, meta: { title: 'Home' }},
        { path: '/x', component: page }
      ]
    })
    const stop = installPageTitle(router)

    await router.push('/')
    await nextTick()
    expect(document.title).toBe('Home | OpenNMS Web Console')

    const item = publish(() => 'item')
    await nextTick()
    expect(document.title).toBe('item | Home | OpenNMS Web Console')

    item.stop()
    await router.push('/x')
    await nextTick()
    expect(document.title).toBe('OpenNMS Web Console')

    stop()
  })

  it('uses the page title in place of the route title', async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/', component: { render: () => null }, meta: { title: 'Event Configuration' }}]
    })
    const stop = installPageTitle(router)
    await router.push('/')

    const title = ref<string | null>('Edit Event Configuration')
    publish(() => 'Link Down', () => title.value)
    await nextTick()
    expect(document.title).toBe('Link Down | Edit Event Configuration | OpenNMS Web Console')

    title.value = null
    await nextTick()
    expect(document.title).toBe('Link Down | Event Configuration | OpenNMS Web Console')

    stop()
  })
})

describe('page title across RouterView page swaps', () => {
  const lateName = ref<string | null>(null)
  const keptName = ref('mapA')

  /** A route component that publishes the given name, as a page does. */
  const pageNamed = (itemName: MaybeRefOrGetter<string | null>, componentName?: string) =>
    defineComponent({
      name: componentName,
      setup() {
        usePageTitle(itemName)

        return () => h('div')
      }
    })

  const NodePage = pageNamed('nodeA')
  const GroupPage = pageNamed(lateName)
  const PlainPage = pageNamed(null)
  const KeptPage = pageNamed(keptName, 'KeptPage')

  // As App.vue renders its pages: through RouterView, keeping only the included pages alive.
  const App = defineComponent({
    setup: () => () => h(RouterView, null, {
      default: ({ Component }: { Component: unknown }) => h(KeepAlive, { include: 'KeptPage' }, [Component ? h(Component as never) : null])
    })
  })

  const mountApp = async (path: string) => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/node', component: NodePage, meta: { title: 'Node Details' }},
        { path: '/group', component: GroupPage, meta: { title: 'Threshold Group' }},
        { path: '/plain', component: PlainPage, meta: { title: 'Nodes' }},
        { path: '/kept', component: KeptPage, meta: { title: 'Map' }}
      ]
    })
    const stop = installPageTitle(router)
    await router.push(path)
    const wrapper = mount(App, { global: { plugins: [router] }})
    await flushPromises()

    return { router, cleanup: () => {
      wrapper.unmount(); stop()
    } }
  }

  afterEach(() => {
    lateName.value = null
    keptName.value = 'mapA'
    vi.restoreAllMocks()
  })

  it('never shows the outgoing page name in the next route title', async () => {
    const { router, cleanup } = await mountApp('/node')
    expect(document.title).toBe('nodeA | Node Details | OpenNMS Web Console')

    const writes: string[] = []
    vi.spyOn(document, 'title', 'set').mockImplementation((title: string) => {
      writes.push(title)
    })

    await router.push('/group')
    await flushPromises()
    lateName.value = 'grpB'
    await flushPromises()

    expect(writes.filter(title => title.includes('nodeA'))).toEqual([])
    expect(writes.at(-1)).toBe('grpB | Threshold Group | OpenNMS Web Console')
    cleanup()
  })

  it('drops a kept-alive page name while the page is hidden and brings it back when it is shown', async () => {
    const { router, cleanup } = await mountApp('/kept')
    expect(document.title).toBe('mapA | Map | OpenNMS Web Console')

    await router.push('/plain')
    await flushPromises()
    expect(document.title).toBe('Nodes | OpenNMS Web Console')

    // a hidden page doesn't publish, even when its name changes
    keptName.value = 'mapB'
    await flushPromises()
    expect(document.title).toBe('Nodes | OpenNMS Web Console')

    await router.push('/kept')
    await flushPromises()
    expect(document.title).toBe('mapB | Map | OpenNMS Web Console')
    cleanup()
  })
})
