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
package org.opennms.netmgt.telemetry.protocols.bmp.adapter;

import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

import org.opennms.core.mate.api.ContextKey;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

import com.google.common.base.Strings;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

/**
 * Finds the node of a monitored router. The steps, in order:
 * <ol>
 *     <li>the source address of the BMP session, at the location it was received</li>
 *     <li>the BGP identifier of the router as an interface address, at the same location</li>
 *     <li>the BGP identifier as node meta-data, if a meta-data key is configured</li>
 * </ol>
 * The later steps cover sessions that arrive through NAT or from an unmanaged address.
 */
public class BmpRouterResolver {
    private static final Logger LOG = LoggerFactory.getLogger(BmpRouterResolver.class);

    public static class Router {
        public final int nodeId;
        public final InetAddress address;

        public Router(final int nodeId, final InetAddress address) {
            this.nodeId = nodeId;
            this.address = Objects.requireNonNull(address);
        }
    }

    private final InterfaceToNodeCache interfaceToNodeCache;
    private final NodeDao nodeDao;
    private final TransactionOperations transactionOperations;

    private volatile ContextKey contextKey;

    // Results by meta-data are cached, misses included, as that lookup is a database query per message otherwise
    private final Cache<String, Optional<Router>> metaDataResults = CacheBuilder.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofMinutes(1))
            .build();

    public BmpRouterResolver(final InterfaceToNodeCache interfaceToNodeCache,
                             final NodeDao nodeDao,
                             final TransactionOperations transactionOperations) {
        this.interfaceToNodeCache = Objects.requireNonNull(interfaceToNodeCache);
        this.nodeDao = nodeDao;
        this.transactionOperations = transactionOperations;
    }

    /**
     * @param metaDataNodeLookup the meta-data key holding BGP identifiers, as {@code context:key}; empty to disable
     */
    public void setMetaDataNodeLookup(final String metaDataNodeLookup) {
        this.contextKey = Strings.isNullOrEmpty(metaDataNodeLookup) ? null : new ContextKey(metaDataNodeLookup);
        this.metaDataResults.invalidateAll();
    }

    public Optional<Router> resolve(final String location, final InetAddress sourceAddress, final InetAddress bgpId) {
        final Optional<Integer> bySource = this.interfaceToNodeCache.getFirstNodeId(location, sourceAddress);
        if (bySource.isPresent()) {
            return Optional.of(new Router(bySource.get(), sourceAddress));
        }

        if (bgpId == null) {
            LOG.debug("No node for router {} at location {}, and its BGP identifier is not known yet", sourceAddress, location);
            return Optional.empty();
        }

        // A BGP identifier is a number that only looks like an address. The node that happens to
        // have it as an interface need not be the router, so it is matched where it was assigned.
        final ContextKey contextKey = this.contextKey;
        if (contextKey == null || this.nodeDao == null) {
            LOG.debug("No node for router {} with BGP identifier {} at location {}", sourceAddress, bgpId, location);
            return Optional.empty();
        }

        try {
            return this.metaDataResults.get(location + "/" + InetAddressUtils.str(bgpId),
                    () -> this.resolveByMetaData(contextKey, location, sourceAddress, bgpId));
        } catch (final ExecutionException | com.google.common.util.concurrent.UncheckedExecutionException e) {
            LOG.warn("Failed to look up the node for router {} with BGP identifier {}", sourceAddress, bgpId, e.getCause());
            return Optional.empty();
        }
    }

    private Optional<Router> resolveByMetaData(final ContextKey contextKey, final String location, final InetAddress sourceAddress, final InetAddress bgpId) {
        if (this.transactionOperations == null) {
            return this.findByMetaData(contextKey, location, sourceAddress, bgpId);
        }
        return this.transactionOperations.execute(status -> this.findByMetaData(contextKey, location, sourceAddress, bgpId));
    }

    private Optional<Router> findByMetaData(final ContextKey contextKey, final String location, final InetAddress sourceAddress, final InetAddress bgpId) {
        // The value may list several identifiers, separated by commas
        final List<OnmsNode> nodes = this.nodeDao.findNodeWithMetaData(contextKey.getContext(), contextKey.getKey(), InetAddressUtils.toIpAddrString(bgpId), true);
        if (nodes.isEmpty()) {
            LOG.warn("No node for router {} with BGP identifier {} at location {}: its messages are ignored", sourceAddress, bgpId, location);
            return Optional.empty();
        }

        // Identifiers are not unique across locations
        final List<OnmsNode> atLocation = nodes.stream()
                .filter(n -> n.getLocation() != null && Objects.equals(n.getLocation().getLocationName(), location))
                .collect(Collectors.toList());
        if (atLocation.isEmpty()) {
            LOG.warn("No node for router {} with BGP identifier {} at location {}, only at other locations: its messages are ignored", sourceAddress, bgpId, location);
            return Optional.empty();
        }
        final OnmsNode node = atLocation.get(0);
        if (atLocation.size() > 1) {
            LOG.warn("More than one node at location {} matches BGP identifier {}, using node {}", location, bgpId, node.getId());
        }

        if (node.containsInterface(bgpId)) {
            return Optional.of(new Router(node.getId(), bgpId));
        }
        final OnmsIpInterface primaryInterface = node.getPrimaryInterface();
        if (primaryInterface != null) {
            return Optional.of(new Router(node.getId(), primaryInterface.getIpAddress()));
        }
        return node.getIpInterfaces().stream()
                .findFirst()
                .map(iface -> new Router(node.getId(), iface.getIpAddress()));
    }
}
