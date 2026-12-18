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


import { describe, expect, it } from 'vitest'
import { RouteRecordRaw, createMemoryHistory, createRouter } from 'vue-router'
import router from '@/main/router'
import { routeTitle } from '@/lib/pageTitle'

/** Paths of the routes that render a page but have no title of their own or from a parent. */
const untitled = (routes: readonly RouteRecordRaw[], inherited?: string): string[] =>
  routes.flatMap((route) => {
    const title = route.meta?.title?.trim() || inherited
    const rendersPage = 'component' in route || 'components' in route
    const own = rendersPage && !title ? [route.path] : []

    return [...own, ...untitled(route.children ?? [], title)]
  })

describe('route titles', () => {
  it('gives every route that renders a page a title, its own or inherited', () => {
    expect(untitled(router.options.routes)).toEqual([])
  })

  it.each([
    ['/', 'Home'],
    ['/map/nodes', 'Map'],
    ['/node/5', 'Node Details'],
    ['/node/5/interface/fe80::1%255', 'IP Interface'],
    ['/interface/349', 'IP Interface'],
    ['/zenith-connect/register', 'Zenith Connect Registration'],
    ['/resource-graphs/graphs', 'Resource Graphs'],
    ['/threshold-config/group/web/threshold/2/edit', 'Edit Threshold Definition'],
    ['/graph-collections/node/5', 'Graph Collection'],
    ['/event-config/create', 'Event Configuration'],
    ['/xml-collection-config/collection/x/source/0/edit', 'Edit XML Source']
  ])('resolves %s to %s', (path, title) => {
    expect(routeTitle(router.resolve(path))).toBe(title)
  })

  it('lets a plugin child route inherit the plugin title', () => {
    const stub = { render: () => null }
    const pluginRouter = createRouter({ history: createMemoryHistory(), routes: [] })
    pluginRouter.addRoute({ path: '/plugins/x/:a/:b', name: 'Plugin-x', component: stub, meta: { title: 'My Plugin' }})
    pluginRouter.addRoute('Plugin-x', { path: 'child', component: stub })

    expect(routeTitle(pluginRouter.resolve('/plugins/x/r/m/child'))).toBe('My Plugin')
  })
})
