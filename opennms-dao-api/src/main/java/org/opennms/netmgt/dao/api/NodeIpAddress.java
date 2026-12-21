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
package org.opennms.netmgt.dao.api;

import java.net.InetAddress;
import java.util.Objects;

/**
 * The address of one IP interface and the node that has it.
 */
public final class NodeIpAddress {
    private final Integer nodeId;
    private final Integer interfaceId;
    private final String location;
    private final InetAddress ipAddress;
    private final String snmpPrimary;

    /**
     * @param nodeId the node ID
     * @param interfaceId the IP interface ID
     * @param location the monitoring location of the node
     * @param ipAddress the IP address of the interface
     * @param snmpPrimary the SNMP primary code of the interface: P, S, C or N
     */
    public NodeIpAddress(final Integer nodeId, final Integer interfaceId, final String location, final InetAddress ipAddress, final String snmpPrimary) {
        this.nodeId = nodeId;
        this.interfaceId = interfaceId;
        this.location = location;
        this.ipAddress = ipAddress;
        this.snmpPrimary = snmpPrimary;
    }

    public Integer getNodeId() {
        return nodeId;
    }

    public Integer getInterfaceId() {
        return interfaceId;
    }

    public String getLocation() {
        return location;
    }

    public InetAddress getIpAddress() {
        return ipAddress;
    }

    public String getSnmpPrimary() {
        return snmpPrimary;
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof NodeIpAddress)) {
            return false;
        }
        final NodeIpAddress that = (NodeIpAddress) obj;
        return Objects.equals(nodeId, that.nodeId)
                && Objects.equals(interfaceId, that.interfaceId)
                && Objects.equals(location, that.location)
                && Objects.equals(ipAddress, that.ipAddress)
                && Objects.equals(snmpPrimary, that.snmpPrimary);
    }

    @Override
    public int hashCode() {
        return Objects.hash(nodeId, interfaceId, location, ipAddress, snmpPrimary);
    }

    @Override
    public String toString() {
        return "NodeIpAddress[nodeId=" + nodeId + ", interfaceId=" + interfaceId + ", location=" + location
                + ", ipAddress=" + ipAddress + ", snmpPrimary=" + snmpPrimary + "]";
    }
}
