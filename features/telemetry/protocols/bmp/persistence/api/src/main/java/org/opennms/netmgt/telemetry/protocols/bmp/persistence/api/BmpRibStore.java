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
package org.opennms.netmgt.telemetry.protocols.bmp.persistence.api;

import java.time.Duration;
import java.util.List;

/**
 * Keeps the state of monitored routers, their peers and the routes in their RIBs.
 */
public interface BmpRibStore {

    /**
     * Applies the operations in order, in one transaction.
     *
     * @param history whether route changes are also appended to the route history
     */
    void apply(List<BmpRibOperation> operations, boolean history);

    /**
     * Marks every router as disconnected that the given system holds the session of. Used when a
     * listener starts or stops, as it does not report the sessions it lost on the way.
     */
    void disconnectRouters(String systemId, String reason);

    /**
     * The origin AS numbers of stored routes that bmp_asn_info has no entry for.
     */
    List<Long> findOriginAsnsWithoutInfo(int limit);

    /**
     * Removes path attributes no route refers to any more.
     *
     * @return the number of removed attribute sets
     */
    int removeUnusedPathAttributes(Duration minimumAge);

    /**
     * Creates the route history partitions of the coming days and drops those older than the retention.
     */
    void maintainRouteHistory(Duration retention);
}
