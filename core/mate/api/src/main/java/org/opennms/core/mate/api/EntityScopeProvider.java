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
package org.opennms.core.mate.api;

import java.net.InetAddress;
import java.util.Set;

import org.opennms.core.utils.InetAddressUtils;

public interface EntityScopeProvider {

    interface Contexts {
        String ASSET = "asset";
        String INTERFACE = "interface";
        String NODE = "node";
        String SERVICE = "service";
    }

    Scope getScopeForScv();

    Scope getScopeForEnv();

    Scope getScopeForNode(final Integer nodeId);

    Scope getScopeForInterface(final Integer nodeId, final String ipAddress);

    Scope getScopeForInterfaceByIfIndex(final Integer nodeId, final int ifIndex);

    Scope getScopeForInterfaceByIfName(final Integer nodeId, final String ifName);

    Scope getScopeForService(final Integer nodeId, final InetAddress ipAddress, final String serviceName);

    /**
     * Returns the scope for a node, one of its interfaces and one of its services.
     * The service has priority over the interface, and the interface over the node.
     *
     * @param serviceName the service name, or null to leave the service out
     * @param keys the keys that the caller expects to read; an implementation can load them in advance
     */
    default Scope getScopeForKeys(final Integer nodeId, final InetAddress ipAddress, final String serviceName, final Set<ContextKey> keys) {
        return new FallbackScope(
                getScopeForNode(nodeId),
                getScopeForInterface(nodeId, ipAddress == null ? null : InetAddressUtils.toIpAddrString(ipAddress)),
                serviceName == null ? EmptyScope.EMPTY : getScopeForService(nodeId, ipAddress, serviceName));
    }

    default ScopeProvider getScopeProviderForScv() {
        return () -> getScopeForScv();
    }

    default ScopeProvider getScopeProviderForEnv() {
        return () -> getScopeForEnv();
    }

    default ScopeProvider getScopeProviderForNode(final Integer nodeId) {
        return () -> getScopeForNode(nodeId);
    }

    default ScopeProvider getScopeProviderForInterface(final Integer nodeId, final String ipAddress) {
        return () -> getScopeForInterface(nodeId, ipAddress);
    }

    default ScopeProvider getScopeProviderForInterfaceByIfIndex(final Integer nodeId, final int ifIndex) {
        return () -> getScopeForInterfaceByIfIndex(nodeId, ifIndex);
    }

    default ScopeProvider getScopeProviderForInterfaceByIfName(final Integer nodeId, final String ifName) {
        return () -> getScopeForInterfaceByIfName(nodeId, ifName);
    }

    default ScopeProvider getScopeProviderForService(final Integer nodeId, final InetAddress ipAddress, final String serviceName) {
        return () -> getScopeForService(nodeId, ipAddress, serviceName);
    }
}
