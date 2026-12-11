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


import { afterEach, describe, expect, it } from 'vitest'
import { EffectScope, effectScope, nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import usePageTitle, { installPageTitle, pageItemName } from '@/composables/usePageTitle'

const scopes: EffectScope[] = []

/** Runs usePageTitle in its own scope, as a mounted page would. */
const publish = (itemName: Parameters<typeof usePageTitle>[0]) => {
  const scope = effectScope()
  scope.run(() => usePageTitle(itemName))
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
})
