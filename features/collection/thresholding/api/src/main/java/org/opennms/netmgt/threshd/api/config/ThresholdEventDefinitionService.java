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
package org.opennms.netmgt.threshd.api.config;

import java.util.Collection;

import org.opennms.netmgt.config.threshd.Basethresholddef;

/** Keeps the event configuration in step with the user-defined UEIs of threshold definitions. */
public interface ThresholdEventDefinitionService {

    /**
     * Makes sure the event configuration has a definition for the triggered UEI and the rearmed UEI of each
     * given threshold definition, and creates the definitions that are missing. All of them are saved in one
     * transaction.
     *
     * <p>The definitions are committed when this method returns. They stay when the caller then fails to
     * store the threshold configuration; the next call finds them and does not create them again.</p>
     *
     * <p>This does not reload the event configuration into memory. The caller does that one time, with
     * {@link #reloadEventDefinitions()}, when this method returns true.</p>
     *
     * @param author the name that the created event definitions are attributed to
     * @return true when at least one event definition was created
     */
    boolean ensureEventDefinitions(Collection<? extends Basethresholddef> defs, String author);

    /** Reloads the event configuration into memory. The reload is asynchronous. */
    void reloadEventDefinitions();
}
