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
  graphsLocation,
  nodeCriteriaOf,
  pickerLocation,
  readQueryList,
  readReports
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

  describe('pickerLocation', () => {
    it('selects the node', () => {
      expect(pickerLocation('FS:FID')).toEqual({ path: '/resource-graphs', query: { node: 'FS:FID' }})
    })

    it('has no query without a node', () => {
      expect(pickerLocation()).toEqual({ path: '/resource-graphs' })
      expect(pickerLocation('')).toEqual({ path: '/resource-graphs' })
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

  describe('nodeCriteriaOf', () => {
    it('reads a database node id', () => {
      expect(nodeCriteriaOf('node[12].x[y]')).toBe('12')
      expect(nodeCriteriaOf('node[1]')).toBe('1')
    })

    it('reads a foreign source and id', () => {
      expect(nodeCriteriaOf('nodeSource[FS:FID].x[y]')).toBe('FS:FID')
    })

    it('unescapes the bracketed name', () => {
      expect(nodeCriteriaOf('nodeSource[FS:a\\]b].x[y]')).toBe('FS:a]b')
    })

    it('returns null for anything that is not under a node', () => {
      expect(nodeCriteriaOf('snmp[1]')).toBeNull()
      expect(nodeCriteriaOf('')).toBeNull()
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

    it('decodes %20 as a space', async () => {
      const router = makeRouter()
      await router.push('/resource-graphs/graphs?resourceId=node%5B1%5D.hrStorageIndex%5BC%3A%20Label%5D')
      expect(readQueryList(router.currentRoute.value.query.resourceId)).toEqual(['node[1].hrStorageIndex[C: Label]'])
    })
  })
})
