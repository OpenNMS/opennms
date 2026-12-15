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

import { computeIpInterfaceStatus } from '@/components/Nodes/IpInterfaces/ipInterfaceStatus'
import { describe, expect, it } from 'vitest'

const svc = (name: string, down = false) => ({ name, polled: true, down })
const unpolled = (name: string) => ({ name, polled: false, down: false })

describe('computeIpInterfaceStatus', () => {
  it('says an interface that is not managed is not monitored, and why', () => {
    expect(computeIpInterfaceStatus('U', [svc('ICMP')])).toEqual({ severity: 'none', message: 'Not monitored (Unmanaged)' })
    expect(computeIpInterfaceStatus('F', [])).toEqual({ severity: 'none', message: 'Not monitored (Forced Unmanaged)' })
    expect(computeIpInterfaceStatus(null, [])).toEqual({ severity: 'none', message: 'Not monitored (Unknown)' })
  })

  it('does not repeat itself for an interface whose polling status is Not Monitored', () => {
    expect(computeIpInterfaceStatus('N', [svc('ICMP')])).toEqual({ severity: 'none', message: 'Not monitored' })
  })

  it('says a managed interface with no services has none monitored', () => {
    expect(computeIpInterfaceStatus('M', [])).toEqual({ severity: 'none', message: 'No monitored services' })
  })

  it('names the services that are down, sorted, as a major problem', () => {
    expect(computeIpInterfaceStatus('M', [svc('SNMP', true), svc('HTTP'), svc('ICMP', true)])).toEqual({
      severity: 'major',
      message: '2 of 3 services down: ICMP, SNMP'
    })
  })

  it('says all are up, as normal', () => {
    expect(computeIpInterfaceStatus('M', [svc('ICMP'), svc('SNMP')])).toEqual({ severity: 'normal', message: 'All 2 services up' })
    expect(computeIpInterfaceStatus('M', [svc('ICMP')])).toEqual({ severity: 'normal', message: 'All 1 service up' })
  })

  it('counts the services that are not polled apart, rather than as up', () => {
    expect(computeIpInterfaceStatus('M', [svc('ICMP'), unpolled('HTTP'), unpolled('SNMP')])).toEqual({
      severity: 'normal',
      message: 'All 1 polled service up (2 not polled)'
    })
  })

  it('names the polled services that are down, and counts those that are not polled', () => {
    expect(computeIpInterfaceStatus('M', [svc('ICMP'), svc('HTTP', true), unpolled('SNMP')])).toEqual({
      severity: 'major',
      message: '1 of 2 polled services down: HTTP (1 not polled)'
    })
  })

  it('says a managed interface whose services are all not polled has none polled', () => {
    expect(computeIpInterfaceStatus('M', [unpolled('HTTP'), unpolled('SNMP')])).toEqual({
      severity: 'none',
      message: 'No polled services (2 not polled)'
    })
  })

  it('has nothing to say before the services are known', () => {
    expect(computeIpInterfaceStatus('M', undefined)).toBeUndefined()
  })
})
