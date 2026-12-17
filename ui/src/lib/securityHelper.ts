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

export const MASKED_PASSWORD = '******'

export const isMaskedPassword = (value: string): boolean => {
  return value === MASKED_PASSWORD
}

/**
 * True if the value of a header or parameter with this name is a credential, so the server masks it.
 * Mirrors SECRET_KEY in HttpCollectionSecrets.java.
 */
export const isSecretKey = (key?: string | null): boolean =>
  !!key && /(password|passwd|pwd|secret|token|authorization|api[-_]?key|cookie|credential)/i.test(key)
