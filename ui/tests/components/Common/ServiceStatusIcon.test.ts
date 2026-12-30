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

import ServiceStatusIcon from '@/components/Common/ServiceStatusIcon.vue'
import { ServiceStatus } from '@/lib/serviceStatus'
import { OnmsIcon } from '@opennms/onms-ui'
import Cancel from '@opennms/onms-ui/icons/action/Cancel.vue'
import Critical from '@opennms/onms-ui/icons/severity/Critical.vue'
import Major from '@opennms/onms-ui/icons/severity/Major.vue'
import Normal from '@opennms/onms-ui/icons/severity/Normal.vue'
import None from '@opennms/onms-ui/icons/severity/None.vue'
import Available from '@opennms/onms-ui/icons/status/Available.vue'
import Unavailable from '@opennms/onms-ui/icons/status/Unavailable.vue'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { toRaw } from 'vue'

const mountIcon = (props: { status: ServiceStatus, label?: string, size?: 'small' | 'medium' | 'large' }) => mount(ServiceStatusIcon, { props })

const iconOf = (wrapper: ReturnType<typeof mountIcon>) => toRaw(wrapper.findComponent(OnmsIcon).props('icon'))

describe('ServiceStatusIcon.vue', () => {
  it.each<[ServiceStatus, object, string, string]>([
    ['up', Available, '--onms-severity-normal-bg', 'Up'],
    ['down', Cancel, '--onms-severity-critical-bg', 'Down'],
    ['unknown', Unavailable, '--onms-severity-none-bg', 'Unknown']
  ])('shows %s with its own symbol in its color, named for it', (status, icon, colorVar, name) => {
    const wrapper = mountIcon({ status })

    expect(iconOf(wrapper)).toBe(icon)
    expect(wrapper.attributes('style')).toContain(`color: var(${colorVar})`)
    expect(wrapper.attributes('role')).toBe('img')
    expect(wrapper.attributes('aria-label')).toBe(name)
    expect(wrapper.attributes('data-status')).toBe(status)
  })

  // A status comes from outages: it borrows the severity colors, never a severity's symbol.
  it('never shows a severity symbol', () => {
    const severitySymbols = [Critical, Major, Normal, None]

    for (const status of ['up', 'down', 'unknown'] as const) {
      expect(severitySymbols).not.toContain(iconOf(mountIcon({ status })))
    }
  })

  it('takes a label and a size', () => {
    const wrapper = mountIcon({ status: 'down', label: 'ICMP down', size: 'small' })

    expect(wrapper.attributes('aria-label')).toBe('ICMP down')
    expect(wrapper.classes()).toContain('service-status-icon--small')
  })
})
