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
import java.util.Collection;
import java.util.HashSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpChurn;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpNlriState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPathAttributes;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouteState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.Striped;

/**
 * Writes with plain JDBC: a full routing table is millions of rows, which are applied as one
 * multi-row statement per batch of messages instead of one statement per route.
 */
public class JdbcBmpRibStore implements BmpRibStore, BmpRibQuery {
    private static final Logger LOG = LoggerFactory.getLogger(JdbcBmpRibStore.class);

    // How long an attribute set is assumed to be stored without asking the database. The row is
    // refreshed when this expires, and removeUnusedPathAttributes() must keep anything younger.
    static final Duration ATTRIBUTES_REFRESH = Duration.ofHours(1);

    // The tables that hold what is in the RIBs of a peer
    private static final String[] RIB_TABLES = {"bmp_routes", "bmp_nlri"};

    private static final DateTimeFormatter PARTITION_SUFFIX = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String PARTITION_PREFIX = "bmp_route_history_p";

    private static final int MAX_ATTEMPTS = 4;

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
            final Batch applied = this.transaction("store BMP data", connection -> {
                final Batch batch = new Batch(connection, history);
                for (final BmpRibOperation operation : operations) {
                    batch.add(operation);
                }
                batch.flush();
                return batch;
            });
            applied.storedAttributes.forEach(hash -> this.storedAttributes.put(hash, Boolean.TRUE));
        } finally {
            locks.forEach(Lock::unlock);
        }
    }

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    /**
     * Runs the work in a transaction. It is repeated only where that can help: when another
     * writer was in the way, and once when a cached id turned out to refer to a removed row.
     * Anything else, such as a value the database rejects, fails the same way each time.
     */
    private <T> T transaction(final String what, final Work<T> work) {
        boolean withoutCachedIds = false;
        for (int attempt = 1; ; attempt++) {
            try (Connection connection = this.dataSource.getConnection()) {
                final boolean autoCommit = connection.getAutoCommit();
                connection.setAutoCommit(false);
                try {
                    final T result = work.run(connection);
                    connection.commit();
                    return result;
                } catch (final SQLException | RuntimeException e) {
                    connection.rollback();
                    throw e;
                } finally {
                    connection.setAutoCommit(autoCommit);
                }
            } catch (final SQLException e) {
                // Ids cached on the way may be of rows that were rolled back
                this.routerIds.clear();
                this.peerIds.clear();

                // 40001 serialization_failure, 40P01 deadlock_detected
                final boolean conflict = "40001".equals(e.getSQLState()) || "40P01".equals(e.getSQLState());
                // 23503 foreign_key_violation
                final boolean removedRow = "23503".equals(e.getSQLState()) && !withoutCachedIds;
                if (attempt == MAX_ATTEMPTS || !(conflict || removedRow)) {
                    throw new IllegalStateException("Failed to " + what, e);
                }
                LOG.debug("Failed to {}, trying again", what, e);
                if (removedRow) {
                    withoutCachedIds = true;
                } else {
                    try {
                        Thread.sleep(ThreadLocalRandom.current().nextLong(20, 100L * attempt));
                    } catch (final InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Failed to " + what, e);
                    }
                }
            }
        }
    }

    /** Without the NUL characters some routers pad their strings with, which PostgreSQL does not store. */
    static String text(final String value) {
        return value == null || value.indexOf('\0') < 0 ? value : value.replace("\0", "");
    }

    private static final class RouteKey {
        private final long peerId;
        private final int rib;
        private final int safi;
        private final long distinguisher;
        private final String prefix;
        private final long pathId;

        private RouteKey(final long peerId, final int rib, final int safi, final long distinguisher, final InetAddress prefix, final int length, final long pathId) {
            this.peerId = peerId;
            this.rib = rib;
            this.safi = safi;
            this.distinguisher = distinguisher;
            this.prefix = prefix(prefix, length);
            this.pathId = pathId;
        }

        @Override
        public boolean equals(final Object o) {
            if (this == o) return true;
            if (!(o instanceof RouteKey)) return false;
            final RouteKey that = (RouteKey) o;
            return this.peerId == that.peerId && this.rib == that.rib && this.safi == that.safi && this.distinguisher == that.distinguisher
                    && this.pathId == that.pathId && this.prefix.equals(that.prefix);
        }

        @Override
        public int hashCode() {
            return Objects.hash(this.peerId, this.rib, this.safi, this.distinguisher, this.prefix, this.pathId);
        }
    }

    /**
     * A prefix as PostgreSQL reads it, with the bits beyond its length cleared so that equal
     * prefixes are equal as text. An IPv6 prefix within ::ffff:0:0/96 arrives as an IPv4 address,
     * as Java knows such addresses, and is written as the IPv6 prefix it is.
     */
    static String prefix(final InetAddress prefix, final int length) {
        final byte[] bytes = prefix.getAddress();
        final boolean mapped = bytes.length == 4 && length > 32;
        final int bits = mapped ? length - 96 : length;
        for (int i = 0; i < bytes.length; i++) {
            final int keep = Math.max(0, Math.min(8, bits - i * 8));
            bytes[i] &= (byte) (0xff << (8 - keep));
        }
        try {
            return (mapped ? "::ffff:" : "") + InetAddress.getByAddress(bytes).getHostAddress() + "/" + length;
        } catch (final java.net.UnknownHostException e) {
            throw new IllegalArgumentException(e);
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

    private static final class NlriKey {
        private final long peerId;
        private final int rib;
        private final String family;
        private final byte[] key;
        private final long pathId;

        private NlriKey(final long peerId, final int rib, final String family, final byte[] key, final long pathId) {
            this.peerId = peerId;
            this.rib = rib;
            this.family = family;
            this.key = key;
            this.pathId = pathId;
        }

        @Override
        public boolean equals(final Object o) {
            if (this == o) return true;
            if (!(o instanceof NlriKey)) return false;
            final NlriKey that = (NlriKey) o;
            return this.peerId == that.peerId && this.rib == that.rib && this.pathId == that.pathId
                    && this.family.equals(that.family) && Arrays.equals(this.key, that.key);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(this.peerId, this.rib, this.family, this.pathId) + Arrays.hashCode(this.key);
        }
    }

    private static final class NlriChange {
        private final NlriKey key;
        private final Instant timestamp;
        private final Map<String, Object> data;
        private final BmpPathAttributes attributes; // null for a withdraw

        private NlriChange(final NlriKey key, final Instant timestamp, final Map<String, Object> data, final BmpPathAttributes attributes) {
            this.key = key;
            this.timestamp = timestamp;
            this.data = data;
            this.attributes = attributes;
        }
    }

    private static String hex(final byte[] bytes) {
        final StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (final byte b : bytes) {
            hex.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
        }
        return hex.toString();
    }

    /** The fields of an entry as a JSON object. Null values are left out. */
    static String json(final Map<String, Object> data) {
        final StringBuilder json = new StringBuilder("{");
        for (final Map.Entry<String, Object> entry : data.entrySet()) {
            final Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (json.length() > 1) {
                json.append(',');
            }
            jsonString(json, entry.getKey());
            json.append(':');
            if (value instanceof Number || value instanceof Boolean) {
                json.append(value);
            } else {
                jsonString(json, value.toString());
            }
        }
        return json.append('}').toString();
    }

    private static void jsonString(final StringBuilder json, final String value) {
        json.append('"');
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                json.append('\\').append(c);
            } else if (c == 0) {
                // Not a character PostgreSQL can store
                json.append(' ');
            } else if (c < 0x20) {
                json.append(String.format("\\u%04x", (int) c));
            } else {
                json.append(c);
            }
        }
        json.append('"');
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
        private final Map<NlriKey, NlriChange> nlri = new LinkedHashMap<>();

        // Sorted, so that concurrent transactions lock shared attribute rows in the same order
        private final Map<UUID, BmpPathAttributes> attributes = new TreeMap<>();
        private final Set<UUID> storedAttributes = new LinkedHashSet<>();

        private final Set<Long> seenRouters = new LinkedHashSet<>();
        private Instant lastSeen = Instant.EPOCH;

        // Routers whose operations are of a session that a later one replaced
        private final Set<BmpRouterKey> replaced = new HashSet<>();

        private Batch(final Connection connection, final boolean history) {
            this.connection = connection;
            this.history = history;
        }

        private void add(final BmpRibOperation operation) throws SQLException {
            if (operation instanceof BmpRibOperation.RouterSession) {
                this.flush();
                this.routerSession((BmpRibOperation.RouterSession) operation);
                return;
            }
            if (this.replaced.contains(operation.router())) {
                return;
            }

            if (operation.timestamp.isAfter(this.lastSeen)) {
                this.lastSeen = operation.timestamp;
            }

            if (operation instanceof BmpRibOperation.RouteAnnounced) {
                final BmpRibOperation.RouteAnnounced route = (BmpRibOperation.RouteAnnounced) operation;
                final RouteKey key = new RouteKey(this.peerId(route.peer, route.timestamp), route.rib, route.safi, route.distinguisher, route.prefix, route.length, route.pathId);
                this.route(new RouteChange(key, route.timestamp, route.labels, route.attributes));
                if (JdbcBmpRibStore.this.storedAttributes.getIfPresent(route.attributes.hash) == null) {
                    this.attributes.put(route.attributes.hash, route.attributes);
                }

            } else if (operation instanceof BmpRibOperation.RouteWithdrawn) {
                final BmpRibOperation.RouteWithdrawn route = (BmpRibOperation.RouteWithdrawn) operation;
                final RouteKey key = new RouteKey(this.peerId(route.peer, route.timestamp), route.rib, route.safi, route.distinguisher, route.prefix, route.length, route.pathId);
                this.route(new RouteChange(key, route.timestamp, null, null));

            } else if (operation instanceof BmpRibOperation.NlriAnnounced) {
                final BmpRibOperation.NlriAnnounced announced = (BmpRibOperation.NlriAnnounced) operation;
                final NlriKey key = new NlriKey(this.peerId(announced.peer, announced.timestamp), announced.rib, announced.family, announced.key, announced.pathId);
                this.nlri.remove(key);
                this.nlri.put(key, new NlriChange(key, announced.timestamp, announced.data, announced.attributes));
                if (JdbcBmpRibStore.this.storedAttributes.getIfPresent(announced.attributes.hash) == null) {
                    this.attributes.put(announced.attributes.hash, announced.attributes);
                }

            } else if (operation instanceof BmpRibOperation.NlriWithdrawn) {
                final BmpRibOperation.NlriWithdrawn withdrawn = (BmpRibOperation.NlriWithdrawn) operation;
                final NlriKey key = new NlriKey(this.peerId(withdrawn.peer, withdrawn.timestamp), withdrawn.rib, withdrawn.family, withdrawn.key, withdrawn.pathId);
                this.nlri.remove(key);
                this.nlri.put(key, new NlriChange(key, withdrawn.timestamp, null, null));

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
                    statement.setString(1, text(key.location));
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

        private void routerSession(final BmpRibOperation.RouterSession operation) throws SQLException {
            final long routerId = this.routerId(operation.router, operation.timestamp);
            this.replaced.remove(operation.router);

            Long session = null;
            boolean connected = false;
            // Locked, as two sessions of a router may be written by different systems
            try (PreparedStatement statement = this.connection.prepareStatement("SELECT session, connected FROM bmp_routers WHERE id = ? FOR UPDATE")) {
                statement.setLong(1, routerId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    if (resultSet.next()) {
                        session = bigint(resultSet, "session");
                        connected = resultSet.getBoolean("connected");
                    }
                }
            }
            if (session != null && session == operation.session) {
                return;
            }
            // Sessions are ordered by the clock of the system that accepted them. One that seems to
            // be older is taken when the router is not connected, so that a clock that is behind
            // does not shut a router out.
            if (session != null && operation.session < session && connected) {
                this.replaced.add(operation.router);
                return;
            }
            if (session != null) {
                resetPeers(this.connection, "= ?", routerId, operation.timestamp, this.history);
            }
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "UPDATE bmp_routers SET session = ?, connected = true, connected_at = ?, disconnected_at = NULL, term_reason = NULL WHERE id = ?")) {
                statement.setLong(1, operation.session);
                statement.setTimestamp(2, Timestamp.from(operation.timestamp));
                statement.setLong(3, routerId);
                statement.executeUpdate();
            }
        }

        private void routerConnected(final BmpRibOperation.RouterConnected operation) throws SQLException {
            // Routers may repeat their initiation message during a session, so nothing is reset here
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "UPDATE bmp_routers SET connected = true,"
                            + " connected_at = CASE WHEN connected THEN connected_at ELSE ? END,"
                            + " disconnected_at = NULL, term_reason = NULL, system_id = ?, name = ?, description = ?"
                            + " WHERE id = ?")) {
                statement.setTimestamp(1, Timestamp.from(operation.timestamp));
                statement.setString(2, text(operation.systemId));
                statement.setString(3, text(operation.name));
                statement.setString(4, text(operation.description));
                statement.setLong(5, this.routerId(operation.router, operation.timestamp));
                statement.executeUpdate();
            }
        }

        private void routerDisconnected(final BmpRibOperation.RouterDisconnected operation) throws SQLException {
            final long routerId = this.routerId(operation.router, operation.timestamp);
            try (PreparedStatement statement = this.connection.prepareStatement(
                    // The first report of the end of a session is the one that says why
                    "UPDATE bmp_routers SET connected = false, disconnected_at = ?, term_reason = ? WHERE id = ? AND connected")) {
                statement.setTimestamp(1, Timestamp.from(operation.timestamp));
                statement.setString(2, text(operation.reason));
                statement.setLong(3, routerId);
                statement.executeUpdate();
            }
            resetPeers(this.connection, "= ?", routerId, operation.timestamp, this.history);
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
                statement.setString(3, text(operation.systemId));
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
                statement.setString(7, text(operation.hostname));
                statement.setString(8, text(operation.tableName));
                statement.setString(9, address(operation.localAddress));
                statement.setObject(10, operation.localPort, Types.INTEGER);
                statement.setObject(11, operation.remotePort, Types.INTEGER);
                statement.setObject(12, operation.localAsn, Types.BIGINT);
                statement.setString(13, address(operation.localBgpId));
                statement.setObject(14, operation.holdTimeSent, Types.INTEGER);
                statement.setObject(15, operation.holdTimeReceived, Types.INTEGER);
                statement.setString(16, text(operation.capabilitiesSent));
                statement.setString(17, text(operation.capabilitiesReceived));
                statement.setTimestamp(18, Timestamp.from(operation.timestamp));
                id = queryId(statement);
            }
            JdbcBmpRibStore.this.peerIds.put(key, id);

            // The router sends the whole table again after a session was established
            this.forget(id, operation.timestamp);
        }

        /** Removes what the RIBs of a peer were known to hold. */
        private void forget(final long peerId, final Instant timestamp) throws SQLException {
            forgetRoutes(this.connection, "= ?", peerId, timestamp, this.history);
        }

        private void peerDown(final BmpRibOperation.PeerDown operation) throws SQLException {
            final long id = this.peerId(operation.peer, operation.timestamp);
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "UPDATE bmp_peers SET up = false, last_down = ?, down_reason = ? WHERE id = ?")) {
                statement.setTimestamp(1, Timestamp.from(operation.timestamp));
                statement.setString(2, text(operation.reason));
                statement.setLong(3, id);
                statement.executeUpdate();
            }
            this.forget(id, operation.timestamp);
        }

        private void flush() throws SQLException {
            this.flushAttributes();
            // Before the routes: a withdrawal is recorded with what the route was
            this.flushHistory();
            this.flushRoutes();
            this.flushNlri();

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
                                + " USING unnest(?::int8[], ?::int2[], ?::int2[], ?::int8[], ?::text[], ?::int8[]) AS d(peer_id, rib, safi, distinguisher, prefix, path_id)"
                                + " WHERE r.peer_id = d.peer_id AND r.rib = d.rib AND r.safi = d.safi AND r.distinguisher = d.distinguisher"
                                + " AND r.prefix = network(d.prefix::inet) AND r.path_id = d.path_id")) {
                    statement.setArray(1, this.array("int8", withdrawn, c -> c.key.peerId));
                    statement.setArray(2, this.array("int2", withdrawn, c -> (short) c.key.rib));
                    statement.setArray(3, this.array("int2", withdrawn, c -> (short) c.key.safi));
                    statement.setArray(4, this.array("int8", withdrawn, c -> c.key.distinguisher));
                    statement.setArray(5, this.array("text", withdrawn, c -> c.key.prefix));
                    statement.setArray(6, this.array("int8", withdrawn, c -> c.key.pathId));
                    statement.executeUpdate();
                }
            }

            if (!announced.isEmpty()) {
                this.markUp(announced.stream().map(c -> c.key.peerId).distinct().toArray());

                try (PreparedStatement statement = this.connection.prepareStatement(
                        "INSERT INTO bmp_routes (peer_id, rib, safi, distinguisher, prefix, path_id, labels, attributes, origin_as, updated)"
                                // network() clears bits beyond the prefix length, which the cidr type rejects
                                + " SELECT r.peer_id, r.rib, r.safi, r.distinguisher, network(r.prefix::inet), r.path_id, r.labels, r.attributes, r.origin_as, r.updated::timestamptz"
                                + " FROM unnest(?::int8[], ?::int2[], ?::int2[], ?::int8[], ?::text[], ?::int8[], ?::text[], ?::uuid[], ?::int8[], ?::text[])"
                                + " AS r(peer_id, rib, safi, distinguisher, prefix, path_id, labels, attributes, origin_as, updated)"
                                + " ON CONFLICT (peer_id, rib, safi, distinguisher, prefix, path_id) DO UPDATE SET"
                                + " labels = EXCLUDED.labels, attributes = EXCLUDED.attributes, origin_as = EXCLUDED.origin_as, updated = EXCLUDED.updated")) {
                    statement.setArray(1, this.array("int8", announced, c -> c.key.peerId));
                    statement.setArray(2, this.array("int2", announced, c -> (short) c.key.rib));
                    statement.setArray(3, this.array("int2", announced, c -> (short) c.key.safi));
                    statement.setArray(4, this.array("int8", announced, c -> c.key.distinguisher));
                    statement.setArray(5, this.array("text", announced, c -> c.key.prefix));
                    statement.setArray(6, this.array("int8", announced, c -> c.key.pathId));
                    statement.setArray(7, this.array("text", announced, c -> c.labels));
                    statement.setArray(8, this.array("uuid", announced, c -> c.attributes.hash));
                    statement.setArray(9, this.array("int8", announced, c -> c.attributes.originAs));
                    statement.setArray(10, this.array("text", announced, c -> c.timestamp.toString()));
                    statement.executeUpdate();
                }
            }
        }

        /**
         * A peer that announces routes is up. Its row may say otherwise after the BMP session was
         * lost and came back, as the peer is then known by its cached id, in this or another
         * system that writes.
         */
        private void markUp(final Object[] peerIds) throws SQLException {
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "UPDATE bmp_peers SET up = true, last_up = ?, down_reason = NULL WHERE NOT up AND id = ANY(?)")) {
                statement.setTimestamp(1, Timestamp.from(this.lastSeen));
                statement.setArray(2, this.connection.createArrayOf("int8", peerIds));
                statement.executeUpdate();
            }
        }

        private void flushNlri() throws SQLException {
            if (this.nlri.isEmpty()) {
                return;
            }
            final List<NlriChange> withdrawn = new ArrayList<>();
            final List<NlriChange> announced = new ArrayList<>();
            for (final NlriChange change : this.nlri.values()) {
                (change.attributes == null ? withdrawn : announced).add(change);
            }
            this.nlri.clear();

            if (!withdrawn.isEmpty()) {
                try (PreparedStatement statement = this.connection.prepareStatement(
                        "DELETE FROM bmp_nlri n"
                                + // Keys are sent in hexadecimal: the driver has no arrays of bytea
                                " USING unnest(?::int8[], ?::int2[], ?::text[], ?::text[], ?::int8[]) AS d(peer_id, rib, family, key, path_id)"
                                + " WHERE n.peer_id = d.peer_id AND n.rib = d.rib AND n.family = d.family AND n.key = decode(d.key, 'hex') AND n.path_id = d.path_id")) {
                    statement.setArray(1, this.array("int8", withdrawn, c -> c.key.peerId));
                    statement.setArray(2, this.array("int2", withdrawn, c -> (short) c.key.rib));
                    statement.setArray(3, this.array("text", withdrawn, c -> c.key.family));
                    statement.setArray(4, this.array("text", withdrawn, c -> hex(c.key.key)));
                    statement.setArray(5, this.array("int8", withdrawn, c -> c.key.pathId));
                    statement.executeUpdate();
                }
            }

            if (!announced.isEmpty()) {
                this.markUp(announced.stream().map(c -> c.key.peerId).distinct().toArray());

                try (PreparedStatement statement = this.connection.prepareStatement(
                        "INSERT INTO bmp_nlri (peer_id, rib, family, key, path_id, data, attributes, updated)"
                                + " SELECT n.peer_id, n.rib, n.family, decode(n.key, 'hex'), n.path_id, n.data::jsonb, n.attributes, n.updated::timestamptz"
                                + " FROM unnest(?::int8[], ?::int2[], ?::text[], ?::text[], ?::int8[], ?::text[], ?::uuid[], ?::text[])"
                                + " AS n(peer_id, rib, family, key, path_id, data, attributes, updated)"
                                + " ON CONFLICT (peer_id, rib, family, key, path_id) DO UPDATE SET"
                                + " data = EXCLUDED.data, attributes = EXCLUDED.attributes, updated = EXCLUDED.updated")) {
                    statement.setArray(1, this.array("int8", announced, c -> c.key.peerId));
                    statement.setArray(2, this.array("int2", announced, c -> (short) c.key.rib));
                    statement.setArray(3, this.array("text", announced, c -> c.key.family));
                    statement.setArray(4, this.array("text", announced, c -> hex(c.key.key)));
                    statement.setArray(5, this.array("int8", announced, c -> c.key.pathId));
                    statement.setArray(6, this.array("text", announced, c -> json(c.data)));
                    statement.setArray(7, this.array("uuid", announced, c -> c.attributes.hash));
                    statement.setArray(8, this.array("text", announced, c -> c.timestamp.toString()));
                    statement.executeUpdate();
                }
            }
        }

        private void flushHistory() throws SQLException {
            if (this.changes.isEmpty()) {
                return;
            }
            final Instant now = Instant.now();
            try (PreparedStatement statement = this.connection.prepareStatement(
                    "WITH h AS (INSERT INTO bmp_route_history (changed, peer_id, rib, safi, distinguisher, prefix, path_id, withdrawn, attributes, origin_as)"
                            + " SELECT h.changed::timestamptz, h.peer_id, h.rib, h.safi, h.distinguisher, network(h.prefix::inet), h.path_id, h.withdrawn,"
                            + " COALESCE(h.attributes, r.attributes), COALESCE(h.origin_as, r.origin_as)"
                            + " FROM unnest(?::text[], ?::int8[], ?::int2[], ?::int2[], ?::int8[], ?::text[], ?::int8[], ?::bool[], ?::uuid[], ?::int8[])"
                            + " AS h(changed, peer_id, rib, safi, distinguisher, prefix, path_id, withdrawn, attributes, origin_as)"
                            // Only a withdrawal comes without attributes: it takes those of the route it ends
                            + " LEFT JOIN bmp_routes r ON h.withdrawn AND r.peer_id = h.peer_id AND r.rib = h.rib AND r.safi = h.safi AND r.distinguisher = h.distinguisher"
                            + " AND r.prefix = network(h.prefix::inet) AND r.path_id = h.path_id"
                            + " RETURNING withdrawn, attributes)"
                            // No route refers to these any more: they are kept for as long as the history is, counted from here
                            + " UPDATE bmp_path_attributes a SET last_seen = ? WHERE a.last_seen < ?"
                            + " AND a.hash IN (SELECT h.attributes FROM h WHERE h.withdrawn AND h.attributes IS NOT NULL)")) {
                statement.setArray(1, this.array("text", this.changes, c -> c.timestamp.toString()));
                statement.setArray(2, this.array("int8", this.changes, c -> c.key.peerId));
                statement.setArray(3, this.array("int2", this.changes, c -> (short) c.key.rib));
                statement.setArray(4, this.array("int2", this.changes, c -> (short) c.key.safi));
                statement.setArray(5, this.array("int8", this.changes, c -> c.key.distinguisher));
                statement.setArray(6, this.array("text", this.changes, c -> c.key.prefix));
                statement.setArray(7, this.array("int8", this.changes, c -> c.key.pathId));
                statement.setArray(8, this.array("bool", this.changes, c -> c.attributes == null));
                statement.setArray(9, this.array("uuid", this.changes, c -> c.attributes == null ? null : c.attributes.hash));
                statement.setArray(10, this.array("int8", this.changes, c -> c.attributes == null ? null : c.attributes.originAs));
                statement.setTimestamp(11, Timestamp.from(now));
                statement.setTimestamp(12, Timestamp.from(now.minus(ATTRIBUTES_REFRESH)));
                statement.executeUpdate();
            }
            this.changes.clear();
        }

        private <T> java.sql.Array array(final String type, final List<T> rows, final java.util.function.Function<T, Object> column) throws SQLException {
            final Object[] values = new Object[rows.size()];
            for (int i = 0; i < values.length; i++) {
                final Object value = column.apply(rows.get(i));
                values[i] = value instanceof String ? text((String) value) : value;
            }
            return this.connection.createArrayOf(type, values);
        }
    }

    /**
     * Removes what the RIBs of peers were known to hold. With history, each route is recorded as
     * withdrawn first, as that is what became of it.
     *
     * @param peerCondition the condition on peer_id, with one parameter
     */
    private static void forgetRoutes(final Connection connection, final String peerCondition, final Object parameter, final Instant timestamp, final boolean history) throws SQLException {
        if (history) {
            final Instant now = Instant.now();
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE bmp_path_attributes a SET last_seen = ? WHERE a.last_seen < ?"
                            + " AND a.hash IN (SELECT r.attributes FROM bmp_routes r WHERE r.peer_id " + peerCondition + ")")) {
                statement.setTimestamp(1, Timestamp.from(now));
                statement.setTimestamp(2, Timestamp.from(now.minus(ATTRIBUTES_REFRESH)));
                statement.setObject(3, parameter);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO bmp_route_history (changed, peer_id, rib, safi, distinguisher, prefix, path_id, withdrawn, attributes, origin_as)"
                            + " SELECT ?, r.peer_id, r.rib, r.safi, r.distinguisher, r.prefix, r.path_id, true, r.attributes, r.origin_as"
                            + " FROM bmp_routes r WHERE r.peer_id " + peerCondition)) {
                statement.setTimestamp(1, Timestamp.from(timestamp));
                statement.setObject(2, parameter);
                statement.executeUpdate();
            }
        }
        for (final String table : RIB_TABLES) {
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM " + table + " WHERE peer_id " + peerCondition)) {
                statement.setObject(1, parameter);
                statement.executeUpdate();
            }
        }
    }

    /**
     * Marks the peers of the routers down and forgets their routes.
     *
     * @param routerCondition the condition on bmp_peers.router_id, with one parameter
     */
    private static void resetPeers(final Connection connection, final String routerCondition, final Object routers, final Instant timestamp, final boolean history) throws SQLException {
        forgetRoutes(connection, "IN (SELECT id FROM bmp_peers WHERE router_id " + routerCondition + ")", routers, timestamp, history);
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE bmp_peers SET up = false, last_down = ?, down_reason = 'BMP session ended' WHERE up AND router_id " + routerCondition)) {
            statement.setTimestamp(1, Timestamp.from(timestamp));
            statement.setObject(2, routers);
            statement.executeUpdate();
        }
    }

    @Override
    public int disconnectRouters(final String systemId, final Collection<InetAddress> connected, final Instant before, final String reason, final boolean history) {
        final Instant now = Instant.now();
        final Object[] addresses = connected.stream().map(InetAddress::getHostAddress).toArray();
        return this.transaction("mark the routers of " + systemId + " as disconnected", connection -> {
            final List<Long> routers = new ArrayList<>();
            // The router first and its peers and routes after, the order apply() takes them in
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE bmp_routers SET connected = false, disconnected_at = ?, term_reason = ?"
                            + " WHERE connected AND system_id = ? AND NOT (source_address = ANY(?::text[]::inet[]))"
                            + " AND (?::timestamptz IS NULL OR connected_at IS NULL OR connected_at < ?::timestamptz) RETURNING id")) {
                statement.setTimestamp(1, Timestamp.from(now));
                statement.setString(2, text(reason));
                statement.setString(3, text(systemId));
                statement.setArray(4, connection.createArrayOf("text", addresses));
                statement.setString(5, before == null ? null : before.toString());
                statement.setString(6, before == null ? null : before.toString());
                try (ResultSet resultSet = statement.executeQuery()) {
                    while (resultSet.next()) {
                        routers.add(resultSet.getLong(1));
                    }
                }
            }
            if (!routers.isEmpty()) {
                resetPeers(connection, "= ANY(?)", connection.createArrayOf("int8", routers.toArray()), now, history);
            }
            return routers.size();
        });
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
                             + " AND NOT EXISTS (SELECT 1 FROM bmp_routes r WHERE r.attributes = a.hash)"
                             + " AND NOT EXISTS (SELECT 1 FROM bmp_nlri n WHERE n.attributes = a.hash)")) {
            statement.setTimestamp(1, Timestamp.from(Instant.now().minus(age)));
            return statement.executeUpdate();
        } catch (final SQLException e) {
            throw new IllegalStateException("Failed to remove unused path attributes", e);
        }
    }

    private static String midnight(final LocalDate day) {
        // With the offset: a bare date is read in the time zone of the session
        return "'" + day + " 00:00:00+00'";
    }

    private void createPartition(final Statement statement, final LocalDate day) throws SQLException {
        final String name = PARTITION_PREFIX + PARTITION_SUFFIX.format(day);
        final String bounds = "FOR VALUES FROM (" + midnight(day) + ") TO (" + midnight(day.plusDays(1)) + ")";
        try {
            statement.execute("CREATE TABLE IF NOT EXISTS " + name + " PARTITION OF bmp_route_history " + bounds);
        } catch (final SQLException e) {
            // 23514 check_violation: rows of that day were written before its partition existed and
            // are in the default partition, which they have to leave first
            if (!"23514".equals(e.getSQLState())) {
                throw e;
            }
            this.transaction("move the route history of " + day + " to its partition", connection -> {
                try (Statement move = connection.createStatement()) {
                    move.execute("CREATE TABLE " + name + " (LIKE bmp_route_history INCLUDING DEFAULTS INCLUDING CONSTRAINTS)");
                    move.execute("WITH moved AS (DELETE FROM bmp_route_history_default WHERE changed >= " + midnight(day)
                            + " AND changed < " + midnight(day.plusDays(1)) + " RETURNING *) INSERT INTO " + name + " SELECT * FROM moved");
                    move.execute("ALTER TABLE bmp_route_history ATTACH PARTITION " + name + " " + bounds);
                }
                return null;
            });
        }
    }

    @Override
    public void maintainRouteHistory(final Duration retention, final boolean create) {
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final LocalDate oldest = today.minusDays(Math.max(1, retention.toDays()));
        try (Connection connection = this.dataSource.getConnection(); Statement statement = connection.createStatement()) {
            for (int ahead = 0; create && ahead <= 2; ahead++) {
                this.createPartition(statement, today.plusDays(ahead));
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
                statement.execute("DROP TABLE IF EXISTS " + name);
            }

            statement.execute("DELETE FROM bmp_route_history_default WHERE changed < " + midnight(oldest));
        } catch (final SQLException e) {
            throw new IllegalStateException("Failed to maintain the route history", e);
        }
    }

    // ---- Reading

    private static final long EXACT_COUNT_LIMIT = 100_000;

    private static final String[] RIB_NAMES = {"adj-rib-in-pre-policy", "adj-rib-in-post-policy", "adj-rib-out-pre-policy", "adj-rib-out-post-policy", "loc-rib"};
    private static final String[] PEER_TYPES = {"global", "rd", "local", "loc-rib"};

    @FunctionalInterface
    private interface RowMapper<T> {
        T map(ResultSet resultSet) throws SQLException;
    }

    private <T> List<T> query(final String sql, final List<Object> parameters, final RowMapper<T> mapper) {
        try (Connection connection = this.dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.size(); i++) {
                statement.setObject(i + 1, parameters.get(i));
            }
            final List<T> rows = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows.add(mapper.map(resultSet));
                }
            }
            return rows;
        } catch (final SQLException e) {
            // 22P02 invalid_text_representation, i.e. a prefix that is none
            if ("22P02".equals(e.getSQLState())) {
                throw new IllegalArgumentException(e.getMessage(), e);
            }
            throw new IllegalStateException("Failed to read BMP data", e);
        }
    }

    private static Long millis(final ResultSet resultSet, final String column) throws SQLException {
        final Timestamp timestamp = resultSet.getTimestamp(column);
        return timestamp == null ? null : timestamp.getTime();
    }

    private static Integer integer(final ResultSet resultSet, final String column) throws SQLException {
        final int value = resultSet.getInt(column);
        return resultSet.wasNull() ? null : value;
    }

    private static Long bigint(final ResultSet resultSet, final String column) throws SQLException {
        final long value = resultSet.getLong(column);
        return resultSet.wasNull() ? null : value;
    }

    /** As routers display it, see RFC 4364, section 4.2. */
    private static String distinguisher(final long distinguisher) {
        if (distinguisher == 0) {
            return null;
        }
        switch ((int) (distinguisher >>> 48)) {
            case 0:
                return ((distinguisher >>> 32) & 0xFFFF) + ":" + (distinguisher & 0xFFFFFFFFL);
            case 1:
                return ((distinguisher >>> 40) & 0xFF) + "." + ((distinguisher >>> 32) & 0xFF) + "." + ((distinguisher >>> 24) & 0xFF) + "." + ((distinguisher >>> 16) & 0xFF)
                        + ":" + (distinguisher & 0xFFFF);
            case 2:
                return ((distinguisher >>> 16) & 0xFFFFFFFFL) + ":" + (distinguisher & 0xFFFF);
            default:
                return Long.toUnsignedString(distinguisher);
        }
    }

    @Override
    public BmpSummary getSummary() {
        return this.query("SELECT (SELECT count(*) FROM bmp_routers) AS routers,"
                + " (SELECT count(*) FROM bmp_routers WHERE connected) AS routers_connected,"
                + " (SELECT count(*) FROM bmp_peers) AS peers,"
                + " (SELECT count(*) FROM bmp_peers WHERE up) AS peers_up,"
                // An exact count reads every row of what may be the largest table of the database
                + " (SELECT GREATEST(reltuples, 0)::bigint FROM pg_class WHERE relname = 'bmp_routes') AS routes,"
                + " (SELECT GREATEST(reltuples, 0)::bigint FROM pg_class WHERE relname = 'bmp_path_attributes') AS path_attributes",
                Collections.emptyList(), resultSet -> {
                    final BmpSummary summary = new BmpSummary();
                    summary.routers = resultSet.getInt("routers");
                    summary.routersConnected = resultSet.getInt("routers_connected");
                    summary.peers = resultSet.getInt("peers");
                    summary.peersUp = resultSet.getInt("peers_up");
                    summary.routes = this.count("bmp_routes", resultSet.getLong("routes"));
                    summary.pathAttributes = this.count("bmp_path_attributes", resultSet.getLong("path_attributes"));
                    return summary;
                }).get(0);
    }

    /**
     * The estimate of a large table, and the exact count of one that is small enough to count: the
     * estimate is only as recent as the last analyze, which shows on a table of a few rows.
     */
    private long count(final String table, final long estimate) {
        if (estimate > EXACT_COUNT_LIMIT) {
            return estimate;
        }
        return this.query("SELECT count(*) FROM (SELECT 1 FROM " + table + " LIMIT " + (EXACT_COUNT_LIMIT + 1) + ") t",
                Collections.emptyList(), resultSet -> resultSet.getLong(1)).get(0);
    }

    private static final String ROUTER_SELECT = "SELECT r.id, r.location, host(r.source_address) AS source_address, host(r.bgp_id) AS bgp_id,"
            + " r.node_id, n.nodelabel, r.name, r.description, r.system_id, r.connected, r.connected_at, r.disconnected_at, r.term_reason, r.last_seen,"
            + " (SELECT count(*) FROM bmp_peers p WHERE p.router_id = r.id) AS peers,"
            + " (SELECT count(*) FROM bmp_peers p WHERE p.router_id = r.id AND p.up) AS peers_up"
            + " FROM bmp_routers r LEFT JOIN node n ON n.nodeid = r.node_id";

    private static BmpRouterState router(final ResultSet resultSet) throws SQLException {
        final BmpRouterState router = new BmpRouterState();
        router.id = resultSet.getLong("id");
        router.location = resultSet.getString("location");
        router.sourceAddress = resultSet.getString("source_address");
        router.bgpId = resultSet.getString("bgp_id");
        router.nodeId = integer(resultSet, "node_id");
        router.nodeLabel = resultSet.getString("nodelabel");
        router.name = resultSet.getString("name");
        router.description = resultSet.getString("description");
        router.systemId = resultSet.getString("system_id");
        router.connected = resultSet.getBoolean("connected");
        router.connectedAt = millis(resultSet, "connected_at");
        router.disconnectedAt = millis(resultSet, "disconnected_at");
        router.termReason = resultSet.getString("term_reason");
        router.lastSeen = millis(resultSet, "last_seen");
        router.peers = resultSet.getInt("peers");
        router.peersUp = resultSet.getInt("peers_up");
        return router;
    }

    @Override
    public List<BmpRouterState> findRouters(final Integer nodeId, final int limit, final int offset) {
        final List<Object> parameters = new ArrayList<>();
        String where = "";
        if (nodeId != null) {
            where = " WHERE r.node_id = ?";
            parameters.add(nodeId);
        }
        parameters.add(limit);
        parameters.add(offset);
        return this.query(ROUTER_SELECT + where + " ORDER BY r.name NULLS LAST, r.source_address, r.id LIMIT ? OFFSET ?", parameters, JdbcBmpRibStore::router);
    }

    @Override
    public BmpRouterState getRouter(final long id) {
        final List<BmpRouterState> routers = this.query(ROUTER_SELECT + " WHERE r.id = ?", Collections.singletonList(id), JdbcBmpRibStore::router);
        return routers.isEmpty() ? null : routers.get(0);
    }

    // The node of a peer is the one that has the peer address as an interface at the location of the router
    private static final String PEER_SELECT = "SELECT p.*, host(p.address) AS peer_address, host(p.bgp_id) AS peer_bgp_id,"
            + " host(p.local_address) AS peer_local_address, host(p.local_bgp_id) AS peer_local_bgp_id,"
            + " COALESCE(r.name, host(r.source_address)) AS router_name, r.node_id, n.nodelabel,"
            + " (SELECT i.as_name FROM bmp_asn_info i WHERE i.asn = p.asn LIMIT 1) AS as_name,"
            + " pn.nodeid AS peer_node_id, pn.nodelabel AS peer_node_label"
            + " FROM bmp_peers p JOIN bmp_routers r ON r.id = p.router_id LEFT JOIN node n ON n.nodeid = r.node_id"
            + " LEFT JOIN LATERAL (SELECT x.nodeid, x.nodelabel FROM ipinterface ip JOIN node x ON x.nodeid = ip.nodeid"
            // ipaddr is text in a spelling of its own, opennms_safe_inet() and its index make it comparable
            + "   WHERE p.peer_type <> 3 AND opennms_safe_inet(ip.ipaddr) = p.address AND x.location = r.location ORDER BY x.nodeid LIMIT 1) pn ON true";

    private static BmpPeerState peer(final ResultSet resultSet) throws SQLException {
        final BmpPeerState peer = new BmpPeerState();
        peer.id = resultSet.getLong("id");
        peer.routerId = resultSet.getLong("router_id");
        peer.routerName = resultSet.getString("router_name");
        peer.nodeId = integer(resultSet, "node_id");
        peer.nodeLabel = resultSet.getString("nodelabel");
        final int type = resultSet.getInt("peer_type");
        peer.type = type >= 0 && type < PEER_TYPES.length ? PEER_TYPES[type] : Integer.toString(type);
        peer.distinguisher = distinguisher(resultSet.getLong("distinguisher"));
        peer.address = type == 3 ? null : resultSet.getString("peer_address");
        peer.asn = bigint(resultSet, "asn");
        peer.asName = resultSet.getString("as_name");
        peer.bgpId = resultSet.getString("peer_bgp_id");
        peer.hostname = resultSet.getString("hostname");
        peer.tableName = resultSet.getString("table_name");
        peer.localAddress = resultSet.getString("peer_local_address");
        peer.localPort = integer(resultSet, "local_port");
        peer.remotePort = integer(resultSet, "remote_port");
        peer.localAsn = bigint(resultSet, "local_asn");
        peer.localBgpId = resultSet.getString("peer_local_bgp_id");
        peer.holdTimeSent = integer(resultSet, "hold_time_sent");
        peer.holdTimeReceived = integer(resultSet, "hold_time_received");
        peer.capabilitiesSent = resultSet.getString("capabilities_sent");
        peer.capabilitiesReceived = resultSet.getString("capabilities_received");
        peer.up = resultSet.getBoolean("up");
        peer.lastUp = millis(resultSet, "last_up");
        peer.lastDown = millis(resultSet, "last_down");
        peer.downReason = resultSet.getString("down_reason");
        peer.peerNodeId = integer(resultSet, "peer_node_id");
        peer.peerNodeLabel = resultSet.getString("peer_node_label");
        return peer;
    }

    @Override
    public List<BmpPeerState> findPeers(final Long routerId, final Integer nodeId, final Long asn, final Boolean up, final int limit, final int offset) {
        final List<Object> parameters = new ArrayList<>();
        final List<String> conditions = new ArrayList<>();
        if (routerId != null) {
            conditions.add("p.router_id = ?");
            parameters.add(routerId);
        }
        if (nodeId != null) {
            conditions.add("r.node_id = ?");
            parameters.add(nodeId);
        }
        if (asn != null) {
            conditions.add("p.asn = ?");
            parameters.add(asn);
        }
        if (up != null) {
            conditions.add("p.up = ?");
            parameters.add(up);
        }
        parameters.add(limit);
        parameters.add(offset);
        return this.query(PEER_SELECT + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions))
                + " ORDER BY r.name NULLS LAST, p.router_id, p.peer_type, p.address, p.distinguisher LIMIT ? OFFSET ?", parameters, JdbcBmpRibStore::peer);
    }

    @Override
    public BmpPeerState getPeer(final long id) {
        final List<BmpPeerState> peers = this.query(PEER_SELECT + " WHERE p.id = ?", Collections.singletonList(id), JdbcBmpRibStore::peer);
        if (peers.isEmpty()) {
            return null;
        }
        final BmpPeerState peer = peers.get(0);
        peer.routes = new LinkedHashMap<>();
        this.query("SELECT rib, count(*) AS routes FROM bmp_routes WHERE peer_id = ? GROUP BY rib ORDER BY rib", Collections.singletonList(id), resultSet -> {
            final int rib = resultSet.getInt("rib");
            return peer.routes.put(rib >= 0 && rib < RIB_NAMES.length ? RIB_NAMES[rib] : Integer.toString(rib), resultSet.getLong("routes"));
        });
        return peer;
    }

    // A route is valid if a ROA covering it names its origin and allows its length, invalid if
    // ROAs cover it but none does, see RFC 6811. Covering ROAs are found by one probe per length.
    private static final String RPKI = "CASE WHEN t.origin_as IS NULL THEN NULL"
            + " WHEN EXISTS (SELECT 1 FROM bmp_rpki_info k WHERE k.network = ANY (SELECT network(set_masklen(t.prefix::inet, g)) FROM generate_series(0, masklen(t.prefix)) g)"
            + "   AND k.origin_as = t.origin_as AND masklen(t.prefix) <= k.prefix_len_max) THEN 'valid'"
            + " WHEN EXISTS (SELECT 1 FROM bmp_rpki_info k WHERE k.network = ANY (SELECT network(set_masklen(t.prefix::inet, g)) FROM generate_series(0, masklen(t.prefix)) g)) THEN 'invalid'"
            + " ELSE 'not-found' END AS rpki";

    private static final String ROUTE_COLUMNS = " t.peer_id, t.rib, t.safi, t.distinguisher, t.prefix::text AS route_prefix, t.path_id, t.origin_as,"
            + " host(p.address) AS peer_address, p.peer_type, p.asn AS peer_asn, p.router_id, COALESCE(r.name, host(r.source_address)) AS router_name, r.node_id,"
            + " a.origin, a.as_path, a.as_path_length, host(a.next_hop) AS next_hop, a.med, a.local_pref, a.aggregator, a.communities,"
            + " a.ext_communities, a.large_communities, a.cluster_list, host(a.originator_id) AS originator_id, a.atomic_aggregate,"
            + " (SELECT i.as_name FROM bmp_asn_info i WHERE i.asn = t.origin_as LIMIT 1) AS origin_as_name, " + RPKI;

    private static final String ROUTE_JOINS = " JOIN bmp_peers p ON p.id = t.peer_id JOIN bmp_routers r ON r.id = p.router_id"
            + " LEFT JOIN bmp_path_attributes a ON a.hash = t.attributes";

    private static String safi(final int safi) {
        switch (safi) {
            case BmpRibOperation.SAFI_UNICAST:
                return "unicast";
            case BmpRibOperation.SAFI_LABELED_UNICAST:
                return "labeled-unicast";
            case BmpRibOperation.SAFI_VPN:
                return "vpn";
            default:
                return Integer.toString(safi);
        }
    }

    private static BmpRouteState route(final ResultSet resultSet, final boolean history) throws SQLException {
        final BmpRouteState route = new BmpRouteState();
        route.peerId = resultSet.getLong("peer_id");
        route.peerAddress = resultSet.getInt("peer_type") == 3 ? null : resultSet.getString("peer_address");
        route.peerAsn = bigint(resultSet, "peer_asn");
        route.routerId = resultSet.getLong("router_id");
        route.routerName = resultSet.getString("router_name");
        route.nodeId = integer(resultSet, "node_id");
        final int rib = resultSet.getInt("rib");
        route.rib = rib >= 0 && rib < RIB_NAMES.length ? RIB_NAMES[rib] : Integer.toString(rib);
        route.safi = safi(resultSet.getInt("safi"));
        route.distinguisher = distinguisher(resultSet.getLong("distinguisher"));
        route.prefix = resultSet.getString("route_prefix");
        route.pathId = resultSet.getLong("path_id");
        route.originAs = bigint(resultSet, "origin_as");
        route.originAsName = resultSet.getString("origin_as_name");
        route.origin = resultSet.getString("origin");
        route.asPath = resultSet.getString("as_path");
        route.asPathLength = integer(resultSet, "as_path_length");
        route.nextHop = resultSet.getString("next_hop");
        route.med = bigint(resultSet, "med");
        route.localPref = bigint(resultSet, "local_pref");
        route.aggregator = resultSet.getString("aggregator");
        route.communities = resultSet.getString("communities");
        route.extCommunities = resultSet.getString("ext_communities");
        route.largeCommunities = resultSet.getString("large_communities");
        route.clusterList = resultSet.getString("cluster_list");
        route.originatorId = resultSet.getString("originator_id");
        final boolean atomicAggregate = resultSet.getBoolean("atomic_aggregate");
        route.atomicAggregate = resultSet.wasNull() ? null : atomicAggregate;
        route.rpki = resultSet.getString("rpki");
        if (history) {
            route.updated = millis(resultSet, "changed");
            route.withdrawn = resultSet.getBoolean("withdrawn");
        } else {
            route.updated = millis(resultSet, "updated");
            route.labels = resultSet.getString("labels");
        }
        return route;
    }

    /**
     * @return the order of the result, which follows the way the prefix is matched
     */
    private static String routeConditions(final RouteFilter filter, final List<String> conditions, final List<Object> parameters) {
        String order = "t.prefix, t.peer_id, t.rib, t.safi, t.distinguisher, t.path_id";
        if (filter.prefix != null && !filter.prefix.trim().isEmpty()) {
            final String prefix = filter.prefix.trim();
            switch (filter.match) {
                case EXACT:
                    conditions.add("t.prefix = network(?::inet)");
                    parameters.add(prefix);
                    break;
                case MORE_SPECIFIC:
                    // Subnets sort directly after their supernet, so they are one range of the index
                    conditions.add("t.prefix >= network(?::inet) AND t.prefix <= set_masklen(broadcast(?::inet), CASE family(?::inet) WHEN 4 THEN 32 ELSE 128 END)");
                    parameters.add(prefix);
                    parameters.add(prefix);
                    parameters.add(prefix);
                    break;
                default:
                    // One probe of the index per prefix length, instead of an index made for containment
                    conditions.add("t.prefix = ANY (SELECT network(set_masklen(?::inet, g)) FROM generate_series(0, masklen(?::inet)) g)");
                    parameters.add(prefix);
                    parameters.add(prefix);
                    order = "masklen(t.prefix) DESC, t.peer_id, t.rib, t.safi, t.distinguisher, t.path_id";
                    break;
            }
        }
        if (filter.peerId != null) {
            conditions.add("t.peer_id = ?");
            parameters.add(filter.peerId);
        }
        if (filter.routerId != null) {
            conditions.add("p.router_id = ?");
            parameters.add(filter.routerId);
        }
        if (filter.nodeId != null) {
            conditions.add("r.node_id = ?");
            parameters.add(filter.nodeId);
        }
        if (filter.rib != null) {
            conditions.add("t.rib = ?");
            parameters.add(filter.rib);
        }
        if (filter.originAs != null) {
            conditions.add("t.origin_as = ?");
            parameters.add(filter.originAs);
        }
        if (filter.pathAs != null) {
            conditions.add("a.as_path_asns @> ARRAY[?]::bigint[]");
            parameters.add(filter.pathAs);
        }
        return order;
    }

    @Override
    public List<BmpRouteState> findRoutes(final RouteFilter filter) {
        final List<Object> parameters = new ArrayList<>();
        final List<String> conditions = new ArrayList<>();
        final String order = routeConditions(filter, conditions, parameters);
        parameters.add(filter.limit);
        parameters.add(filter.offset);
        return this.query("SELECT t.updated, t.labels," + ROUTE_COLUMNS + " FROM bmp_routes t" + ROUTE_JOINS
                        + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions))
                        + " ORDER BY " + order + " LIMIT ? OFFSET ?",
                parameters, resultSet -> route(resultSet, false));
    }

    // A field as an address, or null: fields also hold identifiers that only look like one. An
    // IPv6 address is written in its short form here, which opennms_safe_inet() does not take.
    private static final String FIELD_ADDRESS = "(SELECT CASE"
            + " WHEN v ~ '^(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])(\\.(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])){3}$' THEN v::inet"
            // All eight groups, or fewer around a single ::, which a MAC address is neither of
            + " WHEN v ~ '^[0-9a-fA-F]{1,4}(:[0-9a-fA-F]{1,4}){7}$' THEN v::inet"
            + " WHEN v ~ '^([0-9a-fA-F]{1,4}(:[0-9a-fA-F]{1,4}){0,5})?::([0-9a-fA-F]{1,4}(:[0-9a-fA-F]{1,4}){0,5})?$'"
            + "   AND length(v) - length(replace(v, ':', '')) <= 7 THEN v::inet END"
            + " FROM (SELECT t.data ->> f.field AS v) field)";

    @Override
    public List<BmpNlriState> findNlri(final NlriFilter filter) {
        final List<Object> parameters = new ArrayList<>();
        final List<String> conditions = new ArrayList<>();
        if (filter.family != null) {
            conditions.add("t.family = ?");
            parameters.add(filter.family);
        }
        if (filter.peerId != null) {
            conditions.add("t.peer_id = ?");
            parameters.add(filter.peerId);
        }
        if (filter.routerId != null) {
            conditions.add("p.router_id = ?");
            parameters.add(filter.routerId);
        }
        if (filter.nodeId != null) {
            conditions.add("r.node_id = ?");
            parameters.add(filter.nodeId);
        }
        if (filter.rib != null) {
            conditions.add("t.rib = ?");
            parameters.add(filter.rib);
        }
        for (final Map.Entry<String, String> match : filter.match.entrySet()) {
            // A field holds a number or a string, and the filter does not know which
            final String text = json(Collections.singletonMap(match.getKey(), match.getValue()));
            Object number = null;
            try {
                number = Long.valueOf(match.getValue());
            } catch (final NumberFormatException e) {
                // Compared as a string only
            }
            if (number != null) {
                conditions.add("(t.data @> ?::jsonb OR t.data @> ?::jsonb)");
                parameters.add(text);
                parameters.add(json(Collections.singletonMap(match.getKey(), number)));
            } else {
                conditions.add("t.data @> ?::jsonb");
                parameters.add(text);
            }
        }
        // The node an entry is about has one of its addresses as an interface, at the location of the router
        String entryNode = "";
        final List<Object> joinParameters = new ArrayList<>();
        if (!filter.nodeAddressFields.isEmpty()) {
            entryNode = " LEFT JOIN LATERAL (SELECT x.nodeid, x.nodelabel FROM unnest(?::text[]) WITH ORDINALITY AS f(field, position)"
                    + " JOIN ipinterface ip ON opennms_safe_inet(ip.ipaddr) = " + FIELD_ADDRESS
                    + " JOIN node x ON x.nodeid = ip.nodeid AND x.location = r.location"
                    + " ORDER BY f.position, x.nodeid LIMIT 1) en ON true";
            joinParameters.add(filter.nodeAddressFields.toArray(new String[0]));
        }
        joinParameters.addAll(parameters);
        parameters.clear();
        parameters.addAll(joinParameters);
        parameters.add(filter.limit);
        parameters.add(filter.offset);

        final boolean withEntryNode = !entryNode.isEmpty();
        return this.query("SELECT t.peer_id, t.rib, t.family, t.path_id, t.updated,"
                        + (withEntryNode ? " en.nodeid AS entry_node_id, en.nodelabel AS entry_node_label," : " NULL::integer AS entry_node_id, NULL::text AS entry_node_label,")
                        + " host(p.address) AS peer_address, p.peer_type, p.asn AS peer_asn, p.router_id, COALESCE(r.name, host(r.source_address)) AS router_name, r.node_id,"
                        + " a.origin, a.as_path, host(a.next_hop) AS next_hop, a.med, a.local_pref, a.communities, a.ext_communities,"
                        + " a.large_communities, a.cluster_list, host(a.originator_id) AS originator_id,"
                        + " ARRAY(SELECT e.key FROM jsonb_each(t.data) e ORDER BY e.key) AS data_keys,"
                        + " ARRAY(SELECT e.value #>> '{}' FROM jsonb_each(t.data) e ORDER BY e.key) AS data_values,"
                        + " ARRAY(SELECT jsonb_typeof(e.value) FROM jsonb_each(t.data) e ORDER BY e.key) AS data_types"
                        + " FROM bmp_nlri t" + ROUTE_JOINS + entryNode
                        + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions))
                        + " ORDER BY t.family, t.peer_id, t.rib, t.key, t.path_id LIMIT ? OFFSET ?",
                parameters, JdbcBmpRibStore::nlri);
    }

    private static BmpNlriState nlri(final ResultSet resultSet) throws SQLException {
        final BmpNlriState nlri = new BmpNlriState();
        nlri.peerId = resultSet.getLong("peer_id");
        nlri.peerAddress = resultSet.getInt("peer_type") == 3 ? null : resultSet.getString("peer_address");
        nlri.peerAsn = bigint(resultSet, "peer_asn");
        nlri.routerId = resultSet.getLong("router_id");
        nlri.routerName = resultSet.getString("router_name");
        nlri.nodeId = integer(resultSet, "node_id");
        final int rib = resultSet.getInt("rib");
        nlri.rib = rib >= 0 && rib < RIB_NAMES.length ? RIB_NAMES[rib] : Integer.toString(rib);
        nlri.family = resultSet.getString("family");
        nlri.pathId = resultSet.getLong("path_id");
        nlri.updated = millis(resultSet, "updated");
        nlri.origin = resultSet.getString("origin");
        nlri.asPath = resultSet.getString("as_path");
        nlri.nextHop = resultSet.getString("next_hop");
        nlri.med = bigint(resultSet, "med");
        nlri.localPref = bigint(resultSet, "local_pref");
        nlri.communities = resultSet.getString("communities");
        nlri.extCommunities = resultSet.getString("ext_communities");
        nlri.largeCommunities = resultSet.getString("large_communities");
        nlri.clusterList = resultSet.getString("cluster_list");
        nlri.originatorId = resultSet.getString("originator_id");
        nlri.entryNodeId = integer(resultSet, "entry_node_id");
        nlri.entryNodeLabel = resultSet.getString("entry_node_label");

        final String[] keys = (String[]) resultSet.getArray("data_keys").getArray();
        final String[] values = (String[]) resultSet.getArray("data_values").getArray();
        final String[] types = (String[]) resultSet.getArray("data_types").getArray();
        nlri.data = new LinkedHashMap<>();
        for (int i = 0; i < keys.length; i++) {
            Object value = values[i];
            if ("number".equals(types[i])) {
                try {
                    value = Long.valueOf(values[i]);
                } catch (final NumberFormatException e) {
                    value = Double.valueOf(values[i]);
                }
            } else if ("boolean".equals(types[i])) {
                value = Boolean.valueOf(values[i]);
            }
            nlri.data.put(keys[i], value);
        }
        return nlri;
    }

    @Override
    public Map<String, Long> countNlri() {
        final Map<String, Long> counts = new TreeMap<>();
        this.query("SELECT family, count(*) AS entries FROM bmp_nlri GROUP BY family", Collections.emptyList(),
                resultSet -> counts.put(resultSet.getString("family"), resultSet.getLong("entries")));
        return counts;
    }

    @Override
    public List<BmpRouteState> findRouteHistory(final RouteFilter filter) {
        final List<Object> parameters = new ArrayList<>();
        final List<String> conditions = new ArrayList<>();
        routeConditions(filter, conditions, parameters);
        if (filter.from != null) {
            conditions.add("t.changed >= ?");
            parameters.add(new Timestamp(filter.from));
        }
        if (filter.to != null) {
            conditions.add("t.changed <= ?");
            parameters.add(new Timestamp(filter.to));
        }
        parameters.add(filter.limit);
        parameters.add(filter.offset);
        return this.query("SELECT t.changed, t.withdrawn," + ROUTE_COLUMNS + " FROM bmp_route_history t" + ROUTE_JOINS
                        + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions))
                        + " ORDER BY t.changed DESC LIMIT ? OFFSET ?",
                parameters, resultSet -> route(resultSet, true));
    }

    @Override
    public List<BmpChurn> findChurn(final ChurnBy by, final long sinceMillis, final int limit) {
        final String key;
        final String label;
        switch (by) {
            case ORIGIN_AS:
                key = "h.origin_as::text";
                label = "(SELECT i.as_name FROM bmp_asn_info i WHERE i.asn = c.key::bigint LIMIT 1)";
                break;
            case PEER:
                key = "h.peer_id::text";
                label = "(SELECT COALESCE(r.name, host(r.source_address)) || ' / ' || CASE WHEN p.peer_type = 3 THEN 'Loc-RIB' ELSE host(p.address) END"
                        + " FROM bmp_peers p JOIN bmp_routers r ON r.id = p.router_id WHERE p.id = c.key::bigint)";
                break;
            default:
                key = "h.prefix::text";
                label = "NULL";
                break;
        }
        final List<Object> parameters = new ArrayList<>();
        parameters.add(new Timestamp(sinceMillis));
        parameters.add(limit);
        return this.query("SELECT c.key, " + label + " AS label, c.changes, c.withdrawals FROM ("
                        + "SELECT " + key + " AS key, count(*) AS changes, count(*) FILTER (WHERE h.withdrawn) AS withdrawals"
                        + " FROM bmp_route_history h WHERE h.changed >= ? AND " + key + " IS NOT NULL GROUP BY 1 ORDER BY 2 DESC LIMIT ?) c ORDER BY c.changes DESC",
                parameters, resultSet -> {
                    final BmpChurn churn = new BmpChurn();
                    churn.key = resultSet.getString("key");
                    churn.label = resultSet.getString("label");
                    churn.changes = resultSet.getLong("changes");
                    churn.withdrawals = resultSet.getLong("withdrawals");
                    return churn;
                });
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
