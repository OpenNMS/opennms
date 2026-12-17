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
import { createMemoryHistory, createRouter } from 'vue-router'
import {
  forecastLocation,
  graphsLocation,
  nodeGraphsLocation,
  pickerHash,
  pickerLocation,
  readGraphsRequest,
  readQueryList,
  readReports,
  singleGraphLocation
} from '@/lib/resourceGraphLinks'

describe('resourceGraphLinks', () => {
  describe('graphsLocation', () => {
    it('puts the resource ids in a repeatable query parameter', () => {
      expect(graphsLocation(['node[1].responseTime[10.0.0.1]'])).toEqual({
        path: '/resource-graphs/graphs',
        query: { resourceId: ['node[1].responseTime[10.0.0.1]'] }
      })
    })

    it('adds reports when there are some', () => {
      expect(graphsLocation(['node[1].responseTime[10.0.0.1]'], ['icmp'])).toEqual({
        path: '/resource-graphs/graphs',
        query: { resourceId: ['node[1].responseTime[10.0.0.1]'], reports: ['icmp'] }
      })
    })

    it('leaves reports out when the list is empty', () => {
      const location = graphsLocation(['node[1].responseTime[10.0.0.1]'], []) as { query: Record<string, unknown> }
      expect(location.query).not.toHaveProperty('reports')
    })
  })

  describe('nodeGraphsLocation', () => {
    it('names the node', () => {
      expect(nodeGraphsLocation('FS:FID')).toEqual({ path: '/resource-graphs/graphs', query: { node: 'FS:FID' }})
    })

    it('adds reports when there are some', () => {
      expect(nodeGraphsLocation('1', ['icmp'])).toEqual({ path: '/resource-graphs/graphs', query: { node: '1', reports: ['icmp'] }})
      expect(nodeGraphsLocation('1', [])).toEqual({ path: '/resource-graphs/graphs', query: { node: '1' }})
    })
  })

  describe('singleGraphLocation and forecastLocation', () => {
    it('encode each part as one path segment', () => {
      expect(singleGraphLocation('C: /var', 'hrStorage', 'node[1].hrStorageIndex[/var]')).toEqual({
        path: '/resource-graphs/graphs/C%3A%20%2Fvar/hrStorage/node%5B1%5D.hrStorageIndex%5B%2Fvar%5D'
      })
      expect(forecastLocation('one', 'icmp', 'node[1].responseTime[10.0.0.1]')).toEqual({
        path: '/resource-graphs/forecast/one/icmp/node%5B1%5D.responseTime%5B10.0.0.1%5D'
      })
    })
  })

  describe('readGraphsRequest', () => {
    it('reads resource ids and reports', () => {
      expect(readGraphsRequest({ resourceId: ['a', 'b'], reports: 'icmp' }))
        .toEqual({ kind: 'resources', resourceIds: ['a', 'b'], reports: ['icmp'] })
    })

    it('reads a node', () => {
      expect(readGraphsRequest({ node: '1' })).toEqual({ kind: 'node', node: '1', reports: null })
      expect(readGraphsRequest({ node: ' 1 ', reports: 'all' })).toEqual({ kind: 'node', node: '1', reports: null })
    })

    it('reads the resource ids when a node is given too', () => {
      expect(readGraphsRequest({ node: '1', resourceId: 'a', reports: 'icmp' }))
        .toEqual({ kind: 'resources', resourceIds: ['a'], reports: ['icmp'] })
    })

    it('is null when the query names nothing to graph', () => {
      expect(readGraphsRequest({})).toBeNull()
      expect(readGraphsRequest({ node: '', resourceId: [' '] })).toBeNull()
    })
  })

  describe('pickerLocation', () => {
    it('selects the node', () => {
      expect(pickerLocation('FS:FID')).toEqual({ path: '/resource-graphs', query: { node: 'FS:FID' }})
    })

    it('has no query without a node', () => {
      expect(pickerLocation()).toEqual({ path: '/resource-graphs' })
      expect(pickerLocation('')).toEqual({ path: '/resource-graphs' })
    })
  })

  describe('pickerHash', () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/resource-graphs', component: { template: '<div />' }}]
    })

    it('is the hash of the picker with the node selected', () => {
      expect(pickerHash('42')).toBe('#/resource-graphs?node=42')
    })

    // The router reads it back as pickerLocation wrote it, whatever the node criteria hold.
    it.each(['42', 'FS:FID', 'a b+c&d'])('reads back as pickerLocation for %s', (node) => {
      const resolved = router.resolve(pickerHash(node).slice(1))

      expect(resolved.path).toBe('/resource-graphs')
      expect(resolved.query).toEqual((pickerLocation(node) as { query: object }).query)
    })
  })

  describe('readQueryList', () => {
    it('always returns an array', () => {
      expect(readQueryList(undefined)).toEqual([])
      expect(readQueryList('a')).toEqual(['a'])
    })

    it('drops null and blank values and duplicates, keeping first-seen order', () => {
      expect(readQueryList(['a', null, ' ', 'b', 'a'])).toEqual(['a', 'b'])
    })
  })

  describe('readReports', () => {
    it('means all graphs when reports is missing or names all', () => {
      expect(readReports({})).toBeNull()
      expect(readReports({ reports: ['all'] })).toBeNull()
      expect(readReports({ reports: ['icmp', 'all'] })).toBeNull()
    })

    it('returns the named reports', () => {
      expect(readReports({ reports: ['icmp', 'http'] })).toEqual(['icmp', 'http'])
    })
  })

  describe('through a real router', () => {
    const makeRouter = () => createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/resource-graphs/graphs', component: { render: () => null }}]
    })

    it('reads back the ids it was given', async () => {
      const ids = ['node[1].hrStorageIndex[C: Label]', 'nodeSource[FS:a\\]b].x[y]', 'node[1].x[a/b]']
      const router = makeRouter()
      await router.push(graphsLocation(ids))
      expect(readQueryList(router.currentRoute.value.query.resourceId)).toEqual(ids)
    })

    it('decodes + as a space, as Java URLEncoder writes one', async () => {
      const router = makeRouter()
      await router.push('/resource-graphs/graphs?resourceId=node%5B1%5D.hrStorageIndex%5BC%3A+Label%5D')
      expect(readQueryList(router.currentRoute.value.query.resourceId)).toEqual(['node[1].hrStorageIndex[C: Label]'])
    })

    it('keeps a literal + sent as %2B, and writes one that way', async () => {
      const id = 'node[1].x[a+b]'
      const router = makeRouter()
      await router.push('/resource-graphs/graphs?resourceId=node%5B1%5D.x%5Ba%2Bb%5D')
      expect(readQueryList(router.currentRoute.value.query.resourceId)).toEqual([id])

      await router.push(graphsLocation([id, 'node[1].x[c d]']))
      expect(router.currentRoute.value.fullPath).toContain('a%2Bb')
      expect(readQueryList(router.currentRoute.value.query.resourceId)).toEqual([id, 'node[1].x[c d]'])
    })

    it('reads back the node it was given', async () => {
      const router = makeRouter()
      await router.push(nodeGraphsLocation('FS a+b:1', ['icmp']))
      expect(readGraphsRequest(router.currentRoute.value.query)).toEqual({ kind: 'node', node: 'FS a+b:1', reports: ['icmp'] })
    })

    it('decodes %20 as a space', async () => {
      const router = makeRouter()
      await router.push('/resource-graphs/graphs?resourceId=node%5B1%5D.hrStorageIndex%5BC%3A%20Label%5D')
      expect(readQueryList(router.currentRoute.value.query.resourceId)).toEqual(['node[1].hrStorageIndex[C: Label]'])
    })
  })
})
