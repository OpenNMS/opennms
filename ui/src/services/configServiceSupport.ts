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

import axios from 'axios'
import { createFailureResult } from '@/types/validation'
import type { ValidationResult, ValidationResultWithPayload } from '@/types/validation'
import { serverMessage } from './serverMessage'

// Error handling shared by the configuration services that write with If-Match (thresholds, XML collector).

/**
 * A failed request as a result: the server's own message when it sent one (so validation failures such as
 * "ds-name ... is longer than 19 characters" reach the user verbatim), else the fallback; never an HTML error
 * page. Carries the HTTP status, so callers tell a 404 from a 500 and a stale copy (412) from an invalid change.
 */
export const failure = (error: unknown, fallbackMessage: string): ValidationResult => {
  console.error(fallbackMessage, error)
  const result = createFailureResult(serverMessage(error, fallbackMessage))
  if (axios.isAxiosError(error) && error.response) {
    result.status = error.response.status
  }
  return result
}

export const failureWithPayload = <T>(error: unknown, fallbackMessage: string): ValidationResultWithPayload<T> =>
  ({ ...failure(error, fallbackMessage), payload: undefined })
