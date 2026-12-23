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
package org.opennms.netmgt.telemetry.protocols.bmp.persistence.impl;

import java.net.InetAddress;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPathAttributes;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.Striped;

/**
 * Writes with plain JDBC: a full routing table is millions of rows, which are applied as one
 * multi-row statement per batch of messages instead of one statement per route.
 */
public class JdbcBmpRibStore implements BmpRibStore {
    private static final Logger LOG = LoggerFactory.getLogger(JdbcBmpRibStore.class);

    // How long an attribute set is assumed to be stored without asking the database. The row is
    // refreshed when this expires, and removeUnusedPathAttributes() must keep anything younger.
    static final Duration ATTRIBUTES_REFRESH = Duration.ofHours(1);

    private static final DateTimeFormatter PARTITION_SUFFIX = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String PARTITION_PREFIX = "bmp_route_history_p";

    private final DataSource dataSource;

    private final Map<BmpRouterKey, Long> routerIds = new ConcurrentHashMap<>();
    private final Map<BmpPeerKey, Long> peerIds = new ConcurrentHashMap<>();

    private final Cache<UUID, Boolean> storedAttributes = CacheBuilder.newBuilder()
            .maximumSize(500_000)
            .expireAfterWrite(ATTRIBUTES_REFRESH)
            .build();

    // Batches of one router are applied one after another, batches of different routers in parallel
    private final Striped<Lock> routerLocks = Striped.lock(64);

    public JdbcBmpRibStore(final DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource);
    }

    @Override
    public void apply(final List<BmpRibOperation> operations, final boolean history) {
        if (operations.isEmpty()) {
            return;
        }

        final Set<BmpRouterKey> routers = operations.stream().map(BmpRibOperation::router).collect(Collectors.toCollection(LinkedHashSet::new));
        final List<Lock> locks = new ArrayList<>();
        this.routerLocks.bulkGet(routers).forEach(locks::add);
        locks.forEach(Lock::lock);
        try {
            try {
                this.applyInTransaction(operations, history);
            } catch (final SQLException e) {
                // The cached ids may refer to rows that were removed, i.e. by a deleted router
                LOG.debug("Applying {} operations failed, retrying without cached ids", operations.size(), e);
                this.routerIds.clear();
                this.peerIds.clear();
                this.storedAttributes.invalidateAll();
                try {
                    this.applyInTransaction(operations, history);
                } catch (final SQLException retried) {
                    throw new IllegalStateException("Failed to store BMP data", retried);
                }
            }
        } finally {
            locks.forEach(Lock::unlock);
        }
    }

    private void applyInTransaction(final List<BmpRibOperation> operations, final boolean history) throws SQLException {
        try (Connection connection = this.dataSource.getConnection()) {
            final boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                final Batch batch = new Batch(connection, history);
                for (final BmpRibOperation operation : operations) {
                    batch.add(operation);
                }
                batch.flush();
                connection.commit();
                batch.storedAttributes.forEach(hash -> this.storedAttributes.put(hash, Boolean.TRUE));
            } catch (final SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    private static final class RouteKey {
        private final long peerId;
        private final int rib;
        private final long distinguisher;
        private final String prefix;
        private final long pathId;

        private RouteKey(final long peerId, final int rib, final long distinguisher, final InetAddress prefix, final int length, final long pathId) {
            this.peerId = peerId;
            this.rib = rib;
            this.distinguisher = distinguisher;
            this.prefix = prefix.getHostAddress() + "/" + length;
            this.pathId = pathId;
        }

        @Override
        public boolean equals(final Object o) {
            if (this == o) return true;
            if (!(o instanceof RouteKey)) return false;
            final RouteKey that = (RouteKey) o;
            return this.peerId == that.peerId && this.rib == that.rib && this.distinguisher == that.distinguisher
                    && this.pathId == that.pathId && this.prefix.equals(that.prefix);
        }

        @Override
        public int hashCode() {
            return Objects.hash(this.peerId, this.rib, this.distinguisher, this.prefix, this.pathId);
        }
    }

    private static final class RouteChange {
        private final RouteKey key;
        private final Instant timestamp;
        private final String labels;
        private final BmpPathAttributes attributes; // null for a withdraw

        private RouteChange(final RouteKey key, final Instant timestamp, final String labels, final BmpPathAttributes attributes) {
            this.key = key;
            this.timestamp = timestamp;
            this.labels = labels;
            this.attributes = attributes;
        }
    }

    /**
     * The operations of one transaction. Consecutive route changes are collected and written together.
     */
    private final class Batch {
        private final Connection connection;
        private final boolean history;

        // The last change of a route wins: a statement can not touch the same row twice
        private final Map<RouteKey, RouteChange> routes = new LinkedHashMap<>();
        private final List<RouteChange> changes = new ArrayList<>();

        // Sorted, so that concurrent transactions lock shared attribute rows in the same order
        private final Map<UUID, BmpPathAttributes> attributes = new TreeMap<>();
        private final Set<UUID> storedAttributes = new LinkedHashSet<>();

        private final Set<Long> seenRouters = new LinkedHashSet<>();
        private Instant lastSeen = Instant.EPOCH;

        private Batch(final Connection connection, final boolean history) {
            this.connection = connection;
            this.history = history;
        }

        private void add(final BmpRibOperation operation) throws SQLException {
            if (operation.timestamp.isAfter(this.lastSeen)) {
                this.lastSeen = operation.timestamp;
            }

            if (operation instanceof BmpRibOperation.RouteAnnounced) {
                final BmpRibOperation.RouteAnnounced route = (BmpRibOperation.RouteAnnounced) operation;
                final RouteKey key = new RouteKey(this.peerId(route.peer, route.timestamp), route.rib, route.distinguisher, route.prefix, route.length, route.pathId);
                this.route(new RouteChange(key, route.timestamp, route.labels, route.attributes));
                if (JdbcBmpRibStore.this.storedAttributes.getIfPresent(route.attributes.hash) == null) {
                    this.attributes.put(route.attributes.hash, route.attributes);
                }

            } else if (operation instanceof BmpRibOperation.RouteWithdrawn) {
                final BmpRibOperation.RouteWithdrawn route = (BmpRibOperation.RouteWithdrawn) operation;
                final RouteKey key = new RouteKey(this.peerId(route.peer, route.timestamp), route.rib, route.distinguisher, route.prefix, route.length, route.pathId);
                this.route(new RouteChange(key, route.timestamp, null, null));

            } else {
                // Anything else must see the route changes before it, and be seen by those after it
                this.flush();

                if (operation instanceof BmpRibOperation.RouterConnected) {
                    this.routerConnected((BmpRibOperation.RouterConnected) operation);
                } else if (operation instanceof BmpRibOperation.RouterDisconnected) {
                    this.routerDisconnected((BmpRibOperation.RouterDisconnected) operation);
                } else if (operation instanceof BmpRibOperation.RouterIdentified) {
                    this.routerIdentified((BmpRibOperation.RouterIdentified) operation);
                } else if (operation instanceof BmpRibOperation.PeerUp) {
                    this.peerUp((BmpRibOperation.PeerUp) operation);
                } else if (operation instanceof BmpRibOperation.PeerDown) {
                    this.peerDown((BmpRibOperation.PeerDown) operation);
                }
            }
        }

        private void route(final RouteChange change) {
            // Re-inserted, to keep the map in the order of the last change of each route
            this.routes.remove(change.key);
            this.routes.put(change.key, change);
            if (this.history) {
                this.changes.add(change);
            }
        }

        private long routerId(final BmpRouterKey key, final Instant timestamp) throws SQLException {
            Long id = JdbcBmpRibStore.this.routerIds.get(key);
            if (id == null) {
                try (PreparedStatement statement = this.connection.prepareStatement(
                        "INSERT INTO bmp_routers (location, source_address, last_seen) VALUES (?, ?::inet, ?)"
                                + " ON CONFLICT (location, source_address) DO UPDATE SET last_seen = EXCLUDED.last_seen"
                                + " RETURNING id")) {
                    statement.setString(1, key.location);
                    statement.setString(2, key.sourceAddress.getHostAddress());
                    statement.setTimestamp(3, Timestamp.from(timestamp));
                    id = queryId(statement);
                }
                JdbcBmpRibStore.this.routerIds.put(key, id);
            }
            this.seenRouters.add(id);
            return id;
        }

        private long peerId(final BmpPeerKey key, final Instant timestamp) throws SQLException {
            final Long cached = JdbcBmpRibStore.this.peerIds.get(key);
            if (cached != null) {
                this.seenRouters.add(JdbcBmpRibStore.this.routerIds.getOrDefault(key.router, -1L));
                return cached;
            }

            // A peer seen without its Peer Up message, which happens when messages of an established
            // session are picked up: it obviously is up
            final long id;
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "INSERT INTO bmp_peers (router_id, peer_type, distinguisher, address, asn, bgp_id, up, last_up)"
                            + " VALUES (?, ?, ?, ?::inet, ?, ?::inet, true, ?)"
                            + " ON CONFLICT (router_id, peer_type, distinguisher, address)"
                            + " DO UPDATE SET asn = EXCLUDED.asn, bgp_id = EXCLUDED.bgp_id, up = true,"
                            + " last_up = CASE WHEN bmp_peers.up THEN bmp_peers.last_up ELSE EXCLUDED.last_up END"
                            + " RETURNING id")) {
                statement.setLong(1, this.routerId(key.router, timestamp));
                statement.setInt(2, key.type);
                statement.setLong(3, key.distinguisher);
                statement.setString(4, key.address.getHostAddress());
                statement.setLong(5, key.asn);
                statement.setString(6, address(key.bgpId));
                statement.setTimestamp(7, Timestamp.from(timestamp));
                id = queryId(statement);
            }
            JdbcBmpRibStore.this.peerIds.put(key, id);
            return id;
        }

        private void routerConnected(final BmpRibOperation.RouterConnected operation) throws SQLException {
            // Routers may repeat their initiation message during a session, so nothing is reset here
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "UPDATE bmp_routers SET connected = true,"
                            + " connected_at = CASE WHEN connected THEN connected_at ELSE ? END,"
                            + " disconnected_at = NULL, term_reason = NULL, system_id = ?, name = ?, description = ?"
                            + " WHERE id = ?")) {
                statement.setTimestamp(1, Timestamp.from(operation.timestamp));
                statement.setString(2, operation.systemId);
                statement.setString(3, operation.name);
                statement.setString(4, operation.description);
                statement.setLong(5, this.routerId(operation.router, operation.timestamp));
                statement.executeUpdate();
            }
        }

        private void routerDisconnected(final BmpRibOperation.RouterDisconnected operation) throws SQLException {
            final long routerId = this.routerId(operation.router, operation.timestamp);
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "UPDATE bmp_routers SET connected = false, disconnected_at = ?, term_reason = ? WHERE id = ?")) {
                statement.setTimestamp(1, Timestamp.from(operation.timestamp));
                statement.setString(2, operation.reason);
                statement.setLong(3, routerId);
                statement.executeUpdate();
            }
            resetPeers(this.connection, "= ?", routerId, operation.timestamp);
        }

        private void routerIdentified(final BmpRibOperation.RouterIdentified operation) throws SQLException {
            try (PreparedStatement statement = this.connection.prepareStatement(
                    // A router that sends messages is connected, whether its initiation message was seen or not
                    "UPDATE bmp_routers SET bgp_id = COALESCE(?::inet, bgp_id), node_id = COALESCE(?, node_id),"
                            + " system_id = COALESCE(?, system_id), connected = true,"
                            + " connected_at = CASE WHEN connected THEN connected_at ELSE ? END,"
                            + " disconnected_at = NULL, term_reason = NULL WHERE id = ?")) {
                statement.setString(1, address(operation.bgpId));
                if (operation.nodeId != null) {
                    statement.setInt(2, operation.nodeId);
                } else {
                    statement.setNull(2, Types.INTEGER);
                }
                statement.setString(3, operation.systemId);
                statement.setTimestamp(4, Timestamp.from(operation.timestamp));
                statement.setLong(5, this.routerId(operation.router, operation.timestamp));
                statement.executeUpdate();
            }
        }

        private void peerUp(final BmpRibOperation.PeerUp operation) throws SQLException {
            final BmpPeerKey key = operation.peer;
            final long id;
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "INSERT INTO bmp_peers (router_id, peer_type, distinguisher, address, asn, bgp_id, hostname, table_name,"
                            + " local_address, local_port, remote_port, local_asn, local_bgp_id, hold_time_sent, hold_time_received,"
                            + " capabilities_sent, capabilities_received, up, last_up, down_reason)"
                            + " VALUES (?, ?, ?, ?::inet, ?, ?::inet, ?, ?, ?::inet, ?, ?, ?, ?::inet, ?, ?, ?, ?, true, ?, NULL)"
                            + " ON CONFLICT (router_id, peer_type, distinguisher, address) DO UPDATE SET"
                            + " asn = EXCLUDED.asn, bgp_id = EXCLUDED.bgp_id, hostname = EXCLUDED.hostname, table_name = EXCLUDED.table_name,"
                            + " local_address = EXCLUDED.local_address, local_port = EXCLUDED.local_port, remote_port = EXCLUDED.remote_port,"
                            + " local_asn = EXCLUDED.local_asn, local_bgp_id = EXCLUDED.local_bgp_id,"
                            + " hold_time_sent = EXCLUDED.hold_time_sent, hold_time_received = EXCLUDED.hold_time_received,"
                            + " capabilities_sent = EXCLUDED.capabilities_sent, capabilities_received = EXCLUDED.capabilities_received,"
                            + " up = true, last_up = EXCLUDED.last_up, down_reason = NULL"
                            + " RETURNING id")) {
                statement.setLong(1, this.routerId(key.router, operation.timestamp));
                statement.setInt(2, key.type);
                statement.setLong(3, key.distinguisher);
                statement.setString(4, key.address.getHostAddress());
                statement.setLong(5, key.asn);
                statement.setString(6, address(key.bgpId));
                statement.setString(7, operation.hostname);
                statement.setString(8, operation.tableName);
                statement.setString(9, address(operation.localAddress));
                statement.setObject(10, operation.localPort, Types.INTEGER);
                statement.setObject(11, operation.remotePort, Types.INTEGER);
                statement.setObject(12, operation.localAsn, Types.BIGINT);
                statement.setString(13, address(operation.localBgpId));
                statement.setObject(14, operation.holdTimeSent, Types.INTEGER);
                statement.setObject(15, operation.holdTimeReceived, Types.INTEGER);
                statement.setString(16, operation.capabilitiesSent);
                statement.setString(17, operation.capabilitiesReceived);
                statement.setTimestamp(18, Timestamp.from(operation.timestamp));
                id = queryId(statement);
            }
            JdbcBmpRibStore.this.peerIds.put(key, id);

            // The router sends the whole table again after a session was established
            try (PreparedStatement statement = this.connection.prepareStatement("DELETE FROM bmp_routes WHERE peer_id = ?")) {
                statement.setLong(1, id);
                statement.executeUpdate();
            }
        }

        private void peerDown(final BmpRibOperation.PeerDown operation) throws SQLException {
            final long id = this.peerId(operation.peer, operation.timestamp);
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "UPDATE bmp_peers SET up = false, last_down = ?, down_reason = ? WHERE id = ?")) {
                statement.setTimestamp(1, Timestamp.from(operation.timestamp));
                statement.setString(2, operation.reason);
                statement.setLong(3, id);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = this.connection.prepareStatement("DELETE FROM bmp_routes WHERE peer_id = ?")) {
                statement.setLong(1, id);
                statement.executeUpdate();
            }
        }

        private void flush() throws SQLException {
            this.flushAttributes();
            this.flushRoutes();
            this.flushHistory();

            if (!this.seenRouters.isEmpty()) {
                try (PreparedStatement statement = this.connection.prepareStatement(
                        "UPDATE bmp_routers SET last_seen = ? WHERE id = ANY(?) AND last_seen < ?")) {
                    statement.setTimestamp(1, Timestamp.from(this.lastSeen));
                    statement.setArray(2, this.connection.createArrayOf("int8", this.seenRouters.toArray()));
                    statement.setTimestamp(3, Timestamp.from(this.lastSeen));
                    statement.executeUpdate();
                }
                this.seenRouters.clear();
            }
        }

        private void flushAttributes() throws SQLException {
            if (this.attributes.isEmpty()) {
                return;
            }
            final List<BmpPathAttributes> rows = new ArrayList<>(this.attributes.values());
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "INSERT INTO bmp_path_attributes (hash, origin, as_path, as_path_asns, as_path_length, origin_as, next_hop, med,"
                            + " local_pref, aggregator, communities, ext_communities, large_communities, cluster_list, originator_id,"
                            + " atomic_aggregate, last_seen)"
                            + " SELECT a.hash, a.origin, a.as_path, a.asns::bigint[], a.as_path_length, a.origin_as, a.next_hop::inet, a.med,"
                            + " a.local_pref, a.aggregator, a.communities, a.ext_communities, a.large_communities, a.cluster_list,"
                            + " a.originator_id::inet, a.atomic_aggregate, ?"
                            + " FROM unnest(?::uuid[], ?::text[], ?::text[], ?::text[], ?::int4[], ?::int8[], ?::text[], ?::int8[],"
                            + " ?::int8[], ?::text[], ?::text[], ?::text[], ?::text[], ?::text[], ?::text[], ?::bool[])"
                            + " AS a(hash, origin, as_path, asns, as_path_length, origin_as, next_hop, med, local_pref, aggregator,"
                            + " communities, ext_communities, large_communities, cluster_list, originator_id, atomic_aggregate)"
                            // Refreshed, so that attributes in use never look old to removeUnusedPathAttributes()
                            + " ON CONFLICT (hash) DO UPDATE SET last_seen = EXCLUDED.last_seen")) {
                statement.setTimestamp(1, Timestamp.from(Instant.now()));
                statement.setArray(2, this.array("uuid", rows, a -> a.hash));
                statement.setArray(3, this.array("text", rows, a -> a.origin));
                statement.setArray(4, this.array("text", rows, a -> a.asPath));
                statement.setArray(5, this.array("text", rows, a -> a.asPathAsns.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"))));
                statement.setArray(6, this.array("int4", rows, a -> a.asPathLength));
                statement.setArray(7, this.array("int8", rows, a -> a.originAs));
                statement.setArray(8, this.array("text", rows, a -> address(a.nextHop)));
                statement.setArray(9, this.array("int8", rows, a -> a.med));
                statement.setArray(10, this.array("int8", rows, a -> a.localPref));
                statement.setArray(11, this.array("text", rows, a -> a.aggregator));
                statement.setArray(12, this.array("text", rows, a -> a.communities));
                statement.setArray(13, this.array("text", rows, a -> a.extCommunities));
                statement.setArray(14, this.array("text", rows, a -> a.largeCommunities));
                statement.setArray(15, this.array("text", rows, a -> a.clusterList));
                statement.setArray(16, this.array("text", rows, a -> address(a.originatorId)));
                statement.setArray(17, this.array("bool", rows, a -> a.atomicAggregate));
                statement.executeUpdate();
            }
            this.storedAttributes.addAll(this.attributes.keySet());
            this.attributes.clear();
        }

        private void flushRoutes() throws SQLException {
            if (this.routes.isEmpty()) {
                return;
            }
            final List<RouteChange> withdrawn = new ArrayList<>();
            final List<RouteChange> announced = new ArrayList<>();
            for (final RouteChange change : this.routes.values()) {
                (change.attributes == null ? withdrawn : announced).add(change);
            }
            this.routes.clear();

            if (!withdrawn.isEmpty()) {
                try (PreparedStatement statement = this.connection.prepareStatement(
                        "DELETE FROM bmp_routes r"
                                + " USING unnest(?::int8[], ?::int2[], ?::int8[], ?::text[], ?::int8[]) AS d(peer_id, rib, distinguisher, prefix, path_id)"
                                + " WHERE r.peer_id = d.peer_id AND r.rib = d.rib AND r.distinguisher = d.distinguisher"
                                + " AND r.prefix = network(d.prefix::inet) AND r.path_id = d.path_id")) {
                    statement.setArray(1, this.array("int8", withdrawn, c -> c.key.peerId));
                    statement.setArray(2, this.array("int2", withdrawn, c -> (short) c.key.rib));
                    statement.setArray(3, this.array("int8", withdrawn, c -> c.key.distinguisher));
                    statement.setArray(4, this.array("text", withdrawn, c -> c.key.prefix));
                    statement.setArray(5, this.array("int8", withdrawn, c -> c.key.pathId));
                    statement.executeUpdate();
                }
            }

            if (!announced.isEmpty()) {
                try (PreparedStatement statement = this.connection.prepareStatement(
                        "INSERT INTO bmp_routes (peer_id, rib, distinguisher, prefix, path_id, labels, attributes, origin_as, updated)"
                                // network() clears bits beyond the prefix length, which the cidr type rejects
                                + " SELECT r.peer_id, r.rib, r.distinguisher, network(r.prefix::inet), r.path_id, r.labels, r.attributes, r.origin_as, r.updated"
                                + " FROM unnest(?::int8[], ?::int2[], ?::int8[], ?::text[], ?::int8[], ?::text[], ?::uuid[], ?::int8[], ?::timestamptz[])"
                                + " AS r(peer_id, rib, distinguisher, prefix, path_id, labels, attributes, origin_as, updated)"
                                + " ON CONFLICT (peer_id, rib, distinguisher, prefix, path_id) DO UPDATE SET"
                                + " labels = EXCLUDED.labels, attributes = EXCLUDED.attributes, origin_as = EXCLUDED.origin_as, updated = EXCLUDED.updated")) {
                    statement.setArray(1, this.array("int8", announced, c -> c.key.peerId));
                    statement.setArray(2, this.array("int2", announced, c -> (short) c.key.rib));
                    statement.setArray(3, this.array("int8", announced, c -> c.key.distinguisher));
                    statement.setArray(4, this.array("text", announced, c -> c.key.prefix));
                    statement.setArray(5, this.array("int8", announced, c -> c.key.pathId));
                    statement.setArray(6, this.array("text", announced, c -> c.labels));
                    statement.setArray(7, this.array("uuid", announced, c -> c.attributes.hash));
                    statement.setArray(8, this.array("int8", announced, c -> c.attributes.originAs));
                    statement.setArray(9, this.array("timestamptz", announced, c -> Timestamp.from(c.timestamp)));
                    statement.executeUpdate();
                }
            }
        }

        private void flushHistory() throws SQLException {
            if (this.changes.isEmpty()) {
                return;
            }
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "INSERT INTO bmp_route_history (changed, peer_id, rib, distinguisher, prefix, path_id, withdrawn, attributes, origin_as)"
                            + " SELECT h.changed, h.peer_id, h.rib, h.distinguisher, network(h.prefix::inet), h.path_id, h.withdrawn, h.attributes, h.origin_as"
                            + " FROM unnest(?::timestamptz[], ?::int8[], ?::int2[], ?::int8[], ?::text[], ?::int8[], ?::bool[], ?::uuid[], ?::int8[])"
                            + " AS h(changed, peer_id, rib, distinguisher, prefix, path_id, withdrawn, attributes, origin_as)")) {
                statement.setArray(1, this.array("timestamptz", this.changes, c -> Timestamp.from(c.timestamp)));
                statement.setArray(2, this.array("int8", this.changes, c -> c.key.peerId));
                statement.setArray(3, this.array("int2", this.changes, c -> (short) c.key.rib));
                statement.setArray(4, this.array("int8", this.changes, c -> c.key.distinguisher));
                statement.setArray(5, this.array("text", this.changes, c -> c.key.prefix));
                statement.setArray(6, this.array("int8", this.changes, c -> c.key.pathId));
                statement.setArray(7, this.array("bool", this.changes, c -> c.attributes == null));
                statement.setArray(8, this.array("uuid", this.changes, c -> c.attributes == null ? null : c.attributes.hash));
                statement.setArray(9, this.array("int8", this.changes, c -> c.attributes == null ? null : c.attributes.originAs));
                statement.executeUpdate();
            }
            this.changes.clear();
        }

        private <T> java.sql.Array array(final String type, final List<T> rows, final java.util.function.Function<T, Object> column) throws SQLException {
            final Object[] values = new Object[rows.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = column.apply(rows.get(i));
            }
            return this.connection.createArrayOf(type, values);
        }
    }

    /**
     * Marks the peers of the routers down and forgets their routes.
     *
     * @param routerCondition the condition on bmp_peers.router_id, with one parameter
     */
    private static void resetPeers(final Connection connection, final String routerCondition, final Object routers, final Instant timestamp) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM bmp_routes WHERE peer_id IN (SELECT id FROM bmp_peers WHERE router_id " + routerCondition + ")")) {
            statement.setObject(1, routers);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE bmp_peers SET up = false, last_down = ?, down_reason = 'BMP session ended' WHERE up AND router_id " + routerCondition)) {
            statement.setTimestamp(1, Timestamp.from(timestamp));
            statement.setObject(2, routers);
            statement.executeUpdate();
        }
    }

    @Override
    public void disconnectRouters(final String systemId, final String reason) {
        final Instant now = Instant.now();
        try (Connection connection = this.dataSource.getConnection()) {
            final boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                final List<Long> routers = new ArrayList<>();
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE bmp_routers SET connected = false, disconnected_at = ?, term_reason = ? WHERE connected AND system_id = ? RETURNING id")) {
                    statement.setTimestamp(1, Timestamp.from(now));
                    statement.setString(2, reason);
                    statement.setString(3, systemId);
                    try (ResultSet resultSet = statement.executeQuery()) {
                        while (resultSet.next()) {
                            routers.add(resultSet.getLong(1));
                        }
                    }
                }
                if (!routers.isEmpty()) {
                    resetPeers(connection, "= ANY(?)", connection.createArrayOf("int8", routers.toArray()), now);
                }
                connection.commit();
            } catch (final SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        } catch (final SQLException e) {
            throw new IllegalStateException("Failed to mark the routers of " + systemId + " as disconnected", e);
        }
    }

    @Override
    public List<Long> findOriginAsnsWithoutInfo(final int limit) {
        try (Connection connection = this.dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT DISTINCT a.origin_as FROM bmp_path_attributes a WHERE a.origin_as IS NOT NULL"
                             + " AND NOT EXISTS (SELECT 1 FROM bmp_asn_info i WHERE i.asn = a.origin_as) LIMIT ?")) {
            statement.setInt(1, limit);
            final List<Long> asns = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    asns.add(resultSet.getLong(1));
                }
            }
            return asns;
        } catch (final SQLException e) {
            throw new IllegalStateException("Failed to find origin AS numbers without info", e);
        }
    }

    @Override
    public int removeUnusedPathAttributes(final Duration minimumAge) {
        // Attributes in use are refreshed at least every ATTRIBUTES_REFRESH, by any writer: anything
        // refreshed more recently than twice that may be referenced by a transaction still in flight
        final Duration age = minimumAge.compareTo(ATTRIBUTES_REFRESH.multipliedBy(2)) < 0 ? ATTRIBUTES_REFRESH.multipliedBy(2) : minimumAge;
        try (Connection connection = this.dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM bmp_path_attributes a WHERE a.last_seen < ?"
                             + " AND NOT EXISTS (SELECT 1 FROM bmp_routes r WHERE r.attributes = a.hash)")) {
            statement.setTimestamp(1, Timestamp.from(Instant.now().minus(age)));
            return statement.executeUpdate();
        } catch (final SQLException e) {
            throw new IllegalStateException("Failed to remove unused path attributes", e);
        }
    }

    @Override
    public void maintainRouteHistory(final Duration retention) {
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final LocalDate oldest = today.minusDays(Math.max(1, retention.toDays()));
        try (Connection connection = this.dataSource.getConnection(); Statement statement = connection.createStatement()) {
            for (int ahead = 0; ahead <= 2; ahead++) {
                final LocalDate day = today.plusDays(ahead);
                try {
                    statement.execute(String.format("CREATE TABLE IF NOT EXISTS %s%s PARTITION OF bmp_route_history FOR VALUES FROM ('%s') TO ('%s')",
                            PARTITION_PREFIX, PARTITION_SUFFIX.format(day), day, day.plusDays(1)));
                } catch (final SQLException e) {
                    // Rows of that day already went to the default partition, where they stay
                    LOG.warn("Could not create the route history partition of {}: {}", day, e.getMessage());
                }
            }

            final List<String> expired = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery(
                    "SELECT c.relname FROM pg_inherits i JOIN pg_class c ON c.oid = i.inhrelid JOIN pg_class p ON p.oid = i.inhparent"
                            + " WHERE p.relname = 'bmp_route_history' AND c.relname LIKE '" + PARTITION_PREFIX + "%'")) {
                while (resultSet.next()) {
                    final String name = resultSet.getString(1);
                    try {
                        if (LocalDate.parse(name.substring(PARTITION_PREFIX.length()), PARTITION_SUFFIX).isBefore(oldest)) {
                            expired.add(name);
                        }
                    } catch (final RuntimeException e) {
                        LOG.debug("Ignoring partition {}", name);
                    }
                }
            }
            for (final String name : expired) {
                statement.execute("DROP TABLE " + name);
            }

            statement.execute("DELETE FROM bmp_route_history_default WHERE changed < '" + oldest + "'");
        } catch (final SQLException e) {
            throw new IllegalStateException("Failed to maintain the route history", e);
        }
    }

    private static long queryId(final PreparedStatement statement) throws SQLException {
        try (ResultSet resultSet = statement.executeQuery()) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }

    private static String address(final InetAddress address) {
        return address == null ? null : address.getHostAddress();
    }
}
