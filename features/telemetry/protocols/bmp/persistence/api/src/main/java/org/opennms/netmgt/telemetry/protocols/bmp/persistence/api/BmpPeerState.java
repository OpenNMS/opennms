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
 * A BGP session of a monitored router, or its own table, as read from the store. Times are milliseconds since the epoch.
 */
public class BmpPeerState {
    public long id;
    public long routerId;
    public String routerName;
    public Integer nodeId;
    public String nodeLabel;
    public String type;
    public String distinguisher;
    public String address;
    public Long asn;
    public String asName;
    public String bgpId;
    public String hostname;
    public String tableName;
    public String localAddress;
    public Integer localPort;
    public Integer remotePort;
    public Long localAsn;
    public String localBgpId;
    public Integer holdTimeSent;
    public Integer holdTimeReceived;
    public String capabilitiesSent;
    public String capabilitiesReceived;
    public boolean up;
    public Long lastUp;
    public Long lastDown;
    public String downReason;
    public Integer peerNodeId;
    public String peerNodeLabel;
    public java.util.Map<String, Long> routes;
}
