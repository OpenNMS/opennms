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

import DistributedMonitoringAbout from '@/components/DistributedMonitoring/DistributedMonitoringAbout.vue'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

describe('DistributedMonitoringAbout.vue', () => {
  it('explains Minions first and monitoring locations second, in the order of the tabs', () => {
    const wrapper = mount(DistributedMonitoringAbout)
    const sections = wrapper.findAll('.help-section').map(s => s.find('.section-heading').text())
    expect(sections).toEqual(['Minions', 'Monitoring locations'])
    const minions = wrapper.find('[data-test="about-minions"]').text()
    expect(minions).toContain('Unknown when OpenNMS has no node for the Minion in the Minions requisition, so it does not monitor the Minion.')
    expect(minions).toContain('org.opennms.minion.controller')
    expect(minions).toContain('a Minion that is up cannot be deleted')
    const locations = wrapper.find('[data-test="about-locations"]').text()
    expect(locations).toContain('Created automatically')
    expect(locations).toContain('Only possible with no nodes or Minions assigned.')
    expect(locations).not.toContain('typing')
  })
})
