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

import java.util.Map;

/**
 * An entry of an address family that is not made of prefixes, as stored. What the entry holds is in
 * {@link #data}, by the names its family gives its fields. Times are milliseconds since the epoch.
 */
public class BmpNlriState {
    public long peerId;
    public String peerAddress;
    public Long peerAsn;
    public long routerId;
    public String routerName;
    public Integer nodeId;
    public String rib;
    public String family;
    public long pathId;
    public Long updated;
    /** Values are strings, numbers or booleans */
    public Map<String, Object> data;
    /** The node the entry itself is about, if the query was asked to find it. Not the node of the router that reports it. */
    public Integer entryNodeId;
    public String entryNodeLabel;
    public String origin;
    public String asPath;
    public String nextHop;
    public Long med;
    public Long localPref;
    public String communities;
    public String extCommunities;
    public String largeCommunities;
    public String clusterList;
    public String originatorId;
}
