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

import static org.opennms.netmgt.telemetry.protocols.bmp.adapter.BmpAdapterTools.address;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterKey;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;
import org.opennms.netmgt.telemetry.protocols.collection.AbstractAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.codahale.metrics.Meter;
import com.codahale.metrics.MetricRegistry;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import com.google.protobuf.InvalidProtocolBufferException;

/**
 * Keeps the routers, peers and routes reported over BMP in the database.
 */
public class BmpPersistingAdapter extends AbstractAdapter {
    private static final Logger LOG = LoggerFactory.getLogger(BmpPersistingAdapter.class);

    private static final Duration UNUSED_ATTRIBUTES_AGE = Duration.ofDays(1);

    private final BmpRibStore store;
    private final BmpRouterResolver routerResolver;

    private boolean routeHistory = false;
    private int routeHistoryRetentionDays = 7;
    private String metaDataNodeLookup;

    // How often the node of a router is looked up again: a router may be provisioned after it connected
    private static final long RESOLVE_INTERVAL_MS = 30_000;

    private static final class Identity {
        private final String systemId;
        private final InetAddress bgpId;
        private final Integer nodeId;
        private final long resolvedAt;

        private Identity(final String systemId, final InetAddress bgpId, final Integer nodeId, final long resolvedAt) {
            this.systemId = systemId;
            this.bgpId = bgpId;
            this.nodeId = nodeId;
            this.resolvedAt = resolvedAt;
        }
    }

    // What was last stored about a router, to store it again only when it changes
    private final Map<BmpRouterKey, Identity> identities = new ConcurrentHashMap<>();

    // The messages of a log are collected and applied together
    private final ThreadLocal<List<BmpRibOperation>> pending = new ThreadLocal<>();

    // The session the collected messages were last said to belong to
    private final ThreadLocal<Long> pendingSession = new ThreadLocal<>();

    private final Meter logsDropped;

    private ScheduledExecutorService maintenance;

    public BmpPersistingAdapter(final AdapterDefinition adapterConfig,
                                final MetricRegistry metricRegistry,
                                final BmpRibStore store,
                                final BmpRouterResolver routerResolver) {
        super(adapterConfig, metricRegistry);
        this.store = Objects.requireNonNull(store);
        this.routerResolver = Objects.requireNonNull(routerResolver);
        this.logsDropped = metricRegistry.meter(MetricRegistry.name("adapters", adapterConfig.getFullName(), "logsDropped"));
    }

    @Override
    public void handleMessageLog(final TelemetryMessageLog messageLog) {
        this.startMaintenance();

        final List<BmpRibOperation> operations = new ArrayList<>();
        this.pending.set(operations);
        try {
            super.handleMessageLog(messageLog);
            this.store.apply(operations, this.routeHistory);
        } catch (final RuntimeException e) {
            this.logsDropped.mark();
            LOG.warn("Dropping BMP messages of {} that could not be stored, what is stored of the router is incomplete until its session starts again: {}",
                    messageLog.getSourceAddress(), e.toString());

            // What was to be stored of the router is lost, and has to be told again
            final InetAddress sourceAddress = InetAddressUtils.getInetAddress(messageLog.getSourceAddress());
            if (sourceAddress != null) {
                this.identities.remove(new BmpRouterKey(messageLog.getLocation(), sourceAddress));
            }
            throw e;
        } finally {
            this.pending.remove();
            this.pendingSession.remove();
        }
    }

    @Override
    public void handleMessage(final TelemetryMessageLogEntry messageLogEntry, final TelemetryMessageLog messageLog) {
        final Transport.Message message;
        try {
            message = Transport.Message.parseFrom(messageLogEntry.getByteArray());
        } catch (final InvalidProtocolBufferException e) {
            LOG.error("Invalid message", e);
            return;
        }

        final List<BmpRibOperation> operations = this.pending.get();
        final Instant received = Instant.ofEpochMilli(messageLogEntry.getTimestamp());

        final InetAddress sourceAddress = InetAddressUtils.getInetAddress(messageLog.getSourceAddress());
        final BmpRouterKey router = sourceAddress == null ? null : new BmpRouterKey(messageLog.getLocation(), sourceAddress);

        // Ahead of what the session has to say. Not sent by a release before 38, and not with a
        // heartbeat that is about no session.
        if (router != null && message.getSession() != 0 && !Objects.equals(this.pendingSession.get(), message.getSession())) {
            this.pendingSession.set(message.getSession());
            operations.add(new BmpRibOperation.RouterSession(received, router, message.getSession()));
        }

        if (message.hasHeartbeat()) {
            this.handleHeartbeat(message.getHeartbeat(), messageLog, received, operations);
            return;
        }

        // Stored ahead of the message, so that a router is known by its node as soon as it resolves.
        // The lookup is repeated when the BGP identifier becomes known and from time to time, not
        // for each of the millions of messages of a table.
        final InetAddress bgpId = message.hasBgpId() ? address(message.getBgpId()) : null;
        final String systemId = messageLog.getSystemId();
        final Identity known = this.identities.get(router);
        if (known == null
                || !Objects.equals(known.bgpId, bgpId)
                || !Objects.equals(known.systemId, systemId)
                || messageLogEntry.getTimestamp() - known.resolvedAt >= RESOLVE_INTERVAL_MS) {
            final Integer nodeId = this.routerResolver.resolve(messageLog.getLocation(), sourceAddress, bgpId).map(r -> r.nodeId).orElse(null);
            this.identities.put(router, new Identity(systemId, bgpId, nodeId, messageLogEntry.getTimestamp()));
            if (known == null || !Objects.equals(known.bgpId, bgpId) || !Objects.equals(known.systemId, systemId) || !Objects.equals(known.nodeId, nodeId)) {
                operations.add(new BmpRibOperation.RouterIdentified(received, router, systemId, bgpId, nodeId));
            }
        }

        BmpRibMapper.map(message, router, messageLog.getSystemId(), received, operations);

        if (message.hasTermination()) {
            this.identities.remove(router);
        }
    }

    private void handleHeartbeat(final Transport.Heartbeat heartbeat, final TelemetryMessageLog messageLog, final Instant received, final List<BmpRibOperation> operations) {
        switch (heartbeat.getMode()) {
            case STARTED:
            case STOPPED:
                // A listener that starts or stops has no sessions, and does not report those it lost
                this.store.apply(operations, this.routeHistory);
                operations.clear();
                this.store.disconnectRouters(messageLog.getSystemId(), Collections.emptySet(), null,
                        heartbeat.getMode() == Transport.Heartbeat.Mode.STARTED ? "Listener started" : "Listener stopped", this.routeHistory);
                this.identities.clear();
                break;

            case PERIODIC: {
                // Catches up on a session whose end was not reported. A session that began after
                // the list was made is not in it either, and is left alone.
                this.store.apply(operations, this.routeHistory);
                operations.clear();
                final Set<InetAddress> connected = heartbeat.getRoutersList().stream().map(BmpAdapterTools::address).collect(Collectors.toSet());
                if (this.store.disconnectRouters(messageLog.getSystemId(), connected, received, "Connection closed", this.routeHistory) > 0) {
                    this.identities.clear();
                }
                break;
            }
            case CHANGE:
                // Sent with the address of the router whose session opened or closed
                final InetAddress sourceAddress = InetAddressUtils.getInetAddress(messageLog.getSourceAddress());
                if (sourceAddress != null && heartbeat.getRoutersList().stream().map(BmpAdapterTools::address).noneMatch(sourceAddress::equals)) {
                    final BmpRouterKey router = new BmpRouterKey(messageLog.getLocation(), sourceAddress);
                    operations.add(new BmpRibOperation.RouterDisconnected(received, router, "Connection closed"));
                    this.identities.remove(router);
                }
                break;

            default:
                break;
        }
    }

    private synchronized void startMaintenance() {
        if (this.maintenance != null) {
            return;
        }
        this.maintenance = Executors.newSingleThreadScheduledExecutor(new ThreadFactoryBuilder()
                .setNameFormat("BMP-Maintenance-%d")
                .setDaemon(true)
                .build());
        // Once before anything is stored: the route history is written to the partition of its day
        this.maintain();
        this.maintenance.scheduleWithFixedDelay(this::maintain, 1, 1, TimeUnit.HOURS);
    }

    private void maintain() {
        try {
            // Also with the history switched off, for what was written while it was on
            this.store.maintainRouteHistory(Duration.ofDays(this.routeHistoryRetentionDays), this.routeHistory);
            // The route history refers to attributes for as long as it is kept
            final Duration age = this.routeHistory ? UNUSED_ATTRIBUTES_AGE.plusDays(Math.max(1, this.routeHistoryRetentionDays)) : UNUSED_ATTRIBUTES_AGE;
            final int removed = this.store.removeUnusedPathAttributes(age);
            LOG.debug("Removed {} unused path attribute sets", removed);
        } catch (final Exception e) {
            // Must not end the schedule
            LOG.warn("BMP maintenance failed", e);
        }
    }

    @Override
    public synchronized void destroy() {
        if (this.maintenance != null) {
            this.maintenance.shutdownNow();
            this.maintenance = null;
        }
        super.destroy();
    }

    public boolean isRouteHistory() {
        return this.routeHistory;
    }

    public void setRouteHistory(final boolean routeHistory) {
        this.routeHistory = routeHistory;
    }

    public int getRouteHistoryRetentionDays() {
        return this.routeHistoryRetentionDays;
    }

    public void setRouteHistoryRetentionDays(final int routeHistoryRetentionDays) {
        this.routeHistoryRetentionDays = routeHistoryRetentionDays;
    }

    public String getMetaDataNodeLookup() {
        return this.metaDataNodeLookup;
    }

    public void setMetaDataNodeLookup(final String metaDataNodeLookup) {
        this.metaDataNodeLookup = metaDataNodeLookup;
        this.routerResolver.setMetaDataNodeLookup(metaDataNodeLookup);
    }
}
