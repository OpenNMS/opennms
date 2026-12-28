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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.*;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.ipc.sink.api.AsyncDispatcher;
import org.opennms.netmgt.dnsresolver.api.DnsResolver;
import org.opennms.netmgt.telemetry.api.receiver.TelemetryMessage;
import org.opennms.netmgt.telemetry.listeners.TcpParser;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.codahale.metrics.MetricRegistry;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.netty.buffer.ByteBuf;

public class BmpParserSessionTest {

    private final List<Transport.Message> dispatched = new ArrayList<>();
    private final List<CompletableFuture<Optional<String>>> lookups = new ArrayList<>();

    private BmpParser parser;
    private TcpParser.Handler session;

    private final MetricRegistry metrics = new MetricRegistry();

    @Before
    public void setUp() {
        final AsyncDispatcher<TelemetryMessage> dispatcher = new AsyncDispatcher<TelemetryMessage>() {
            @Override
            public CompletableFuture<DispatchStatus> send(final TelemetryMessage message) {
                try {
                    dispatched.add(Transport.Message.parseFrom(message.getBuffer()));
                } catch (final Exception e) {
                    throw new RuntimeException(e);
                }
                return CompletableFuture.completedFuture(DispatchStatus.DISPATCHED);
            }

            @Override
            public int getQueueSize() {
                return 0;
            }

            @Override
            public void close() {
            }
        };

        final DnsResolver dnsResolver = new DnsResolver() {
            @Override
            public CompletableFuture<Optional<InetAddress>> lookup(final String hostname) {
                return CompletableFuture.completedFuture(Optional.empty());
            }

            @Override
            public CompletableFuture<Optional<String>> reverseLookup(final InetAddress inetAddress) {
                final CompletableFuture<Optional<String>> lookup = new CompletableFuture<>();
                lookups.add(lookup);
                return lookup;
            }
        };

        this.parser = new BmpParser("BMP", dispatcher, dnsResolver, Bulkhead.ofDefaults("bmp"), this.metrics);
        this.parser.setDnsLookupsEnabled(false);
        this.session = this.parser.accept(new InetSocketAddress("192.0.2.1", 40000), new InetSocketAddress("192.0.2.100", 5000));
    }

    private void receive(final ByteBuf... messages) throws Exception {
        final ByteBuf buffer = buf((Object[]) messages);
        while (buffer.isReadable()) {
            final int before = buffer.readableBytes();
            this.session.parse(buffer);
            if (buffer.readableBytes() == before) {
                break;
            }
        }
        assertThat(buffer.isReadable(), is(false));
    }

    private static ByteBuf initiation(final String sysName) {
        return bmp(INITIATION, buf(u16(2), u16(sysName.length()), sysName.getBytes()));
    }

    private static ByteBuf statistics(final ByteBuf peerHeader) {
        return bmp(STATISTICS_REPORT, peerHeader, u32(1), buf(u16(7), u16(8), u64(42)));
    }

    private static ByteBuf peer() {
        return peerHeader(PEER_GLOBAL, 0, 0, ip("192.0.2.2"), 65002, "192.0.2.2");
    }

    private static final ByteBuf IPV6_ROUTE = attr(ATTR_MP_REACH, u16(2), buf(1, 16, ip("2001:db8::1"), 0,
            u32(7), 32, new byte[]{0x20, 0x01, 0x0d, (byte) 0xb8}));

    @Test
    public void undecodableMessageDoesNotEndTheSession() throws Exception {
        // A peer type that does not exist, between two valid messages
        receive(initiation("first"),
                bmp(ROUTE_MONITORING, peerHeader(9, 0, 0, ip("192.0.2.2"), 65002, "192.0.2.2")),
                initiation("second"));

        assertThat(this.dispatched.stream().map(m -> m.getInitiation().getSysName()).collect(Collectors.toList()),
                contains("first", "second"));
    }

    @Test
    public void routeMirroringIsNotForwarded() throws Exception {
        receive(bmp(6, peer()));

        assertThat(this.dispatched, is(empty()));
        // Left out, not failed to decode
        assertThat(this.metrics.meter("parsers.BMP.invalidMessages").getCount(), is(0L));
    }

    @Test
    public void undecodablePeerUpEndsTheSession() throws Exception {
        // Without it, the routes of the peer may be read wrong
        try {
            receive(initiation("first"), bmp(PEER_UP, peer(), buf(1, 2, 3)));
            org.junit.Assert.fail("The session goes on");
        } catch (final InvalidPacketException e) {
            assertThat(e.getMessage(), org.hamcrest.Matchers.containsString("PEER_UP_NOTIFICATION"));
        }
        assertThat(this.metrics.meter("parsers.BMP.invalidMessages").getCount(), is(1L));
    }

    @Test
    public void undecodablePeerDownEndsTheSession() throws Exception {
        // Without it, the peer and its routes stay
        try {
            receive(bmp(PEER_DOWN, peer()));
            org.junit.Assert.fail("The session goes on");
        } catch (final InvalidPacketException e) {
            assertThat(e.getMessage(), org.hamcrest.Matchers.containsString("PEER_DOWN_NOTIFICATION"));
        }
    }

    @Test
    public void messagesCarryTheirSession() throws Exception {
        receive(initiation("first"), statistics(peer()));
        final long first = this.dispatched.get(0).getSession();
        assertThat(first > 0, is(true));
        assertThat(this.dispatched.get(1).getSession(), is(first));

        // The next session of the router, although no time has passed
        this.session = this.parser.accept(new InetSocketAddress("192.0.2.1", 40001), new InetSocketAddress("192.0.2.100", 5000));
        receive(initiation("second"));
        assertThat(this.dispatched.get(2).getSession() > first, is(true));

        // A session reports its end with its number
        this.session.active();
        this.session.inactive();
        final Transport.Message closed = this.dispatched.get(this.dispatched.size() - 1);
        assertThat(closed.getHeartbeat().getMode(), is(Transport.Heartbeat.Mode.CHANGE));
        assertThat(closed.getSession(), is(this.dispatched.get(2).getSession()));
    }

    @Test
    public void locRibReachesTheTransport() throws Exception {
        receive(bmp(ROUTE_MONITORING,
                peerHeader(PEER_LOC_RIB, 0, 0, null, 4200000001L, "10.0.0.1"),
                update(none(), buf(attr(ATTR_MP_REACH, u16(2), buf(1, 16, ip("2001:db8::1"), 0, 32, new byte[]{0x20, 0x01, 0x0d, (byte) 0xb8}))), none())));

        assertThat(this.dispatched, hasSize(1));
        final Transport.RouteMonitoringPacket routeMonitoring = this.dispatched.get(0).getRouteMonitoring();
        assertThat(routeMonitoring.getPeer().getType(), is(Transport.Peer.Type.LOC_RIB_INSTANCE));
        assertThat(routeMonitoring.getPeer().hasAddress(), is(false));
        assertThat(Integer.toUnsignedLong(routeMonitoring.getPeer().getAs()), is(4200000001L));
        assertThat(routeMonitoring.getAttributes(0).getMpReachNrli().getAdvertisedCount(), is(1));
    }

    @Test
    public void bgpIdentifierIsLearnedFromPeerUp() throws Exception {
        final ByteBuf sent = open(23456, "10.0.0.1", capability(65, u32(4200000001L)));
        final ByteBuf received = open(65002, "192.0.2.2");
        receive(initiation("router"),
                peerUp(peer(), ip("192.0.2.1"), sent, received),
                statistics(peer()));

        assertThat(this.dispatched, hasSize(3));
        assertThat(this.dispatched.get(0).hasBgpId(), is(false));
        assertThat(this.dispatched.get(1).getBgpId(), is(BmpParser.address(ip("10.0.0.1"))));
        assertThat(this.dispatched.get(2).getBgpId(), is(BmpParser.address(ip("10.0.0.1"))));
        assertThat(Integer.toUnsignedLong(this.dispatched.get(1).getPeerUp().getSendMsg().getAs()), is(4200000001L));
    }

    @Test
    public void addPathIsTrackedPerAddressFamily() throws Exception {
        // Both families in a single capability, the router receives and the peer sends
        final ByteBuf sent = open(65001, "10.0.0.1", capability(69, u16(1), buf(1, 1), u16(2), buf(1, 1)));
        final ByteBuf received = open(65002, "192.0.2.2", capability(69, u16(1), buf(1, 2), u16(2), buf(1, 2)));
        receive(peerUp(peer(), ip("192.0.2.1"), sent, received),
                bmp(ROUTE_MONITORING, peer(), update(none(), buf(IPV6_ROUTE), none())));

        final Transport.RouteMonitoringPacket.Route route = this.dispatched.get(1).getRouteMonitoring()
                .getAttributes(0).getMpReachNrli().getAdvertised(0);
        assertThat(route.getPathId(), is(7L));
        assertThat(route.getLength(), is(32));
    }

    @Test
    public void addPathStateEndsWithThePeer() throws Exception {
        final ByteBuf sent = open(65001, "10.0.0.1", capability(69, u16(2), buf(1, 1)));
        final ByteBuf received = open(65002, "192.0.2.2", capability(69, u16(2), buf(1, 2)));
        // No Peer Up after the Peer Down: the route is read without what the ended session negotiated
        receive(peerUp(peer(), ip("192.0.2.1"), sent, received),
                bmp(PEER_DOWN, peer(), buf(4)),
                bmp(ROUTE_MONITORING, peer(), update(none(),
                        buf(attr(ATTR_MP_REACH, u16(2), buf(1, 16, ip("2001:db8::1"), 0, 32, new byte[]{0x20, 0x01, 0x0d, (byte) 0xb8}))), none())));

        assertThat(this.dispatched, hasSize(3));
        final Transport.RouteMonitoringPacket.Route route = this.dispatched.get(2).getRouteMonitoring()
                .getAttributes(0).getMpReachNrli().getAdvertised(0);
        assertThat(route.getPathId(), is(0L));
        assertThat(route.getLength(), is(32));
    }

    @Test
    public void sessionOfFrrWithLocRib() throws Exception {
        // FRR 10.2.1 monitoring a peer with a four-octet AS: IPv4 post-policy and the Loc-RIB of both families
        final byte[] capture = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(getClass().getResource("/frr-10.2-loc-rib.raw").toURI()));
        receive(io.netty.buffer.Unpooled.wrappedBuffer(capture));

        assertThat(this.dispatched, hasSize(97));
        assertThat(this.dispatched.get(0).getInitiation().getSysName(), is("r1"));

        final List<Transport.PeerUpPacket> peerUps = this.dispatched.stream().filter(Transport.Message::hasPeerUp).map(Transport.Message::getPeerUp).collect(Collectors.toList());
        // FRR announces its own table with routes only, without a Peer Up message
        assertThat(peerUps.stream().filter(p -> p.getPeer().getType() == Transport.Peer.Type.LOC_RIB_INSTANCE).count(), is(0L));
        assertThat(peerUps.stream().anyMatch(p -> Integer.toUnsignedLong(p.getRecvMsg().getAs()) == 4200000002L), is(true));

        final List<Transport.RouteMonitoringPacket> locRib = this.dispatched.stream()
                .filter(Transport.Message::hasRouteMonitoring).map(Transport.Message::getRouteMonitoring)
                .filter(r -> r.getPeer().getType() == Transport.Peer.Type.LOC_RIB_INSTANCE)
                .collect(Collectors.toList());
        assertThat(locRib.stream().mapToInt(Transport.RouteMonitoringPacket::getReachablesCount).sum(), is(39));
        assertThat(locRib.stream().flatMap(r -> r.getAttributesList().stream())
                .filter(Transport.RouteMonitoringPacket.PathAttribute::hasMpReachNrli)
                .mapToInt(a -> a.getMpReachNrli().getAdvertisedCount()).sum(), is(10));

        // Once the first peer is up, every message carries the BGP identifier of the router
        assertThat(this.dispatched.get(this.dispatched.size() - 1).getBgpId(), is(BmpParser.address(ip("10.0.0.1"))));
    }

    @Test
    public void sessionOfFrrWithEvpn() throws Exception {
        // FRR 10.2.1 monitoring a peer that announces a VXLAN segment with one host, and then withdraws the host
        final byte[] capture = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(getClass().getResource("/frr-10.2-evpn.raw").toURI()));
        receive(io.netty.buffer.Unpooled.wrappedBuffer(capture));

        final List<Transport.RouteMonitoringPacket.PathAttribute> attributes = this.dispatched.stream()
                .filter(Transport.Message::hasRouteMonitoring).map(Transport.Message::getRouteMonitoring)
                .filter(r -> r.getPeer().getType() == Transport.Peer.Type.GLOBAL_INSTANCE && r.getPeer().getPeerFlags().getPolicy() == Transport.Peer.PeerFlags.Policy.PRE_POLICY)
                .flatMap(r -> r.getAttributesList().stream())
                .collect(Collectors.toList());
        final List<Transport.RouteMonitoringPacket.EvpnRoute> announced = attributes.stream()
                .filter(Transport.RouteMonitoringPacket.PathAttribute::hasMpReachNrli)
                .flatMap(a -> a.getMpReachNrli().getEvpnAdvertisedList().stream())
                .collect(Collectors.toList());
        final List<Transport.RouteMonitoringPacket.EvpnRoute> withdrawn = attributes.stream()
                .filter(Transport.RouteMonitoringPacket.PathAttribute::hasMpUnreachNrli)
                .flatMap(a -> a.getMpUnreachNrli().getEvpnWithdrawnList().stream())
                .collect(Collectors.toList());

        final com.google.protobuf.ByteString mac = com.google.protobuf.ByteString.copyFrom(new byte[]{0x00, 0x1b, 0x21, 0x3c, 0x4d, 0x5e});
        // 10.0.0.2:2
        final long distinguisher = 0x00010A0000020002L;

        final Transport.RouteMonitoringPacket.EvpnRoute host = announced.stream()
                .filter(r -> r.getRouteType() == 2 && r.hasAddress()).findFirst().get();
        assertThat(host.getDistinguisher(), is(distinguisher));
        assertThat(host.getMac(), is(mac));
        assertThat(host.getAddress(), is(BmpParser.address(ip("10.1.1.5"))));
        assertThat(host.getEthernetTag(), is(0));
        // The identifiers of the segment and of the VRF it is routed in
        assertThat(host.getLabelsList(), contains(10100, 5000));

        final Transport.RouteMonitoringPacket.EvpnRoute macOnly = announced.stream()
                .filter(r -> r.getRouteType() == 2 && !r.hasAddress()).findFirst().get();
        assertThat(macOnly.getMac(), is(mac));
        assertThat(macOnly.getLabelsList(), contains(10100));

        final Transport.RouteMonitoringPacket.EvpnRoute flood = announced.stream()
                .filter(r -> r.getRouteType() == 3).findFirst().get();
        assertThat(flood.getAddress(), is(BmpParser.address(ip("172.31.250.12"))));

        // The withdrawals name the routes that were announced
        assertThat(withdrawn.stream().map(Transport.RouteMonitoringPacket.EvpnRoute::getKey).collect(Collectors.toSet()),
                is(new java.util.HashSet<>(java.util.Arrays.asList(host.getKey(), macOnly.getKey()))));
    }

    @Test
    public void sessionOfGoBgpWithLinkState() throws Exception {
        // GoBGP 4.12 monitoring a peer that announces two IS-IS nodes, the link between them in both
        // directions and a prefix, and then withdraws the second node
        final byte[] capture = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(getClass().getResource("/gobgp-4.12-link-state.raw").toURI()));
        receive(io.netty.buffer.Unpooled.wrappedBuffer(capture));

        final List<Transport.RouteMonitoringPacket> updates = this.dispatched.stream()
                .filter(Transport.Message::hasRouteMonitoring).map(Transport.Message::getRouteMonitoring)
                .filter(r -> r.getPeer().getPeerFlags().getPolicy() == Transport.Peer.PeerFlags.Policy.PRE_POLICY)
                .collect(Collectors.toList());

        final java.util.Map<String, Transport.RouteMonitoringPacket.PathAttribute.LinkState> attributes = new java.util.HashMap<>();
        final java.util.Map<String, Transport.RouteMonitoringPacket.LinkStateNlri> announced = new java.util.HashMap<>();
        final List<Transport.RouteMonitoringPacket.LinkStateNlri> withdrawn = new java.util.ArrayList<>();
        final com.google.common.io.BaseEncoding hex = com.google.common.io.BaseEncoding.base16().lowerCase();
        for (final Transport.RouteMonitoringPacket update : updates) {
            final Transport.RouteMonitoringPacket.PathAttribute.LinkState linkState = update.getAttributesList().stream()
                    .filter(Transport.RouteMonitoringPacket.PathAttribute::hasLinkState).map(Transport.RouteMonitoringPacket.PathAttribute::getLinkState)
                    .findFirst().orElse(null);
            for (final Transport.RouteMonitoringPacket.PathAttribute attribute : update.getAttributesList()) {
                for (final Transport.RouteMonitoringPacket.LinkStateNlri nlri : attribute.getMpReachNrli().getLinkStateAdvertisedList()) {
                    final String name = nlri.getType() + ":" + hex.encode(nlri.getLocalNode().getIgpRouterId().toByteArray());
                    announced.put(name, nlri);
                    attributes.put(name, linkState);
                }
                withdrawn.addAll(attribute.getMpUnreachNrli().getLinkStateWithdrawnList());
            }
        }
        assertThat(announced.keySet(), is(new java.util.HashSet<>(java.util.Arrays.asList(
                "1:000000000001", "1:000000000002", "2:000000000001", "2:000000000002", "4:000000000001"))));

        final Transport.RouteMonitoringPacket.LinkStateNlri node = announced.get("1:000000000001");
        assertThat(node.getProtocol(), is(2));
        assertThat(node.getIdentifier(), is(7L));
        assertThat(node.getLocalNode().getAsn(), is(65001));
        assertThat(attributes.get("1:000000000001").getNodeName(), is("pe1"));
        assertThat(hex.encode(attributes.get("1:000000000001").getIsisAreaId().toByteArray()), is("490001"));

        final Transport.RouteMonitoringPacket.LinkStateNlri link = announced.get("2:000000000001");
        assertThat(hex.encode(link.getRemoteNode().getIgpRouterId().toByteArray()), is("000000000002"));
        assertThat(link.getInterfaceAddress(), is(BmpParser.address(ip("10.1.2.1"))));
        assertThat(link.getNeighborAddress(), is(BmpParser.address(ip("10.1.2.2"))));
        assertThat(link.hasLocalLinkId(), is(false));
        assertThat(attributes.get("2:000000000001").getIgpMetric(), is(10));
        assertThat(attributes.get("2:000000000001").getTeMetric(), is(50));
        assertThat(attributes.get("2:000000000001").getMaxLinkBandwidth(), is(125_000_000f));

        final Transport.RouteMonitoringPacket.LinkStateNlri reverse = announced.get("2:000000000002");
        assertThat(reverse.getLocalLinkId(), is(1));
        assertThat(reverse.getRemoteLinkId(), is(2));

        final Transport.RouteMonitoringPacket.LinkStateNlri prefix = announced.get("4:000000000001");
        assertThat(prefix.getPrefix(), is(BmpParser.address(ip("fc00:b100:1::"))));
        assertThat(prefix.getLength(), is(64));

        // The withdrawal names the node that was announced
        assertThat(withdrawn.stream().map(Transport.RouteMonitoringPacket.LinkStateNlri::getKey).collect(Collectors.toSet()),
                is(java.util.Collections.singleton(announced.get("1:000000000002").getKey())));
    }

    @Test
    public void messagesStayInOrderWhenLookupsCompleteOutOfOrder() throws Exception {
        this.parser.setDnsLookupsEnabled(true);

        receive(statistics(peerHeader(PEER_GLOBAL, 0, 0, ip("192.0.2.2"), 65002, "192.0.2.2")),
                statistics(peerHeader(PEER_GLOBAL, 0, 0, ip("192.0.2.3"), 65003, "192.0.2.3")),
                statistics(peerHeader(PEER_GLOBAL, 0, 0, ip("192.0.2.4"), 65004, "192.0.2.4")));

        assertThat(this.lookups, hasSize(3));
        assertThat(this.dispatched, is(empty()));

        // The last lookup answers first, the first one fails
        this.lookups.get(2).complete(Optional.of("third.example.org"));
        this.lookups.get(1).complete(Optional.empty());
        assertThat(this.dispatched, is(empty()));
        this.lookups.get(0).completeExceptionally(new RuntimeException("lookup failed"));

        assertThat(this.dispatched.stream()
                        .map(m -> Integer.toUnsignedLong(m.getStatisticsReport().getPeer().getAs()))
                        .collect(Collectors.toList()),
                contains(65002L, 65003L, 65004L));
        assertThat(this.dispatched.get(2).getStatisticsReport().getPeer().getHostname(), is("third.example.org"));
    }
}
