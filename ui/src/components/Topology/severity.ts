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
 * Node color when no alarm status applies (no severity, or status hasn't
 * been fetched). Matches the default placed-node color on the canvas.
 */
/**
 * Deliberately theme-independent, unlike --onms-topology-accent. This value is
 * written into saved views and into graphology node attributes, so making it
 * follow the theme would mean a view composed in dark mode persisted different
 * colors from the same view composed in light mode.
 */
export const DEFAULT_NODE_COLOR = '#1f5fb0'

/**
 * OpenNMS severity -> canvas node color. WebGL nodes need a concrete hex, so
 * this is the topology canvas's own mapping, keyed by upper-cased severity name.
 */
const SEVERITY_COLORS: Record<string, string> = {
  CRITICAL: '#c9292c',
  MAJOR: '#ff8d00',
  MINOR: '#ffcc00',
  WARNING: '#fff200',
  NORMAL: '#3bb44a',
  INDETERMINATE: '#999999',
  CLEARED: '#bdbdbd'
}

/** Color for a single severity, falling back to the default node color. */
export const severityColor = (severity?: string): string => {
  if (!severity) {
    return DEFAULT_NODE_COLOR
  }
  return SEVERITY_COLORS[severity.toUpperCase()] ?? DEFAULT_NODE_COLOR
}
