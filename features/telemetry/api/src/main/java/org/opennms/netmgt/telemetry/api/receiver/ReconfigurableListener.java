/*
 * Licensed to The OpenNMS Group, Inc (TOG) under one or more
 * contributor license agreements.  See the LICENSE.md file
 * distributed with this work for additional information
 * regarding copyright ownership.
 *
 * TOG licenses this file to You under the GNU Affero General
 * Public License Version 3 (the "License") or (at your option)
 * any later version.  You may not use this file except in
 * compliance with the License.  You may obtain a copy of the
 * License at:
 *
 *      https://www.gnu.org/licenses/agpl-3.0.txt
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
 * either express or implied.  See the License for the specific
 * language governing permissions and limitations under the
 * License.
 */
package org.opennms.netmgt.telemetry.api.receiver;

import java.util.Map;

/**
 * A {@link Listener} that can apply changed parameters while it is running.
 */
public interface ReconfigurableListener extends Listener {
    /**
     * Applies the new parameters without interrupting the listener.
     *
     * @return false if the listener has to be restarted for the change, in which case nothing was applied
     */
    boolean reconfigure(Map<String, String> oldParameters, Map<String, String> newParameters);
}
