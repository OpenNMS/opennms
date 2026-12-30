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
 * A route in a monitored RIB, or a change to one when read from the history. Times are milliseconds since the epoch.
 */
public class BmpRouteState {
    public long peerId;
    public String peerAddress;
    public Long peerAsn;
    public long routerId;
    public String routerName;
    public Integer nodeId;
    public String rib;
    /** unicast, labeled-unicast or vpn */
    public String safi;
    public String distinguisher;
    public String prefix;
    public long pathId;
    public String labels;
    public Long updated;
    public Boolean withdrawn;
    public String origin;
    public String asPath;
    public Integer asPathLength;
    public Long originAs;
    public String originAsName;
    public String nextHop;
    public Long med;
    public Long localPref;
    public String aggregator;
    public String communities;
    public String extCommunities;
    public String largeCommunities;
    public String clusterList;
    public String originatorId;
    public Boolean atomicAggregate;
    public String rpki;
}
