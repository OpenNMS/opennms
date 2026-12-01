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

/**
 * Normalize a MAC-like search value for matching/narrowing: lowercase, strip every non-hex
 * character (not just ':' and '-' — also '.', spaces, etc). This is a DELIBERATE DIFFERENCE from
 * the legacy backend's maclike behavior, not parity with it: legacy stripped only '[:-]', so a
 * Cisco-style dotted MAC like 'aabb.ccdd' never matched anything there. Stripping every non-hex
 * character means our maclike/snmpParm matching treats 'aabb.ccdd', 'aabb:ccdd', and 'aabbccdd' as
 * the same search, which is an improvement, not a port of the old behavior. Shared by the
 * client-side maclike match in useInterfaceListing.ts, components/Nodes/utils.ts's
 * buildSnmpNarrowing, and lib/nodeQuery.ts's buildMaclikeQuery so all three treat a given input identically.
 */
export const normalizeMacSearch = (mac: string): string => mac.replace(/[^0-9a-fA-F]/g, '').toLowerCase()
