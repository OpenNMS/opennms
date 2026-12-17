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

export interface AboutInfo {
  displayVersion: string
  copyrightDates: string
  serverTime: string
  javaVersion: string
  javaRuntime: string
  javaSpecification: string
  javaVirtualMachine: string
  javaVirtualMachineSpecification: string
  operatingSystem: string
  osgiContainer: string
  servletContainer: string | null
  databaseType: string
  databaseVersion: string
  timeSeriesStrategy: string
  ipcStrategy: string
  // administrators only
  configuration?: AboutConfiguration | null
}

export interface AboutConfiguration {
  homeDirectory: string | null
  reportsDirectory: string | null
  storeByGroup: boolean
  storeByForeignSource: boolean
  // as set in opennms.properties, null when unset; not the live connectors
  jettyHttpHost: string | null
  jettyHttpPort: string | null
  jettyHttpsHost: string | null
  jettyHttpsPort: string | null
  syslogPort: number | null
}
