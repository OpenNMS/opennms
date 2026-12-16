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

import { ipInterfaceStatus as pollingStatusLabel } from '@/components/Nodes/utils'
import { ServiceStatus } from '@/lib/serviceStatus'
import { plural } from '@/lib/utils'
import { IpInterfaceService } from '@/types'

// What the IP Interface page's banner says: the state of the interface's monitored services, as
// the legacy page's service table showed it, in one line. The state comes from outages, so it is a
// service status (down when any polled service is), not an alarm severity.

export interface IpInterfaceStatus {
  status: ServiceStatus
  message: string
}

/**
 * The banner's state. An interface that is not managed has nothing polled, whatever its services;
 * otherwise the polled services decide, and undefined means they are not known yet. Services that
 * are not polled (unmanaged, not monitored, suspended) are never down, so they are counted apart
 * rather than as up.
 */
export const computeIpInterfaceStatus = (
  isManaged: string | null,
  services: IpInterfaceService[] | undefined
): IpInterfaceStatus | undefined => {
  if (isManaged === 'N') {
    return { status: 'unknown', message: 'Not monitored' }
  }
  if (isManaged !== 'M') {
    return { status: 'unknown', message: `Not monitored (${pollingStatusLabel(isManaged)})` }
  }
  if (!services) {
    return undefined
  }
  if (services.length === 0) {
    return { status: 'unknown', message: 'No monitored services' }
  }

  const polled = services.filter(service => service.polled)
  const notPolled = services.length - polled.length

  if (polled.length === 0) {
    return { status: 'unknown', message: `No polled services (${notPolled} not polled)` }
  }

  // "polled" only says something when some services are not.
  const noun = notPolled > 0 ? 'polled service' : 'service'
  const suffix = notPolled > 0 ? ` (${notPolled} not polled)` : ''
  const down = polled.filter(service => service.down).map(service => service.name).sort()

  if (down.length > 0) {
    return {
      status: 'down',
      message: `${down.length} of ${plural(polled.length, noun)} down: ${down.join(', ')}${suffix}`
    }
  }

  return { status: 'up', message: `All ${plural(polled.length, noun)} up${suffix}` }
}
