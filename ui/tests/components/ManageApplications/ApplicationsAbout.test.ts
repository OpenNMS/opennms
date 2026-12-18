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

import ApplicationsAbout from '@/components/ManageApplications/ApplicationsAbout.vue'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

describe('ApplicationsAbout.vue', () => {
  it('explains applications and perspective locations', () => {
    const wrapper = mount(ApplicationsAbout)
    expect(wrapper.find('[data-test="about-applications"]').text()).toContain('collects monitored services')
    expect(wrapper.find('[data-test="about-perspectives"]').text()).toContain('perspective poller')
  })
})
