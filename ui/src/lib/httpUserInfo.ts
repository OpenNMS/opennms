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


/** The user-info of a URL, user:password. */
export interface UserInfoParts {
  user: string
  password: string
}

/**
 * Splits a user-info at the first colon that is not part of a placeholder such as ${scv:alias:username}.
 * Mirrors HttpCollectionSecrets.UserInfo.parse.
 */
export const splitUserInfo = (userInfo?: string | null): UserInfoParts => {
  const text = userInfo ?? ''
  let depth = 0
  for (let i = 0; i < text.length; i++) {
    const c = text[i]
    if (c === '$' && text[i + 1] === '{') {
      depth++
      i++
    } else if (c === '}' && depth > 0) {
      depth--
    } else if (c === ':' && depth === 0) {
      return { user: text.substring(0, i), password: text.substring(i + 1) }
    }
  }
  return { user: text, password: '' }
}

/** Joins user and password to a user-info; null if both are empty, so the URL has none. */
export const joinUserInfo = (user: string, password: string): string | null => {
  if (!user && !password) {
    return null
  }
  return password ? `${user}:${password}` : user
}
