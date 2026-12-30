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

/**
 * An active node with one of its SNMP primary interfaces, without the node entity.
 *
 * @param nodeId the node ID
 * @param label the node label
 * @param ipAddress the IP address of the SNMP primary interface
 * @param sysObjectId the sysObjectId of the node
 * @param sysName the sysName of the node
 * @param location the name of the monitoring location of the node
 */
public record SnmpPrimaryNode(Integer nodeId, String label, InetAddress ipAddress, String sysObjectId, String sysName, String location) {
}
