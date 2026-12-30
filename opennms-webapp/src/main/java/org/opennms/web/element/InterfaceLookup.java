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
package org.opennms.web.element;

import java.net.InetAddress;

import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.web.api.InterfaceAddresses;

/**
 * The node and IP interface that a page's {@code node} and {@code ipAddr} parameters name, or why there
 * is none.
 *
 * @param node the node, or null; set even if it has no such interface, so that the page can link to it
 * @param ipInterface the interface, or null when there is a problem
 * @param problem what to tell the user, or null when the interface was found. It repeats the parameters
 *     as they were sent, so the page must escape it.
 */
public record InterfaceLookup(OnmsNode node, OnmsIpInterface ipInterface, String problem) {

    /**
     * Finds the node by its id or {@code foreignSource:foreignId}, as the other node pages do, then its
     * interface by the full address ({@link InterfaceAddresses#findInterface}): an IPv6 scope counts, and
     * an IPv6 address without one finds the node's only interface with it.
     *
     * @param ambiguityHint ends the message for an address that several interfaces share, and says how to
     *     choose one
     */
    public static InterfaceLookup resolve(final NetworkElementFactoryInterface factory, final String nodeParam,
                                          final String ipAddr, final String ambiguityHint) {
        if (nodeParam == null || nodeParam.isBlank()) {
            return new InterfaceLookup(null, null, "No node was given.");
        }
        final OnmsNode node = findNode(factory, nodeParam.trim());
        if (node == null) {
            return new InterfaceLookup(null, null, "Node '" + nodeParam + "' not found.");
        }

        final String shownAddr = ipAddr == null ? "" : ipAddr;
        final InetAddress address;
        try {
            address = InterfaceAddresses.parseLiteral(ipAddr);
        } catch (final IllegalArgumentException e) {
            return new InterfaceLookup(node, null, "'" + shownAddr + "' is not a valid IP address.");
        }

        final OnmsIpInterface ipInterface = InterfaceAddresses.findInterface(node, address);
        if (ipInterface == null) {
            final String nodeId = String.valueOf(node.getId());
            final String ambiguity = InterfaceAddresses.ambiguity(node, address, ipAddr, nodeId, ambiguityHint);
            return new InterfaceLookup(node, null,
                    ambiguity != null ? ambiguity : "Node " + nodeId + " has no interface '" + shownAddr + "'.");
        }
        return new InterfaceLookup(node, ipInterface, null);
    }

    /** NodeDao.get(String) throws on a value that is neither form, which is a node that does not exist. */
    private static OnmsNode findNode(final NetworkElementFactoryInterface factory, final String node) {
        try {
            return factory.getNode(node);
        } catch (final NumberFormatException | IndexOutOfBoundsException e) {
            return null;
        }
    }
}
