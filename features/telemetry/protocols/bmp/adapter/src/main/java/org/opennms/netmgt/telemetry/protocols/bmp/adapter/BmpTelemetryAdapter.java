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
import static org.opennms.netmgt.telemetry.protocols.bmp.adapter.BmpAdapterTools.timestamp;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Optional;
import java.util.stream.Stream;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.collection.api.AttributeType;
import org.opennms.netmgt.collection.api.CollectionAgent;
import org.opennms.netmgt.collection.api.CollectionAgentFactory;
import org.opennms.netmgt.collection.support.builder.CollectionSetBuilder;
import org.opennms.netmgt.collection.support.builder.DeferredGenericTypeResource;
import org.opennms.netmgt.collection.support.builder.NodeLevelResource;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;
import org.opennms.netmgt.telemetry.protocols.collection.AbstractCollectionAdapter;
import org.opennms.netmgt.telemetry.protocols.collection.CollectionSetWithAgent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

import com.codahale.metrics.MetricRegistry;
import com.google.protobuf.InvalidProtocolBufferException;

public class BmpTelemetryAdapter extends AbstractCollectionAdapter {
    /** Agent protocol of this adapter, published as {@code agent_protocol} on Kafka. */
    public static final String AGENT_PROTOCOL = "BMP";

    public static final String RESOURCE_TYPE = "bmp";
    public static final String GROUP = "bmp";
    // Of its own: when metrics are stored by group, a group is one file with one list of data
    // sources, and the route rates are written apart from the statistics a router reports
    public static final String RATE_GROUP = "bmp-rates";

    @Override
    public String getAgentProtocol() {
        return AGENT_PROTOCOL;
    }

    private static final Logger LOG = LoggerFactory.getLogger(BmpTelemetryAdapter.class);

    private final NodeDao nodeDao;
    private final TransactionOperations transactionOperations;

    private CollectionAgentFactory collectionAgentFactory;
    private BmpRouterResolver routerResolver;
    private String metaDataNodeLookup;

    // Route changes are reported as rates over this interval. Rates survive a restart, which a
    // counter kept in memory would not.
    private long routeChangeIntervalMs = 60_000;

    private final Map<String, RouterActivity> activity = new ConcurrentHashMap<>();

    public BmpTelemetryAdapter(final AdapterDefinition adapterConfig,
                               final MetricRegistry metricRegistry,
                               final NodeDao nodeDao,
                               final TransactionOperations transactionOperations) {
        super(adapterConfig, metricRegistry);
        this.nodeDao = nodeDao;
        this.transactionOperations = transactionOperations;
    }

    @Override
    public Stream<CollectionSetWithAgent> handleCollectionMessage(final TelemetryMessageLogEntry messageLogEntry,
                                                                  final TelemetryMessageLog messageLog) {
        LOG.trace("Parsing packet: {}", messageLogEntry);

        final Transport.Message message;
        try {
            message = Transport.Message.parseFrom(messageLogEntry.getByteArray());
        } catch (final InvalidProtocolBufferException e) {
            LOG.error("Invalid message", e);
            return Stream.empty();
        }

        final String routerKey = messageLog.getLocation() + "/" + messageLog.getSourceAddress();
        if (message.hasInitiation() || message.hasTermination()) {
            // A session starts and ends without peers: those of an earlier one have no rates any more
            this.activity.remove(routerKey);
            return Stream.empty();
        }

        final RouterActivity activity = this.activity.computeIfAbsent(routerKey, k -> new RouterActivity(messageLogEntry.getTimestamp()));

        switch (message.getPacketCase()) {
            case ROUTE_MONITORING:
                activity.count(message.getRouteMonitoring());
                break;
            case PEER_DOWN:
                activity.forget(message.getPeerDown().getPeer());
                break;
            case STATISTICS_REPORT:
                break;
            default:
                return Stream.empty();
        }

        // The rates of all peers are due together, so that a peer without any route change reports zero
        final List<PeerActivity> due = activity.takeIfDue(messageLogEntry.getTimestamp(), this.routeChangeIntervalMs);
        if (due.isEmpty() && !message.hasStatisticsReport()) {
            return Stream.empty();
        }

        // Find the node for the router who has exported the stats and build a collection agent for it
        final Optional<BmpRouterResolver.Router> router = this.routerResolver.resolve(messageLog.getLocation(),
                InetAddressUtils.getInetAddress(messageLog.getSourceAddress()),
                message.hasBgpId() ? address(message.getBgpId()) : null);
        if (!router.isPresent()) {
            return Stream.empty();
        }

        final CollectionAgent agent = this.collectionAgentFactory.createCollectionAgent(Integer.toString(router.get().nodeId), router.get().address);

        final List<CollectionSetWithAgent> collectionSets = new ArrayList<>(due.size() + 1);
        for (final PeerActivity peerActivity : due) {
            final String instance = instance(peerActivity.peer);
            final DeferredGenericTypeResource peerResource = new DeferredGenericTypeResource(new NodeLevelResource(agent.getNodeId()), RESOURCE_TYPE, instance);

            final CollectionSetBuilder builder = new CollectionSetBuilder(agent);
            builder.withTimestamp(new Date(messageLogEntry.getTimestamp()));
            this.describe(builder, peerResource, peerActivity.peer);
            builder.withIdentifiedNumericAttribute(peerResource, RATE_GROUP, "route_announce", peerActivity.announcedPerSecond, AttributeType.GAUGE, String.format("bmp_%s_route_announce", instance));
            builder.withIdentifiedNumericAttribute(peerResource, RATE_GROUP, "route_withdraw", peerActivity.withdrawnPerSecond, AttributeType.GAUGE, String.format("bmp_%s_route_withdraw", instance));
            collectionSets.add(new CollectionSetWithAgent(agent, builder.build()));
        }

        if (message.hasStatisticsReport()) {
            collectionSets.add(new CollectionSetWithAgent(agent, this.statistics(agent, message.getStatisticsReport(), messageLogEntry.getTimestamp()).build()));
        }
        return collectionSets.stream();
    }

    private void describe(final CollectionSetBuilder builder, final DeferredGenericTypeResource peerResource, final Transport.Peer peer) {
        builder.withStringAttribute(peerResource, GROUP, "address", InetAddressUtils.str(BmpAdapterCommon.peerAddress(peer)));
        builder.withStringAttribute(peerResource, GROUP, "label", label(peer));
        builder.withStringAttribute(peerResource, GROUP, "as", Integer.toUnsignedString(peer.getAs()));
        builder.withStringAttribute(peerResource, GROUP, "id", BmpAdapterTools.addressAsStr(peer.getId()));
        builder.withStringAttribute(peerResource, GROUP, "type", peer.getType().name());
        if (peer.getDistinguisher() != 0) {
            builder.withStringAttribute(peerResource, GROUP, "distinguisher", BmpAdapterCommon.distinguisher(peer.getDistinguisher()));
        }
    }

    private CollectionSetBuilder statistics(final CollectionAgent agent, final Transport.StatisticsReportPacket stats, final long received) {
        final Transport.Peer peer = stats.getPeer();

        // Build resource for the peer
        final String instance = instance(peer);
        final NodeLevelResource nodeResource = new NodeLevelResource(agent.getNodeId());
        final DeferredGenericTypeResource peerResource = new DeferredGenericTypeResource(nodeResource, RESOURCE_TYPE, instance);

        // Build the collection set for the peer
        final CollectionSetBuilder builder = new CollectionSetBuilder(agent);
        // A router that has no time for a statistics report sends zero (RFC 7854, section 4.2)
        builder.withTimestamp(peer.getTimestamp().getSeconds() > 0 ? Date.from(timestamp(peer.getTimestamp())) : new Date(received));
        this.describe(builder, peerResource, peer);

        final Metrics metrics = new Metrics(builder, peerResource, instance);

        // A router only reports the statistics it supports: anything else must stay unset instead of reading zero
        if (stats.hasRejected()) metrics.counter("rejected", stats.getRejected());
        if (stats.hasDuplicatePrefix()) metrics.counter("duplicate_prefix", stats.getDuplicatePrefix());
        if (stats.hasDuplicateWithdraw()) metrics.counter("duplicate_withdraw", stats.getDuplicateWithdraw());
        if (stats.hasInvalidUpdateDueToAsConfedLoop()) metrics.counter("inv_as_confed_loop", stats.getInvalidUpdateDueToAsConfedLoop());
        if (stats.hasInvalidUpdateDueToAsPathLoop()) metrics.counter("inv_as_path_loop", stats.getInvalidUpdateDueToAsPathLoop());
        if (stats.hasInvalidUpdateDueToClusterListLoop()) metrics.counter("inv_cl_loop", stats.getInvalidUpdateDueToClusterListLoop());
        if (stats.hasInvalidUpdateDueToOriginatorId()) metrics.counter("inv_originator_id", stats.getInvalidUpdateDueToOriginatorId());
        if (stats.hasUpdateTreatAsWithdraw()) metrics.counter("update_withdraw", stats.getUpdateTreatAsWithdraw());
        if (stats.hasPrefixTreatAsWithdraw()) metrics.counter("prefix_withdraw", stats.getPrefixTreatAsWithdraw());
        if (stats.hasDuplicateUpdate()) metrics.counter("duplicate_update", stats.getDuplicateUpdate());

        if (stats.hasAdjRibIn()) metrics.gauge("adj_rib_in", stats.getAdjRibIn());
        if (stats.hasAdjRibOut()) metrics.gauge("adj_rib_out", stats.getAdjRibOut());
        if (stats.hasLocalRib()) metrics.gauge("local_rib", stats.getLocalRib());
        if (stats.hasExportRib()) metrics.gauge("export_rib", stats.getExportRib());

        // Per address family, keyed by "afi:safi"
        metrics.gauges("adj_r_in_", stats.getPerAfiAdjRibInMap());
        metrics.gauges("adj_r_out_", stats.getPerAfiAdjRibOutMap());
        metrics.gauges("loc_r_", stats.getPerAfiLocalRibMap());
        metrics.gauges("exp_r_", stats.getPerAfiExportRibMap());

        return builder;
    }

    /**
     * The route changes a router reported per peer since they were last taken.
     */
    private static class RouterActivity {
        private final Map<String, PeerActivity> peers = new HashMap<>();
        private long since;

        private RouterActivity(final long since) {
            this.since = since;
        }

        private synchronized void count(final Transport.RouteMonitoringPacket routeMonitoring) {
            long announced = routeMonitoring.getReachablesCount();
            long withdrawn = routeMonitoring.getWithdrawsCount();
            for (final Transport.RouteMonitoringPacket.PathAttribute attribute : routeMonitoring.getAttributesList()) {
                if (attribute.hasMpReachNrli()) {
                    final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolReachableNrli reach = attribute.getMpReachNrli();
                    announced += reach.getAdvertisedCount() + reach.getVpnAdvertisedCount() + reach.getEvpnAdvertisedCount() + reach.getLinkStateAdvertisedCount();
                } else if (attribute.hasMpUnreachNrli()) {
                    final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolUnreachableNrli unreach = attribute.getMpUnreachNrli();
                    withdrawn += unreach.getWithdrawnCount() + unreach.getVpnWithdrawnCount() + unreach.getEvpnWithdrawnCount() + unreach.getLinkStateWithdrawnCount();
                }
            }
            final PeerActivity activity = this.peers.computeIfAbsent(instance(routeMonitoring.getPeer()), k -> new PeerActivity(routeMonitoring.getPeer()));
            activity.announced += announced;
            activity.withdrawn += withdrawn;
        }

        private synchronized void forget(final Transport.Peer peer) {
            this.peers.remove(instance(peer));
        }

        private synchronized List<PeerActivity> takeIfDue(final long now, final long intervalMs) {
            final long elapsed = now - this.since;
            if (elapsed < intervalMs) {
                return Collections.emptyList();
            }
            final List<PeerActivity> taken = new ArrayList<>(this.peers.size());
            for (final PeerActivity activity : this.peers.values()) {
                final PeerActivity snapshot = new PeerActivity(activity.peer);
                snapshot.announcedPerSecond = activity.announced * 1000.0 / elapsed;
                snapshot.withdrawnPerSecond = activity.withdrawn * 1000.0 / elapsed;
                taken.add(snapshot);
                activity.announced = 0;
                activity.withdrawn = 0;
            }
            this.since = now;
            return taken;
        }
    }

    private static class PeerActivity {
        private final Transport.Peer peer;
        private long announced;
        private long withdrawn;
        private double announcedPerSecond;
        private double withdrawnPerSecond;

        private PeerActivity(final Transport.Peer peer) {
            this.peer = peer;
        }
    }

    /**
     * The resource instance of a peer. A router may hold sessions to one address in several VRFs, and
     * reports its own table as a peer without an address.
     */
    static String instance(final Transport.Peer peer) {
        if (peer.getType() == Transport.Peer.Type.LOC_RIB_INSTANCE) {
            return peer.getDistinguisher() == 0
                    ? "loc-rib"
                    : "loc-rib_" + BmpAdapterCommon.distinguisher(peer.getDistinguisher()).replace(':', '_');
        }
        final String peerAddress = InetAddressUtils.str(address(peer.getAddress()));
        return peer.getDistinguisher() == 0
                ? peerAddress
                : peerAddress + "_" + BmpAdapterCommon.distinguisher(peer.getDistinguisher()).replace(':', '_');
    }

    /**
     * What a peer is called where it is shown: its address, with the VRF if it is in one, or the
     * name of the router's own table.
     */
    static String label(final Transport.Peer peer) {
        final String distinguisher = peer.getDistinguisher() == 0 ? "" : " (" + BmpAdapterCommon.distinguisher(peer.getDistinguisher()) + ")";
        if (peer.getType() == Transport.Peer.Type.LOC_RIB_INSTANCE) {
            return "Loc-RIB" + distinguisher;
        }
        return "Peer " + InetAddressUtils.str(address(peer.getAddress())) + distinguisher;
    }

    private static class Metrics {
        private final CollectionSetBuilder builder;
        private final DeferredGenericTypeResource resource;
        private final String instance;

        private Metrics(final CollectionSetBuilder builder, final DeferredGenericTypeResource resource, final String instance) {
            this.builder = builder;
            this.resource = resource;
            this.instance = instance;
        }

        private void counter(final String name, final Transport.StatisticsReportPacket.Counter counter) {
            this.builder.withIdentifiedNumericAttribute(this.resource, GROUP, name, Integer.toUnsignedLong(counter.getCount()), AttributeType.COUNTER, this.identifier(name));
        }

        private void gauge(final String name, final Transport.StatisticsReportPacket.Gauge gauge) {
            this.builder.withIdentifiedNumericAttribute(this.resource, GROUP, name, gauge.getValue(), AttributeType.GAUGE, this.identifier(name));
        }

        private void gauges(final String prefix, final Map<String, Transport.StatisticsReportPacket.Gauge> gauges) {
            gauges.forEach((family, gauge) -> this.gauge(prefix + family.replace(':', '_'), gauge));
        }

        private String identifier(final String name) {
            return String.format("bmp_%s_%s", this.instance, name);
        }
    }

    public void setCollectionAgentFactory(final CollectionAgentFactory collectionAgentFactory) {
        this.collectionAgentFactory = collectionAgentFactory;
    }

    public void setInterfaceToNodeCache(final InterfaceToNodeCache interfaceToNodeCache) {
        this.routerResolver = new BmpRouterResolver(interfaceToNodeCache, this.nodeDao, this.transactionOperations);
        this.routerResolver.setMetaDataNodeLookup(this.metaDataNodeLookup);
    }

    public long getRouteChangeIntervalMs() {
        return this.routeChangeIntervalMs;
    }

    public void setRouteChangeIntervalMs(final long routeChangeIntervalMs) {
        this.routeChangeIntervalMs = routeChangeIntervalMs;
    }

    public String getMetaDataNodeLookup() {
        return metaDataNodeLookup;
    }

    public void setMetaDataNodeLookup(String metaDataNodeLookup) {
        this.metaDataNodeLookup = metaDataNodeLookup;
        if (this.routerResolver != null) {
            this.routerResolver.setMetaDataNodeLookup(metaDataNodeLookup);
        }
    }
}
