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
package org.opennms.netmgt.telemetry.protocols.bmp.parser;

import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.slice;
import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.uint16;
import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.uint8;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.opennms.core.ipc.sink.api.AsyncDispatcher;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dnsresolver.api.DnsResolver;
import org.opennms.netmgt.telemetry.api.receiver.TelemetryMessage;
import org.opennms.netmgt.telemetry.listeners.TcpParser;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.Capability;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.OpenPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.UpdatePacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Aggregator;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.AsPath;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.AsPathLimit;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.AtomicAggregate;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.AttrSet;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Attribute;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.ClusterList;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Community;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Connector;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.ExtendedCommunities;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.ExtendedV6Communities;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.EvpnRoute;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.LargeCommunities;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.LinkState;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.LinkStateNlri;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.LocalPref;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.MultiExistDisc;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.MultiprotocolReachableNlri;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.MultiprotocolUnreachableNlri;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.NextHop;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Origin;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.OriginatorId;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.Header;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.InformationElement;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.Packet;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerAccessor;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerHeader;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerInfo;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.InitiationPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.PeerDownPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.PeerUpPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.RouteMirroringPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.RouteMonitoringPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.StatisticsReportPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.TerminationPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.UnknownPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.LocalBgpNotification;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.LocalNoNotification;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.LocalSystemClosed;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.PeerDeconfigured;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.Reason;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.RemoteBgpNotification;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.RemoteNoNotification;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.Unknown;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.AdjRibIn;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.AdjRibOut;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.DuplicatePrefix;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.DuplicateUpdate;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.DuplicateWithdraw;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.ExportRib;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.InvalidUpdateDueToAsConfedLoop;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.InvalidUpdateDueToAsPathLoop;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.InvalidUpdateDueToClusterListLoop;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.InvalidUpdateDueToOriginatorId;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.LocalRib;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.Metric;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.PerAfiAdjRibIn;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.PerAfiAdjRibOut;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.PerAfiExportRib;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.PerAfiLocalRib;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.PrefixTreatAsWithdraw;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.Rejected;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.UpdateTreatAsWithdraw;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.state.ParserState;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.codahale.metrics.Meter;
import com.codahale.metrics.MetricRegistry;
import com.google.common.collect.Iterables;
import com.google.common.collect.ConcurrentHashMultiset;
import com.google.common.collect.Multiset;
import com.google.protobuf.ByteString;
import com.google.protobuf.Empty;
import com.swrve.ratelimitedlogger.RateLimitedLog;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.util.concurrent.GlobalEventExecutor;

public class BmpParser implements TcpParser {
    public static final Logger LOG = LoggerFactory.getLogger(BmpParser.class);

    // How many messages of a session may wait for the one before them to be dispatched
    private static final int MAX_WAITING_MESSAGES = 1000;

    public static final RateLimitedLog RATE_LIMITED_LOG = RateLimitedLog
            .withRateLimit(LOG)
            .maxRate(5).every(Duration.ofSeconds(30))
            .build();

    public final static long HEARTBEAT_INTERVAL = 4 * 60 * 60 * 1000;

    // Far above any valid message, and low enough to notice a lost framing quickly
    private static final int MAX_MESSAGE_LENGTH = 1024 * 1024;

    private final String name;

    private final AsyncDispatcher<TelemetryMessage> dispatcher;

    private final Meter recordsDispatched;

    private final Meter invalidMessages;

    private ScheduledFuture<?> heartbeatFuture;

    // Counted, as several sessions may arrive from one address
    private final Multiset<InetAddress> connections = ConcurrentHashMultiset.create();

    private final AtomicLong lastSession = new AtomicLong();

    private final DnsResolver dnsResolver;
    private boolean dnsLookupsEnabled = true;

    private final Bulkhead bulkhead;

    public BmpParser(final String name,
                     final AsyncDispatcher<TelemetryMessage> dispatcher,
                     final DnsResolver dnsResolver,
                     final Bulkhead bulkhead,
                     final MetricRegistry metricRegistry) {
        this.name = Objects.requireNonNull(name);
        this.dispatcher = Objects.requireNonNull(dispatcher);
        this.dnsResolver = Objects.requireNonNull(dnsResolver);
        this.bulkhead = Objects.requireNonNull(bulkhead);

        this.recordsDispatched = metricRegistry.meter(MetricRegistry.name("parsers", name, "recordsDispatched"));
        this.invalidMessages = metricRegistry.meter(MetricRegistry.name("parsers", name, "invalidMessages"));
    }

    @Override
    public String getName() {
        return this.name;
    }

    @Override
    public String getDescription() {
        return "BMP";
    }

    @Override
    public void start(final ScheduledExecutorService executorService) {
        this.sendHeartbeat(HeartbeatMode.STARTED, InetSocketAddress.createUnresolved("0.0.0.0", 0));
        this.heartbeatFuture = executorService.scheduleAtFixedRate(() -> this.sendHeartbeat(HeartbeatMode.PERIODIC, InetSocketAddress.createUnresolved("0.0.0.0", 0)),
                HEARTBEAT_INTERVAL,
                HEARTBEAT_INTERVAL,
                TimeUnit.MILLISECONDS);
    }

    @Override
    public void stop() {
        this.heartbeatFuture.cancel(false);
        this.sendHeartbeat(HeartbeatMode.STOPPED, InetSocketAddress.createUnresolved("0.0.0.0", 0));
    }

    @Override
    public Handler accept(final InetSocketAddress remoteAddress,
                          final InetSocketAddress localAddress) {
        return new Handler() {
            // Later sessions have the higher number, also when the clock stood still or stepped back
            private final long session = BmpParser.this.lastSession.updateAndGet(last -> Math.max(last + 1, System.currentTimeMillis()));

            private InetAddress bgpId;
            private boolean bgpIdFromInitiation;
            private boolean active;

            private final Map<String, PeerInfo> peerInfoMap = new HashMap<>();

            // Completes once the previous message was handed to the dispatcher, which keeps the
            // messages of a session in order although enrichment is asynchronous
            private CompletableFuture<?> tail = CompletableFuture.completedFuture(null);

            private final PeerAccessor peerAccessor = peerHeader -> peerHeader == null
                    ? Optional.empty()
                    : Optional.ofNullable(peerInfoMap.get(peerKey(peerHeader)));

            @Override
            public Optional<CompletableFuture<?>> parse(final ByteBuf buffer) throws Exception {
                buffer.markReaderIndex();

                final Header header;
                if (buffer.isReadable(Header.SIZE)) {
                    header = new Header(slice(buffer, Header.SIZE));
                } else {
                    buffer.resetReaderIndex();
                    return Optional.empty();
                }

                if (header.length < Header.SIZE || header.length > MAX_MESSAGE_LENGTH) {
                    throw new InvalidPacketException(buffer, "Invalid message length: %d", header.length);
                }

                final ByteBuf payload;
                if (buffer.isReadable(header.payloadLength())) {
                    payload = slice(buffer, header.payloadLength());
                } else {
                    buffer.resetReaderIndex();
                    return Optional.empty();
                }

                // Build the message from the received packet
                final Packet packet;
                final Transport.Message.Builder message = Transport.Message.newBuilder()
                        .setVersion(header.version)
                        .setSession(this.session);
                try {
                    packet = header.parsePayload(payload, this.peerAccessor);
                    LOG.trace("Got packet: {}", packet);

                    packet.accept(new Serializer(message));
                } catch (final InvalidPacketException | IndexOutOfBoundsException e) {
                    BmpParser.this.invalidMessages.mark();
                    this.failOnPeerState(header, buffer, e);

                    // The message is framed by its header, so the session survives a message that can not be decoded
                    RATE_LIMITED_LOG.warn("Skipping {} message from {} that can not be decoded: {}", header.type, remoteAddress, e.getMessage());
                    LOG.debug("Undecodable message", e);
                    return Optional.empty();
                } catch (final RuntimeException e) {
                    // Not a malformed message but a defect, which the stack trace is needed for
                    BmpParser.this.invalidMessages.mark();
                    this.failOnPeerState(header, buffer, e);

                    LOG.error("Skipping {} message from {} that failed to be handled", header.type, remoteAddress, e);
                    return Optional.empty();
                }

                this.updateState(packet);

                if (message.getPacketCase() == Transport.Message.PacketCase.PACKET_NOT_SET) {
                    // Nothing to forward, i.e. route mirroring and unknown message types
                    return Optional.empty();
                }

                if (bgpId != null) {
                    message.setBgpId(BmpParser.address(bgpId));
                }

                // Enrich the message with resolved hostnames
                CompletableFuture<Transport.Message.Builder> enriched = CompletableFuture.completedFuture(message);
                if (BmpParser.this.dnsLookupsEnabled) {
                    // Limit number of outstanding requests with a bulk-head and put backpressure on the socket
                    try {
                        bulkhead.acquirePermission();

                        // We got permission, let's issue the async lookups
                        enriched = enriched.thenCompose(BmpParser.this.resolvePeer(packet))
                                .thenCompose(BmpParser.this.resolveSysName(packet, remoteAddress.getAddress()));

                        // Release permission when these complete, successfully or not
                        enriched.whenComplete((v,e) -> bulkhead.releasePermission());
                    } catch (BulkheadFullException bfe) {
                        RATE_LIMITED_LOG.warn("Skipping enrichment. Too many requests already in flight (bulk-head is full).");
                    }
                }

                // A failed lookup must not cost the message
                final CompletableFuture<Transport.Message.Builder> ready = enriched.exceptionally(e -> message);

                // Dispatch the final message, after the one before it
                final CompletableFuture<CompletableFuture<AsyncDispatcher.DispatchStatus>> sent = this.tail
                        .handle((v, e) -> null)
                        .thenCompose(v -> ready)
                        .thenApply(msg -> {
                            final ByteBuffer bytes = ByteBuffer.wrap(msg.build().toByteArray());
                            BmpParser.this.recordsDispatched.mark();
                            return BmpParser.this.dispatcher.send(new TelemetryMessage(remoteAddress, bytes));
                        });
                this.tail = sent;

                // Messages waiting for one before them are not held back by the dispatcher. Reading
                // on would pile them up without bound, so the session waits for them here instead.
                if (this.waiting.incrementAndGet() > MAX_WAITING_MESSAGES) {
                    try {
                        sent.get(60, TimeUnit.SECONDS);
                    } catch (final InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (final ExecutionException | TimeoutException e) {
                        // Whatever became of the message, reading goes on
                    }
                }
                sent.whenComplete((v, e) -> this.waiting.decrementAndGet());

                return Optional.of(sent.thenCompose(Function.identity()));
            }

            private final AtomicInteger waiting = new AtomicInteger();

            // Without a Peer Up the ADD-PATH state of the peer is unknown and its routes decode wrong,
            // without a Peer Down its routes stay. Closing the session makes the router send its state again.
            private void failOnPeerState(final Header header, final ByteBuf buffer, final Exception cause) throws InvalidPacketException {
                if (header.type == Header.Type.PEER_UP_NOTIFICATION || header.type == Header.Type.PEER_DOWN_NOTIFICATION) {
                    throw new InvalidPacketException(buffer, String.format("Closing session after %s message that can not be decoded: %s", header.type, cause.getMessage()), cause);
                }
            }

            private void updateState(final Packet packet) {
                packet.accept(new Packet.Visitor.Adapter() {
                    @Override
                    public void visit(final InitiationPacket packet) {
                        packet.information.first(InformationElement.Type.BGP_ID)
                                .map(InetAddressUtils::addr)
                                .ifPresent(id -> {
                                    bgpId = id;
                                    bgpIdFromInitiation = true;
                                });
                    }

                    @Override
                    public void visit(final PeerUpPacket packet) {
                        final PeerInfo peerInfo = new PeerInfo();
                        packet.sendOpenMessage.ifPresent(open -> addPathCapabilities(open, peerInfo, true));
                        packet.recvOpenMessage.ifPresent(open -> addPathCapabilities(open, peerInfo, false));
                        peerInfoMap.put(peerKey(packet.peerHeader), peerInfo);

                        // Routers do not announce their BGP identifier on initiation, but the OPEN message
                        // they sent to a peer carries it
                        // Not that of a VRF, which has an identifier of its own
                        final boolean global = packet.peerHeader.type == PeerHeader.Type.GLOBAL_INSTANCE || packet.peerHeader.type == PeerHeader.Type.LOC_RIB_INSTANCE;
                        if (global && !bgpIdFromInitiation && bgpId == null) {
                            packet.sendOpenMessage.ifPresent(open -> bgpId = open.id);
                        }
                    }

                    @Override
                    public void visit(final PeerDownPacket packet) {
                        peerInfoMap.remove(peerKey(packet.peerHeader));
                    }
                });
            }

            @Override
            public void active() {
                if (!this.active) {
                    this.active = true;
                    BmpParser.this.connections.add(remoteAddress.getAddress());
                    BmpParser.this.sendHeartbeat(HeartbeatMode.CHANGE, remoteAddress, this.session);
                }
            }

            @Override
            public void inactive() {
                if (this.active) {
                    this.active = false;
                    BmpParser.this.connections.remove(remoteAddress.getAddress());
                    BmpParser.this.sendHeartbeat(HeartbeatMode.CHANGE, remoteAddress, this.session);
                }
            }
        };
    }

    private static String peerKey(final PeerHeader peerHeader) {
        return peerHeader.type + "/" + peerHeader.distinguisher + "/" + InetAddressUtils.str(peerHeader.address) + "/" + InetAddressUtils.str(peerHeader.id);
    }

    private static void addPathCapabilities(final OpenPacket open, final PeerInfo peerInfo, final boolean sentOpen) {
        for (final Capability capability : open.capabilities) {
            if (capability.getCode() != Capability.ADD_PATH) {
                continue;
            }
            // One entry per address family
            final ByteBuf value = Unpooled.wrappedBuffer(capability.getBytes());
            while (value.isReadable(4)) {
                peerInfo.addPathCapability(uint16(value), uint8(value), uint8(value), sentOpen);
            }
        }
    }

    @Override
    public Object dumpInternalState() {
        return ParserState.builder()
                .withConnections(this.connections.elementSet())
                .build();
    }

    private Function<Transport.Message.Builder, CompletableFuture<Transport.Message.Builder>> resolvePeer(final Packet packet) {
        return message -> packet.map(new Packet.Mapper.Adapter<CompletableFuture<Transport.Message.Builder>>(CompletableFuture.completedFuture(message)) {

            private CompletableFuture<Transport.Message.Builder> resolvePeer(final PeerHeader peerHeader,
                                                                             final Transport.Peer.Builder builder) {
                if (peerHeader.address == null) {
                    // The Loc-RIB instance has no peer address
                    return CompletableFuture.completedFuture(message);
                }
                return BmpParser.this.dnsResolver.reverseLookup(peerHeader.address)
                        .thenApply(hostname -> {
                            hostname.ifPresent(builder::setHostname);
                            return message;
                        });
            }

            @Override
            public CompletableFuture<Transport.Message.Builder> map(final PeerUpPacket packet) {
                return resolvePeer(packet.peerHeader, message.getPeerUpBuilder().getPeerBuilder());
            }

            @Override
            public CompletableFuture<Transport.Message.Builder> map(final PeerDownPacket packet) {
                return resolvePeer(packet.peerHeader, message.getPeerDownBuilder().getPeerBuilder());
            }

            @Override
            public CompletableFuture<Transport.Message.Builder> map(final StatisticsReportPacket packet) {
                return resolvePeer(packet.peerHeader, message.getStatisticsReportBuilder().getPeerBuilder());
            }

            @Override
            public CompletableFuture<Transport.Message.Builder> map(final RouteMonitoringPacket packet) {
                return resolvePeer(packet.peerHeader, message.getRouteMonitoringBuilder().getPeerBuilder());
            }
        });
    }

    private Function<Transport.Message.Builder, CompletableFuture<Transport.Message.Builder>> resolveSysName(final Packet packet, final InetAddress sourceAddress) {
        return message -> packet.map(new Packet.Mapper.Adapter<CompletableFuture<Transport.Message.Builder>>(CompletableFuture.completedFuture(message)) {

            @Override
            public CompletableFuture<Transport.Message.Builder> map(final InitiationPacket packet) {
                return BmpParser.this.dnsResolver.reverseLookup(sourceAddress)
                        .thenApply(hostname -> {
                            hostname.ifPresent(message.getInitiationBuilder()::setHostname);
                            return message;
                        });
            }
        });
    }

    private enum HeartbeatMode {
        STARTED,
        CHANGE,
        PERIODIC,
        STOPPED;

        public <R> R map(final Function<HeartbeatMode, R> mapper) {
            return mapper.apply(this);
        }
    }

    private void sendHeartbeat(final HeartbeatMode mode, InetSocketAddress remoteAddress) {
        this.sendHeartbeat(mode, remoteAddress, 0);
    }

    /**
     * @param session the session that opened or closed, 0 for a heartbeat that is not about one
     */
    private void sendHeartbeat(final HeartbeatMode mode, InetSocketAddress remoteAddress, final long session) {
        final Transport.Message.Builder message = Transport.Message.newBuilder()
                .setSession(session);

        message.getHeartbeatBuilder()
                .setMode(mode.map(m -> {
                    switch (m) {
                        case STARTED:
                            return Transport.Heartbeat.Mode.STARTED;
                        case STOPPED:
                            return Transport.Heartbeat.Mode.STOPPED;
                        case PERIODIC:
                            return Transport.Heartbeat.Mode.PERIODIC;
                        case CHANGE:
                            return Transport.Heartbeat.Mode.CHANGE;
                        default:
                            throw new IllegalStateException();
                    }
                }))
                .addAllRouters(Iterables.transform(this.connections.elementSet(), BmpParser::address));

        this.dispatcher.send(new TelemetryMessage(remoteAddress, ByteBuffer.wrap(message.build().toByteArray())));
        BmpParser.this.recordsDispatched.mark();
    }

    public boolean isDnsLookupsEnabled() {
        return this.dnsLookupsEnabled;
    }

    public void setDnsLookupsEnabled(final boolean dnsLookupsEnabled) {
        this.dnsLookupsEnabled = dnsLookupsEnabled;
    }

    private static class Serializer implements Packet.Visitor {
        private final Transport.Message.Builder message;

        private Serializer(final Transport.Message.Builder message) {
            this.message = Objects.requireNonNull(message);
        }

        private static Transport.Peer peer(final PeerHeader peerHeader) {
            final Transport.Peer.Builder peer = Transport.Peer.newBuilder();

            peer.setType(peerHeader.type.map(v -> {
                switch (v) {
                    case GLOBAL_INSTANCE:
                        return Transport.Peer.Type.GLOBAL_INSTANCE;
                    case RD_INSTANCE:
                        return Transport.Peer.Type.RD_INSTANCE;
                    case LOCAL_INSTANCE:
                        return Transport.Peer.Type.LOCAL_INSTANCE;
                    case LOC_RIB_INSTANCE:
                        return Transport.Peer.Type.LOC_RIB_INSTANCE;
                    default:
                        throw new IllegalStateException();
                }
            }));

            if (peerHeader.type == PeerHeader.Type.LOC_RIB_INSTANCE) {
                peer.getLocRibFlagsBuilder()
                        .setFiltered(peerHeader.locRibFlags.filtered);
            } else {
                peer.getPeerFlagsBuilder()
                        .setIpVersion(peerHeader.flags.addressVersion == PeerFlags.AddressVersion.IP_V6
                                ? Transport.Peer.PeerFlags.IpVersion.IP_V6
                                : Transport.Peer.PeerFlags.IpVersion.IP_V4)
                        .setPolicy(peerHeader.flags.policy == PeerFlags.Policy.POST_POLICY
                                ? Transport.Peer.PeerFlags.Policy.POST_POLICY
                                : Transport.Peer.PeerFlags.Policy.PRE_POLICY)
                        .setLegacyAsPath(peerHeader.flags.legacyASPath)
                        .setAdjRibOut(peerHeader.flags.adjOut);
            }

            peer.setDistinguisher(peerHeader.distinguisher.longValue());
            if (peerHeader.address != null) {
                peer.setAddress(address(peerHeader.address));
            }
            peer.setAs((int) peerHeader.as);
            peer.setId(address(peerHeader.id));

            peer.getTimestampBuilder()
                    .setSeconds(peerHeader.timestamp.getEpochSecond())
                    .setNanos(peerHeader.timestamp.getNano());

            return peer.build();
        }

        private static Transport.RouteMonitoringPacket.Route route(final UpdatePacket.Prefix prefix) {
            return Transport.RouteMonitoringPacket.Route.newBuilder()
                    .setPrefix(address(prefix.prefix))
                    .setLength(prefix.length)
                    .setPathId(prefix.pathId)
                    .setLabels(prefix.labels != null ? prefix.labels : "")
                    .setDistinguisher(prefix.distinguisher)
                    .build();
        }

        private static Transport.RouteMonitoringPacket.EvpnRoute evpn(final EvpnRoute route) {
            final Transport.RouteMonitoringPacket.EvpnRoute.Builder builder = Transport.RouteMonitoringPacket.EvpnRoute.newBuilder()
                    .setRouteType(route.type)
                    .setPathId(route.pathId)
                    .setDistinguisher(route.distinguisher)
                    .setLength(route.length)
                    .addAllLabels(route.labels)
                    .setKey(ByteString.copyFrom(route.key));
            if (route.esi != null) {
                builder.setEsi(ByteString.copyFrom(route.esi));
            }
            if (route.ethernetTag != null) {
                builder.setEthernetTag(route.ethernetTag.intValue());
            }
            if (route.mac != null) {
                builder.setMac(ByteString.copyFrom(route.mac));
            }
            if (route.address != null) {
                builder.setAddress(address(route.address));
            }
            if (route.gateway != null) {
                builder.setGateway(address(route.gateway));
            }
            return builder.build();
        }

        private static Transport.RouteMonitoringPacket.LinkStateNlri.NodeDescriptor node(final LinkStateNlri.NodeDescriptor node) {
            final Transport.RouteMonitoringPacket.LinkStateNlri.NodeDescriptor.Builder builder = Transport.RouteMonitoringPacket.LinkStateNlri.NodeDescriptor.newBuilder();
            if (node.asn != null) {
                builder.setAsn(node.asn.intValue());
            }
            if (node.bgpLsId != null) {
                builder.setBgpLsId(node.bgpLsId.intValue());
            }
            if (node.ospfAreaId != null) {
                builder.setOspfAreaId(node.ospfAreaId.intValue());
            }
            if (node.igpRouterId != null) {
                builder.setIgpRouterId(ByteString.copyFrom(node.igpRouterId));
            }
            return builder.build();
        }

        private static Transport.RouteMonitoringPacket.LinkStateNlri linkState(final LinkStateNlri nlri) {
            final Transport.RouteMonitoringPacket.LinkStateNlri.Builder builder = Transport.RouteMonitoringPacket.LinkStateNlri.newBuilder()
                    .setType(nlri.type)
                    .setPathId(nlri.pathId)
                    .setDistinguisher(nlri.distinguisher)
                    .setProtocol(nlri.protocol)
                    .setIdentifier(nlri.identifier)
                    .setLength(nlri.length)
                    .setKey(ByteString.copyFrom(nlri.key));
            if (nlri.localNode != null) {
                builder.setLocalNode(node(nlri.localNode));
            }
            if (nlri.remoteNode != null) {
                builder.setRemoteNode(node(nlri.remoteNode));
            }
            if (nlri.localLinkId != null) {
                builder.setLocalLinkId(nlri.localLinkId.intValue());
            }
            if (nlri.remoteLinkId != null) {
                builder.setRemoteLinkId(nlri.remoteLinkId.intValue());
            }
            if (nlri.interfaceAddress != null) {
                builder.setInterfaceAddress(address(nlri.interfaceAddress));
            }
            if (nlri.neighborAddress != null) {
                builder.setNeighborAddress(address(nlri.neighborAddress));
            }
            if (nlri.interfaceAddressV6 != null) {
                builder.setInterfaceAddressV6(address(nlri.interfaceAddressV6));
            }
            if (nlri.neighborAddressV6 != null) {
                builder.setNeighborAddressV6(address(nlri.neighborAddressV6));
            }
            if (nlri.multiTopologyId != null) {
                builder.setMultiTopologyId(nlri.multiTopologyId);
            }
            if (nlri.ospfRouteType != null) {
                builder.setOspfRouteType(nlri.ospfRouteType);
            }
            if (nlri.prefix != null) {
                builder.setPrefix(address(nlri.prefix));
            }
            return builder.build();
        }

        @Override
        public void visit(final InitiationPacket packet) {
            final Transport.InitiationPacket.Builder message = this.message.getInitiationBuilder();
            message.setSysName(packet.information.first(InformationElement.Type.SYS_NAME)
                    .orElse(""));
            message.addAllSysDesc(packet.information.all(InformationElement.Type.SYS_DESCR)
                    .collect(Collectors.toList()));
            message.addAllMessage(packet.information.all(InformationElement.Type.STRING)
                    .collect(Collectors.toList()));
            message.addAllAdminLabel(packet.information.all(InformationElement.Type.ADMIN_LABEL)
                    .collect(Collectors.toList()));
            packet.information.first(InformationElement.Type.BGP_ID)
                    .map(addr -> address(InetAddressUtils.addr(addr)))
                    .ifPresent(message::setBgpId);
        }

        @Override
        public void visit(final TerminationPacket packet) {
            final Transport.TerminationPacket.Builder message = this.message.getTerminationBuilder();

            for (final TerminationPacket.Element information : packet.information) {
                information.value.accept(new TerminationPacket.Information.Visitor() {
                    @Override
                    public void visit(TerminationPacket.StringInformation string) {
                        message.addMessage(string.string);
                    }

                    @Override
                    public void visit(TerminationPacket.ReasonInformation reason) {
                        message.setReason(reason.reason);
                    }

                    @Override
                    public void visit(TerminationPacket.UnknownInformation unknown) {
                        message.getUnknownBuilder();
                    }
                });
            }
        }

        @Override
        public void visit(final PeerUpPacket packet) {
            final Transport.PeerUpPacket.Builder message = this.message.getPeerUpBuilder();
            message.setPeer(peer(packet.peerHeader));

            message.setLocalAddress(address(packet.localAddress));
            message.setLocalPort(packet.localPort);
            message.setRemotePort(packet.remotePort);

            Transport.PeerUpPacket.CapabilityList.Builder sendCapabilitiesBuilder = Transport.PeerUpPacket.CapabilityList.newBuilder();
            packet.sendOpenMessage.ifPresent(sendOpenMessage -> {
                for (final Capability capability : sendOpenMessage.capabilities) {
                    sendCapabilitiesBuilder.addCapability(Transport.PeerUpPacket.Capability.newBuilder()
                                                                                           .setCode(capability.getCode())
                                                                                           .setLength(capability.getLength())
                                                                                           .setValue(capability.getValue())
                                                                                           .build());
                }

                message.getSendMsgBuilder()
                       .setVersion(sendOpenMessage.version)
                       .setAs((int) sendOpenMessage.asn)
                       .setHoldTime(sendOpenMessage.holdTime)
                       .setId(address(sendOpenMessage.id))
                       .setCapabilities(sendCapabilitiesBuilder.build());
            });

            packet.recvOpenMessage.ifPresent(recvOpenMessage -> {
            Transport.PeerUpPacket.CapabilityList.Builder recvCapabilitiesBuilder = Transport.PeerUpPacket.CapabilityList.newBuilder();
                for (final Capability capability : recvOpenMessage.capabilities) {
                    recvCapabilitiesBuilder.addCapability(Transport.PeerUpPacket.Capability.newBuilder()
                            .setCode(capability.getCode())
                            .setLength(capability.getLength())
                            .setValue(capability.getValue())
                            .build());
                }

                message.getRecvMsgBuilder()
                        .setVersion(recvOpenMessage.version)
                        .setAs((int) recvOpenMessage.asn)
                        .setHoldTime(recvOpenMessage.holdTime)
                        .setId(address(recvOpenMessage.id))
                        .setCapabilities(recvCapabilitiesBuilder.build());
            });

            message.setSysName(packet.information.first(InformationElement.Type.SYS_NAME)
                    .orElse(""));
            message.setTableName(packet.information.first(InformationElement.Type.VRF_TABLE_NAME)
                    .orElse(""));
            message.addAllAdminLabel(packet.information.all(InformationElement.Type.ADMIN_LABEL)
                    .collect(Collectors.toList()));
            message.setSysDesc(packet.information.all(InformationElement.Type.SYS_DESCR)
                    .collect(Collectors.joining("\n")));
            message.setMessage(packet.information.all(InformationElement.Type.STRING)
                    .collect(Collectors.joining("\n")));
        }

        @Override
        public void visit(final PeerDownPacket packet) {
            final Transport.PeerDownPacket.Builder message = this.message.getPeerDownBuilder();
            message.setPeer(peer(packet.peerHeader));

            packet.reason.accept(new Reason.Visitor() {
                @Override
                public void visit(final LocalBgpNotification localBgpNotification) {
                    localBgpNotification.notification.ifPresent(notification -> {
                        message.getLocalBgpNotificationBuilder()
                                .setCode(notification.code)
                                .setSubcode(notification.subcode);
                    });
                }

                @Override
                public void visit(final LocalNoNotification localNoNotification) {
                    message.setLocalNoNotification(localNoNotification.code);
                }

                @Override
                public void visit(final RemoteBgpNotification remoteBgpNotification) {
                    remoteBgpNotification.notification.ifPresent(notification -> {
                        message.getRemoteBgpNotificationBuilder()
                                .setCode(notification.code)
                                .setSubcode(notification.subcode);
                    });
                }

                @Override
                public void visit(final RemoteNoNotification remoteNoNotification) {
                    message.setRemoteNoNotification(Empty.getDefaultInstance());
                }

                @Override
                public void visit(final Unknown unknown) {
                    message.setUnknown(Empty.getDefaultInstance());
                }

                @Override
                public void visit(final PeerDeconfigured peerDeconfigured) {
                    message.setPeerDeconfigured(Empty.getDefaultInstance());
                }

                @Override
                public void visit(final LocalSystemClosed localSystemClosed) {
                    message.setLocalSystemClosed(Empty.getDefaultInstance());
                }
            });
        }

        @Override
        public void visit(final StatisticsReportPacket packet) {
            final Transport.StatisticsReportPacket.Builder message = this.message.getStatisticsReportBuilder();
            message.setPeer(peer(packet.peerHeader));

            for (final StatisticsReportPacket.Element statistic : packet.statistics) {
                statistic.value.accept(new Metric.Visitor() {
                    @Override
                    public void visit(final DuplicatePrefix duplicatePrefix) {
                        message.getDuplicatePrefixBuilder().setCount((int) duplicatePrefix.counter);
                    }

                    @Override
                    public void visit(final DuplicateWithdraw duplicateWithdraw) {
                        message.getDuplicateWithdrawBuilder().setCount((int) duplicateWithdraw.counter);
                    }

                    @Override
                    public void visit(final AdjRibIn adjRibIn) {
                        message.getAdjRibInBuilder().setValue(adjRibIn.gauge.longValue());
                    }

                    @Override
                    public void visit(final AdjRibOut adjRibOut) {
                        message.getAdjRibOutBuilder().setValue(adjRibOut.gauge.longValue());
                    }

                    @Override
                    public void visit(final ExportRib exportRib) {
                        message.getExportRibBuilder().setValue(exportRib.gauge.longValue());
                    }

                    @Override
                    public void visit(final InvalidUpdateDueToAsConfedLoop invalidUpdateDueToAsConfedLoop) {
                        message.getInvalidUpdateDueToAsConfedLoopBuilder().setCount((int) invalidUpdateDueToAsConfedLoop.counter);
                    }

                    @Override
                    public void visit(final InvalidUpdateDueToAsPathLoop invalidUpdateDueToAsPathLoop) {
                        message.getInvalidUpdateDueToAsPathLoopBuilder().setCount((int) invalidUpdateDueToAsPathLoop.counter);
                    }

                    @Override
                    public void visit(final InvalidUpdateDueToClusterListLoop invalidUpdateDueToClusterListLoop) {
                        message.getInvalidUpdateDueToClusterListLoopBuilder().setCount((int) invalidUpdateDueToClusterListLoop.counter);
                    }

                    @Override
                    public void visit(final InvalidUpdateDueToOriginatorId invalidUpdateDueToOriginatorId) {
                        message.getInvalidUpdateDueToOriginatorIdBuilder().setCount((int) invalidUpdateDueToOriginatorId.counter);
                    }

                    @Override
                    public void visit(final PerAfiAdjRibIn perAfiAdjRibIn) {
                        final String key = String.format("%d:%d", perAfiAdjRibIn.afi, perAfiAdjRibIn.safi);
                        message.putPerAfiAdjRibIn(key, Transport.StatisticsReportPacket.Gauge.newBuilder()
                                .setValue(perAfiAdjRibIn.gauge.longValue())
                                .build());
                    }

                    @Override
                    public void visit(final PerAfiLocalRib perAfiLocalRib) {
                        final String key = String.format("%d:%d", perAfiLocalRib.afi, perAfiLocalRib.safi);
                        message.putPerAfiLocalRib(key, Transport.StatisticsReportPacket.Gauge.newBuilder()
                                .setValue(perAfiLocalRib.gauge.longValue())
                                .build());
                    }

                    @Override
                    public void visit(final PrefixTreatAsWithdraw prefixTreatAsWithdraw) {
                        message.getPrefixTreatAsWithdrawBuilder().setCount((int) prefixTreatAsWithdraw.counter);
                    }

                    @Override
                    public void visit(final UpdateTreatAsWithdraw updateTreatAsWithdraw) {
                        message.getUpdateTreatAsWithdrawBuilder().setCount((int) updateTreatAsWithdraw.counter);
                    }

                    @Override
                    public void visit(final LocalRib localRib) {
                        message.getLocalRibBuilder().setValue(localRib.gauge.longValue());
                    }

                    @Override
                    public void visit(final DuplicateUpdate duplicateUpdate) {
                        message.getDuplicateUpdateBuilder().setCount((int) duplicateUpdate.counter);
                    }

                    @Override
                    public void visit(final Rejected rejected) {
                        message.getRejectedBuilder().setCount((int) rejected.counter);
                    }

                    @Override
                    public void visit(final PerAfiAdjRibOut perAfiAdjRibOut) {
                        final String key = String.format("%d:%d", perAfiAdjRibOut.afi, perAfiAdjRibOut.safi);
                        message.putPerAfiAdjRibOut(key, Transport.StatisticsReportPacket.Gauge.newBuilder()
                                .setValue(perAfiAdjRibOut.gauge.longValue())
                                .build());
                    }

                    @Override
                    public void visit(final PerAfiExportRib perAfiExportRib) {
                        final String key = String.format("%d:%d", perAfiExportRib.afi, perAfiExportRib.safi);
                        message.putPerAfiExportRib(key, Transport.StatisticsReportPacket.Gauge.newBuilder()
                                .setValue(perAfiExportRib.gauge.longValue())
                                .build());
                    }

                    @Override
                    public void visit(final org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.stats.Unknown unknown) {
                    }
                });
            }
        }

        @Override
        public void visit(final RouteMonitoringPacket packet) {
            final Transport.RouteMonitoringPacket.Builder message = this.message.getRouteMonitoringBuilder();
            message.setPeer(peer(packet.peerHeader));

            packet.updateMessage.ifPresent(updateMessage -> {
                for (final UpdatePacket.Prefix prefix : updateMessage.withdrawRoutes) {
                    message.addWithdraws(route(prefix));
                }

                for (final UpdatePacket.Prefix prefix : updateMessage.reachableRoutes) {
                    message.addReachables(route(prefix));
                }

                for (final UpdatePacket.PathAttribute attribute : updateMessage.pathAttributes) {
                    message.addAttributes(pathAttribute(attribute));
                }
            });
        }

        @Override
        public void visit(final RouteMirroringPacket packet) {
            // Don't send out mirrored BGP packets.
        }

        @Override
        public void visit(final UnknownPacket packet) {
        }
    }

    private static Transport.RouteMonitoringPacket.PathAttribute.Builder pathAttribute(UpdatePacket.PathAttribute attribute) {
        final Transport.RouteMonitoringPacket.PathAttribute.Builder attributesBuilder = Transport.RouteMonitoringPacket.PathAttribute.newBuilder();
        attributesBuilder.setOptional(attribute.optional)
                .setTransitive(attribute.transitive)
                .setPartial(attribute.partial)
                .setExtended(attribute.extended);

        attribute.attribute.accept(new Attribute.Visitor() {
            @Override
            public void visit(final Aggregator aggregator) {
                attributesBuilder.getAggregatorBuilder()
                        .setAs((int) aggregator.as)
                        .setAddress(address(aggregator.address));
            }

            @Override
            public void visit(final AsPath asPath) {
                final Transport.RouteMonitoringPacket.PathAttribute.AsPath.Builder asPathBuilder = attributesBuilder.getAsPathBuilder();
                for (final AsPath.Segment segment : asPath.segments) {
                    final Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type type;
                    switch (segment.type) {
                        case AS_SET:
                            type = Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_SET;
                            break;
                        case AS_SEQUENCE:
                            type = Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_SEQUENCE;
                            break;
                        case AS_CONFED_SEQUENCE:
                            type = Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_CONFED_SEQUENCE;
                            break;
                        case AS_CONFED_SET:
                            type = Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_CONFED_SET;
                            break;
                        default:
                            continue;
                    }
                    final Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Builder segmentBuilder = asPathBuilder.addSegmentsBuilder()
                            .setType(type);
                    for (final long as : segment.path) {
                        segmentBuilder.addPaths((int) as);
                    }
                }
            }

            @Override
            public void visit(final AtomicAggregate atomicAggregate) {
                attributesBuilder.getAtomicAggregateBuilder();
            }

            @Override
            public void visit(final LocalPref localPref) {
                attributesBuilder.getLocalPrefBuilder()
                        .setPreference((int) localPref.preference);
            }

            @Override
            public void visit(final MultiExistDisc multiExistDisc) {
                attributesBuilder.getMultiExitDiscBuilder()
                        .setDiscriminator((int) multiExistDisc.discriminator);
            }

            @Override
            public void visit(final NextHop nextHop) {
                attributesBuilder.getNextHopBuilder()
                        .setAddress(address(nextHop.address));
            }

            @Override
            public void visit(final Origin origin) {
                switch (origin.value) {
                    case IGP:
                        attributesBuilder.setOrigin(Transport.RouteMonitoringPacket.PathAttribute.Origin.IGP);
                        break;
                    case EGP:
                        attributesBuilder.setOrigin(Transport.RouteMonitoringPacket.PathAttribute.Origin.EGP);
                        break;
                    case INCOMPLETE:
                        attributesBuilder.setOrigin(Transport.RouteMonitoringPacket.PathAttribute.Origin.INCOMPLETE);
                        break;
                    default:
                        break;
                }
            }

            @Override
            public void visit(Community community) {
                final Transport.RouteMonitoringPacket.PathAttribute.Communities.Builder communities = attributesBuilder.getCommunitiesBuilder();
                community.communities.forEach(c -> communities.addCommunities(c.intValue()));
            }

            @Override
            public void visit(OriginatorId originatorId) {
                attributesBuilder.setOriginatorId((int) originatorId.originatorId);
            }

            @Override
            public void visit(ClusterList clusterList) {
                Transport.RouteMonitoringPacket.PathAttribute.ClusterList.Builder clusterListBuilder = Transport.RouteMonitoringPacket.PathAttribute.ClusterList.newBuilder();
                for (InetAddress clusterId : clusterList.clusterIds) {
                    clusterListBuilder.addClusterId(address(clusterId));
                }
                attributesBuilder.setClusterList(clusterListBuilder);
            }

            @Override
            public void visit(ExtendedCommunities extendedCommunities) {
                Transport.RouteMonitoringPacket.PathAttribute.ExtendedCommunities.Builder extendedCommunitiesBuilder = Transport.RouteMonitoringPacket.PathAttribute.ExtendedCommunities.newBuilder();
                for (ExtendedCommunities.ExtendedCommunity extendedCommunity : extendedCommunities.extendedCommunities) {
                    final Transport.RouteMonitoringPacket.PathAttribute.ExtendedCommunity.Builder builder = extendedCommunitiesBuilder.addExtendedCommunitiesBuilder()
                            .setHighType(extendedCommunity.highType)
                            .setLowType(extendedCommunity.lowType)
                            .setAuthoritative(extendedCommunity.authoritative)
                            .setTransitive(extendedCommunity.transitive);
                    // Value will be null for unkown types - guard against this
                    if (extendedCommunity.value != null) {
                        builder.setType(extendedCommunity.value.type)
                                .setValue(extendedCommunity.value.value);
                    }
                }
                attributesBuilder.setExtendedCommunities(extendedCommunitiesBuilder);
            }

            @Override
            public void visit(ExtendedV6Communities extendedV6Communities) {
                Transport.RouteMonitoringPacket.PathAttribute.ExtendedV6Communities.Builder extendedV6CommunitiesBuilder = Transport.RouteMonitoringPacket.PathAttribute.ExtendedV6Communities.newBuilder();
                for (ExtendedV6Communities.ExtendedV6Community extendedCommunity : extendedV6Communities.extendedCommunities) {
                    final Transport.RouteMonitoringPacket.PathAttribute.ExtendedCommunity.Builder builder = extendedV6CommunitiesBuilder.addExtendedCommunitiesBuilder()
                            .setHighType(extendedCommunity.highType)
                            .setLowType(extendedCommunity.lowType)
                            .setAuthoritative(extendedCommunity.authoritative)
                            .setTransitive(extendedCommunity.transitive);
                    // Value will be null for unknown types - guard against this
                    if (extendedCommunity.value != null) {
                        builder.setType(extendedCommunity.value.type)
                                .setValue(extendedCommunity.value.value);
                    }
                }
                attributesBuilder.setExtendedV6Communities(extendedV6CommunitiesBuilder);
            }

            @Override
            public void visit(Connector connector) {
                attributesBuilder.setConnector(connector.connector);
            }

            @Override
            public void visit(AsPathLimit asPathLimit) {
                attributesBuilder.setAsPathLimit(Transport.RouteMonitoringPacket.PathAttribute.AsPathLimit.newBuilder()
                        .setUpperBound(asPathLimit.upperBound)
                        .setAs((int) asPathLimit.as)
                        .build());
            }

            @Override
            public void visit(LargeCommunities largeCommunities) {
                Transport.RouteMonitoringPacket.PathAttribute.LargeCommunities.Builder largeCommunitiesBuilder = Transport.RouteMonitoringPacket.PathAttribute.LargeCommunities.newBuilder();
                for (LargeCommunities.LargeCommunity largeCommunity : largeCommunities.largeCommunities) {
                    largeCommunitiesBuilder.addLargeCommunitiesBuilder()
                            .setGlobalAdministrator((int) largeCommunity.globalAdministrator)
                            .setLocalDataPart1((int) largeCommunity.localDataPart1)
                            .setLocalDataPart2((int) largeCommunity.localDataPart2);
                }
                attributesBuilder.setLargeCommunities(largeCommunitiesBuilder);
            }

            @Override
            public void visit(AttrSet attrSet) {
                Transport.RouteMonitoringPacket.PathAttribute.AttrSet.Builder attrSetBuilder = Transport.RouteMonitoringPacket.PathAttribute.AttrSet.newBuilder()
                        .setOriginAs((int) attrSet.originAs);
                for (UpdatePacket.PathAttribute attribute : attrSet.pathAttributes) {
                    attrSetBuilder.addPathAttributes(pathAttribute(attribute));
                }
                attributesBuilder.setAttrSet(attrSetBuilder);
            }

            @Override
            public void visit(org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Unknown unknown) {
            }

            @Override
            public void visit(final MultiprotocolReachableNlri mpReach) {
                final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolReachableNrli.Builder builder = attributesBuilder.getMpReachNrliBuilder()
                        .setAfi(mpReach.afi)
                        .setSafi(mpReach.safi);
                if (mpReach.nextHop != null) {
                    builder.setNextHop(address(mpReach.nextHop));
                }
                mpReach.advertised.forEach(prefix -> builder.addAdvertised(Serializer.route(prefix)));
                mpReach.vpnAdvertised.forEach(prefix -> builder.addVpnAdvertised(Serializer.route(prefix)));
                mpReach.evpnAdvertised.forEach(route -> builder.addEvpnAdvertised(Serializer.evpn(route)));
                mpReach.linkStateAdvertised.forEach(nlri -> builder.addLinkStateAdvertised(Serializer.linkState(nlri)));
            }

            @Override
            public void visit(final MultiprotocolUnreachableNlri mpUnreach) {
                final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolUnreachableNrli.Builder builder = attributesBuilder.getMpUnreachNrliBuilder()
                        .setAfi(mpUnreach.afi)
                        .setSafi(mpUnreach.safi);
                mpUnreach.withdrawn.forEach(prefix -> builder.addWithdrawn(Serializer.route(prefix)));
                mpUnreach.vpnWithdrawn.forEach(prefix -> builder.addVpnWithdrawn(Serializer.route(prefix)));
                mpUnreach.evpnWithdrawn.forEach(route -> builder.addEvpnWithdrawn(Serializer.evpn(route)));
                mpUnreach.linkStateWithdrawn.forEach(nlri -> builder.addLinkStateWithdrawn(Serializer.linkState(nlri)));
            }

            @Override
            public void visit(final LinkState linkState) {
                final Transport.RouteMonitoringPacket.PathAttribute.LinkState.Builder builder = attributesBuilder.getLinkStateBuilder();
                if (linkState.nodeName != null) builder.setNodeName(linkState.nodeName);
                if (linkState.isisAreaId != null) builder.setIsisAreaId(ByteString.copyFrom(linkState.isisAreaId));
                if (linkState.localRouterId != null) builder.setLocalRouterId(address(linkState.localRouterId));
                if (linkState.localRouterIdV6 != null) builder.setLocalRouterIdV6(address(linkState.localRouterIdV6));
                if (linkState.remoteRouterId != null) builder.setRemoteRouterId(address(linkState.remoteRouterId));
                if (linkState.remoteRouterIdV6 != null) builder.setRemoteRouterIdV6(address(linkState.remoteRouterIdV6));
                if (linkState.nodeFlags != null) builder.setNodeFlags(linkState.nodeFlags);
                if (linkState.adminGroup != null) builder.setAdminGroup(linkState.adminGroup.intValue());
                if (linkState.maxLinkBandwidth != null) builder.setMaxLinkBandwidth(linkState.maxLinkBandwidth);
                if (linkState.maxReservableBandwidth != null) builder.setMaxReservableBandwidth(linkState.maxReservableBandwidth);
                builder.addAllUnreservedBandwidth(linkState.unreservedBandwidth);
                if (linkState.teMetric != null) builder.setTeMetric(linkState.teMetric.intValue());
                if (linkState.igpMetric != null) builder.setIgpMetric(linkState.igpMetric.intValue());
                linkState.srlg.forEach(srlg -> builder.addSrlg(srlg.intValue()));
                if (linkState.linkName != null) builder.setLinkName(linkState.linkName);
                linkState.adjacencySids.forEach(sid -> builder.addAdjacencySid(sid.intValue()));
                if (linkState.igpFlags != null) builder.setIgpFlags(linkState.igpFlags);
                linkState.routeTags.forEach(tag -> builder.addRouteTag(tag.intValue()));
                if (linkState.prefixMetric != null) builder.setPrefixMetric(linkState.prefixMetric.intValue());
                linkState.prefixSids.forEach(sid -> builder.addPrefixSid(sid.intValue()));
                if (linkState.srgbBase != null) builder.setSrgbBase(linkState.srgbBase.intValue());
                if (linkState.srgbRange != null) builder.setSrgbRange(linkState.srgbRange.intValue());
            }
        });
        return attributesBuilder;
    }

    public static Transport.IpAddress address(final InetAddress address) {
        final Transport.IpAddress.Builder builder = Transport.IpAddress.newBuilder();
        if (address instanceof Inet4Address) {
            builder.setV4(ByteString.copyFrom(address.getAddress()));
        } else if (address instanceof Inet6Address) {
            builder.setV6(ByteString.copyFrom(address.getAddress()));
        } else {
            throw new IllegalStateException();
        }

        return builder.build();
    }
}
