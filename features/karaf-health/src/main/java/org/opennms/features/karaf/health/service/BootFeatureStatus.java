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
package org.opennms.features.karaf.health.service;

import java.util.List;

/**
 * The result of the Karaf extender's install of the boot features that do not wait for a
 * {@code .kar} file: the features listed in {@code etc/featuresBoot.d} and in the
 * {@code features.boot} files of the repositories.
 * <p>
 * The Karaf extender registers this service in OpenNMS core, and exports it to the OpenNMS
 * service registry. {@code KarafStartupMonitor} waits until {@link #isDone()} is {@code true},
 * and fails the startup if {@link #getErrors()} is not empty.
 */
public interface BootFeatureStatus {

    /**
     * @return {@code true} when the extender has finished the install, with or without errors
     */
    boolean isDone();

    /**
     * @return the errors that the extender reported before or during the install, in the order
     *         they occurred; empty if there were none. Errors of the features that wait for a
     *         {@code .kar} file are not included.
     */
    List<String> getErrors();
}
