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

/**
 * A monitored router, as read from the store. Times are milliseconds since the epoch.
 */
public class BmpRouterState {
    public long id;
    public String location;
    public String sourceAddress;
    public String bgpId;
    public Integer nodeId;
    public String nodeLabel;
    public String name;
    public String description;
    public String systemId;
    public boolean connected;
    public Long connectedAt;
    public Long disconnectedAt;
    public String termReason;
    public Long lastSeen;
    public int peers;
    public int peersUp;
}
