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

import { severityColorVar, SeverityKey } from '@/lib/severity'

// The state of a monitored service as polling finds it, which outages record. It is not an alarm
// severity: an outage need not have an alarm, and an outage's alarm has a severity of its own (often
// not the one a status would borrow) and may be acknowledged or cleared while the outage goes on.
// So a status has its own symbols and names (ServiceStatusIcon) and borrows only the severity colors.

/** Up, down, or unknown: not polled, not monitored, or not known yet. */
export type ServiceStatus = 'up' | 'down' | 'unknown'

/**
 * The severity look whose colors a status borrows: up Normal's green, down Critical's red (as the
 * legacy pages colored a down service), unknown the grey of `none`. Only the colors: a status never
 * shows a severity's symbol or name.
 */
export const SERVICE_STATUS_COLORS: Readonly<Record<ServiceStatus, SeverityKey>> = {
  up: 'normal',
  down: 'critical',
  unknown: 'none'
}

/** The CSS custom property that holds the status's color: a --onms-severity-<key>-bg token. */
export const serviceStatusColorVar = (status: ServiceStatus): string => severityColorVar(SERVICE_STATUS_COLORS[status])

const NAMES: Readonly<Record<ServiceStatus, string>> = {
  up: 'Up',
  down: 'Down',
  unknown: 'Unknown'
}

/** The status for people to read, for example "Down". */
export const serviceStatusName = (status: ServiceStatus): string => NAMES[status]
