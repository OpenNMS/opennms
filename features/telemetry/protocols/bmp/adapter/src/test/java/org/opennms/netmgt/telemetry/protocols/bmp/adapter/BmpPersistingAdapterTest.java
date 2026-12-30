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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.monitoringLocations.OnmsMonitoringLocation;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.codahale.metrics.MetricRegistry;
import com.google.protobuf.ByteString;

public class BmpPersistingAdapterTest {
    private static final String SOURCE = "192.0.2.1";

    private final List<List<BmpRibOperation>> applied = new ArrayList<>();
    private final List<String> disconnected = new ArrayList<>();

    private BmpPersistingAdapter adapter;

    @Before
    public void setUp() {
        final BmpRibStore store = new BmpRibStore() {
            @Override
            public void apply(final List<BmpRibOperation> operations, final boolean history) {
                applied.add(new ArrayList<>(operations));
            }

            @Override
            public int disconnectRouters(final String systemId, final Collection<InetAddress> connected, final Instant before, final String reason, final boolean history) {
                disconnected.add(systemId + " " + connected + " " + reason);
                return 0;
            }

            @Override
            public List<Long> findOriginAsnsWithoutInfo(final int limit) {
                return Collections.emptyList();
            }

            @Override
            public int removeUnusedPathAttributes(final Duration minimumAge) {
                return 0;
            }

            @Override
            public void maintainRouteHistory(final Duration retention, final boolean create) {
            }
        };

        final InterfaceToNodeCache interfaceToNodeCache = mock(InterfaceToNodeCache.class);
        when(interfaceToNodeCache.getFirstNodeId(anyString(), any())).thenReturn(Optional.empty());

        final AdapterDefinition adapterDefinition = mock(AdapterDefinition.class);
        when(adapterDefinition.getFullName()).thenReturn("BMP.BMP-Persisting-Adapter");

        this.adapter = new BmpPersistingAdapter(adapterDefinition, new MetricRegistry(), store, new BmpRouterResolver(interfaceToNodeCache, nodeWithBgpIdentifier(7, "10.0.0.1"), null));
        this.adapter.setMetaDataNodeLookup("requisition:bgpId");
    }

    /** A node that has the BGP identifier in its meta-data, under requisition:bgpId. */
    private static NodeDao nodeWithBgpIdentifier(final int nodeId, final String bgpId) {
        final OnmsMonitoringLocation location = mock(OnmsMonitoringLocation.class);
        when(location.getLocationName()).thenReturn("Default");
        final OnmsIpInterface primary = mock(OnmsIpInterface.class);
        when(primary.getIpAddress()).thenReturn(InetAddressUtils.addr("192.0.2.70"));
        final OnmsNode node = mock(OnmsNode.class);
        when(node.getId()).thenReturn(nodeId);
        when(node.getLocation()).thenReturn(location);
        when(node.getPrimaryInterface()).thenReturn(primary);
        final NodeDao nodeDao = mock(NodeDao.class);
        when(nodeDao.findNodeWithMetaData("requisition", "bgpId", bgpId, true)).thenReturn(Collections.singletonList(node));
        return nodeDao;
    }

    private static Transport.IpAddress address(final String address) {
        final InetAddress inetAddress = InetAddressUtils.addr(address);
        final ByteString bytes = ByteString.copyFrom(inetAddress.getAddress());
        return inetAddress.getAddress().length == 4
                ? Transport.IpAddress.newBuilder().setV4(bytes).build()
                : Transport.IpAddress.newBuilder().setV6(bytes).build();
    }

    private List<BmpRibOperation> receive(final Transport.Message.Builder... messages) {
        final List<TelemetryMessageLogEntry> entries = Arrays.stream(messages).map(message -> {
            final TelemetryMessageLogEntry entry = mock(TelemetryMessageLogEntry.class);
            when(entry.getByteArray()).thenReturn(message.build().toByteArray());
            when(entry.getTimestamp()).thenReturn(1700000000000L);
            return entry;
        }).collect(Collectors.toList());

        final TelemetryMessageLog log = mock(TelemetryMessageLog.class);
        when(log.getLocation()).thenReturn("Default");
        when(log.getSystemId()).thenReturn("minion-1");
        when(log.getSourceAddress()).thenReturn(SOURCE);
        when(log.getMessageList()).thenAnswer(invocation -> entries);

        this.applied.clear();
        this.adapter.handleMessageLog(log);
        return this.applied.stream().flatMap(List::stream).collect(Collectors.toList());
    }

    private static Transport.Peer.Builder peer(final Transport.Peer.PeerFlags.Policy policy) {
        final Transport.Peer.Builder peer = Transport.Peer.newBuilder()
                .setType(Transport.Peer.Type.GLOBAL_INSTANCE)
                .setAddress(address("2001:db8::2"))
                .setAs((int) 4200000001L)
                .setId(address("192.0.2.2"));
        peer.getPeerFlagsBuilder().setPolicy(policy);
        return peer;
    }

    private static Transport.RouteMonitoringPacket.Route route(final String prefix, final int length) {
        return Transport.RouteMonitoringPacket.Route.newBuilder().setPrefix(address(prefix)).setLength(length).build();
    }

    @Test
    public void routesOfAllFamiliesBecomeOneBatch() {
        final Transport.Message.Builder update = Transport.Message.newBuilder().setBgpId(address("10.0.0.1"));
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = update.getRouteMonitoringBuilder()
                .setPeer(peer(Transport.Peer.PeerFlags.Policy.POST_POLICY))
                .addReachables(route("10.1.0.0", 16))
                .addWithdraws(route("10.9.0.0", 16));
        routeMonitoring.addAttributesBuilder().getAsPathBuilder().addSegmentsBuilder()
                .setType(Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_SEQUENCE)
                .addPaths(65002).addPaths((int) 4200000009L);
        routeMonitoring.addAttributesBuilder().getMpReachNrliBuilder().setAfi(2).setSafi(1)
                .setNextHop(address("2001:db8::1"))
                .addAdvertised(route("2001:db8:1::", 48));
        routeMonitoring.addAttributesBuilder().getMpUnreachNrliBuilder().setAfi(1).setSafi(128)
                .addVpnWithdrawn(route("10.2.3.0", 24).toBuilder().setDistinguisher(0x0000FDE800000001L));

        final List<BmpRibOperation> operations = receive(update);

        // One transaction for the log
        assertThat(this.applied, hasSize(1));

        // The router is identified first, by the node its BGP identifier belongs to
        assertThat(operations.get(0), instanceOf(BmpRibOperation.RouterIdentified.class));
        final BmpRibOperation.RouterIdentified identified = (BmpRibOperation.RouterIdentified) operations.get(0);
        assertThat(identified.nodeId, is(7));
        assertThat(identified.systemId, is("minion-1"));

        final List<BmpRibOperation.RouteWithdrawn> withdrawn = operations.stream().filter(BmpRibOperation.RouteWithdrawn.class::isInstance).map(BmpRibOperation.RouteWithdrawn.class::cast).collect(Collectors.toList());
        assertThat(withdrawn.stream().map(w -> w.prefix.getHostAddress() + "/" + w.length).collect(Collectors.toList()), contains("10.9.0.0/16", "10.2.3.0/24"));
        assertThat(withdrawn.get(1).distinguisher, is(0x0000FDE800000001L));

        final List<BmpRibOperation.RouteAnnounced> announced = operations.stream().filter(BmpRibOperation.RouteAnnounced.class::isInstance).map(BmpRibOperation.RouteAnnounced.class::cast).collect(Collectors.toList());
        assertThat(announced, hasSize(2));
        assertThat(announced.get(0).rib, is(BmpRibOperation.RIB_ADJ_IN_POST_POLICY));
        assertThat(announced.get(0).peer.type, is(BmpPeerKey.TYPE_GLOBAL));
        assertThat(announced.get(0).peer.asn, is(4200000001L));
        assertThat(announced.get(0).attributes.asPath, is("65002 4200000009"));
        assertThat(announced.get(0).attributes.asPathAsns, contains(65002L, 4200000009L));
        assertThat(announced.get(0).attributes.originAs, is(4200000009L));
        assertThat(announced.get(0).attributes.nextHop, is(InetAddressUtils.addr("2001:db8::1")));
        assertThat(announced.get(1).attributes.hash, is(announced.get(0).attributes.hash));
    }

    @Test
    public void attributeSetsAreSharedAcrossPeersAndDifferByContent() {
        final Transport.RouteMonitoringPacket.Builder first = Transport.RouteMonitoringPacket.newBuilder().setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY));
        first.addAttributesBuilder().getLocalPrefBuilder().setPreference(100);
        final Transport.RouteMonitoringPacket.Builder other = Transport.RouteMonitoringPacket.newBuilder().setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY).setAddress(address("2001:db8::3")));
        other.addAttributesBuilder().getLocalPrefBuilder().setPreference(100);
        final Transport.RouteMonitoringPacket.Builder different = Transport.RouteMonitoringPacket.newBuilder().setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY));
        different.addAttributesBuilder().getLocalPrefBuilder().setPreference(200);

        assertThat(BmpRibMapper.attributes(first.build()).hash, is(BmpRibMapper.attributes(other.build()).hash));
        assertThat(BmpRibMapper.attributes(first.build()).hash, is(not(BmpRibMapper.attributes(different.build()).hash)));
        assertThat(BmpRibMapper.attributes(first.build()).originAs, is(nullValue()));
    }

    @Test
    public void routerIsIdentifiedOnceUntilItChanges() {
        final Transport.Message.Builder statistics = Transport.Message.newBuilder();
        statistics.getStatisticsReportBuilder().setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY));

        assertThat(receive(statistics), hasSize(1));
        assertThat(receive(statistics), hasSize(0));

        // The BGP identifier becomes known with the first Peer Up, which resolves the node
        final List<BmpRibOperation> operations = receive(statistics.clone().setBgpId(address("10.0.0.1")));
        assertThat(operations, hasSize(1));
        assertThat(((BmpRibOperation.RouterIdentified) operations.get(0)).nodeId, is(7));
    }

    @Test
    public void sessionLifecycle() {
        final Transport.Message.Builder initiation = Transport.Message.newBuilder();
        initiation.getInitiationBuilder().setSysName("router1").addSysDesc("An operating system");
        final Transport.Message.Builder peerUp = Transport.Message.newBuilder();
        peerUp.getPeerUpBuilder().setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY)).setLocalAddress(address("2001:db8::1")).setLocalPort(179)
                .getSendMsgBuilder().setAs(65001).setHoldTime(180).setId(address("10.0.0.1"));
        final Transport.Message.Builder peerDown = Transport.Message.newBuilder();
        peerDown.getPeerDownBuilder().setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY)).getRemoteBgpNotificationBuilder().setCode(6).setSubcode(2);
        final Transport.Message.Builder closed = Transport.Message.newBuilder();
        closed.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.CHANGE);

        final List<BmpRibOperation> operations = receive(initiation, peerUp, peerDown, closed);

        assertThat(operations.stream().map(o -> o.getClass().getSimpleName()).collect(Collectors.toList()),
                contains("RouterIdentified", "RouterConnected", "PeerUp", "PeerDown", "RouterDisconnected"));
        assertThat(((BmpRibOperation.RouterConnected) operations.get(1)).name, is("router1"));
        assertThat(((BmpRibOperation.PeerUp) operations.get(2)).localAsn, is(65001L));
        assertThat(((BmpRibOperation.PeerDown) operations.get(3)).reason, is("Closed by the peer with a notification: Administrative shutdown (6/2)"));
        assertThat(((BmpRibOperation.RouterDisconnected) operations.get(4)).reason, is("Connection closed"));
    }

    @Test
    public void listenerStartDisconnectsItsRouters() {
        final Transport.Message.Builder started = Transport.Message.newBuilder();
        started.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.STARTED);
        receive(started);

        assertThat(this.disconnected, contains("minion-1 [] Listener started"));
    }

    @Test
    public void messagesAreAnnouncedByTheirSession() {
        final Transport.Message.Builder initiation = Transport.Message.newBuilder().setSession(1000);
        initiation.getInitiationBuilder().setSysName("router1");
        final Transport.Message.Builder update = Transport.Message.newBuilder().setSession(1000);
        update.getRouteMonitoringBuilder().setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY)).addWithdraws(route("10.9.0.0", 16));

        final List<BmpRibOperation> operations = receive(initiation, update);

        assertThat(operations.stream().map(o -> o.getClass().getSimpleName()).collect(Collectors.toList()),
                contains("RouterSession", "RouterIdentified", "RouterConnected", "RouteWithdrawn"));
        assertThat(((BmpRibOperation.RouterSession) operations.get(0)).session, is(1000L));
    }

    @Test
    public void endOfASessionIsAnnouncedByItsSession() {
        final Transport.Message.Builder closed = Transport.Message.newBuilder().setSession(1000);
        closed.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.CHANGE);

        assertThat(receive(closed).stream().map(o -> o.getClass().getSimpleName()).collect(Collectors.toList()),
                contains("RouterSession", "RouterDisconnected"));
    }

    @Test
    public void periodicHeartbeatCatchesUpOnSessionsThatEnded() {
        final Transport.Message.Builder periodic = Transport.Message.newBuilder();
        periodic.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.PERIODIC).addRouters(address("192.0.2.1"));
        receive(periodic);

        assertThat(this.disconnected, contains("minion-1 [/192.0.2.1] Connection closed"));
    }

    @Test
    public void messageOfAMinionOfAnEarlierReleaseIsRead() throws Exception {
        // As such a Minion writes it: field 4 of the peer flags set for Adj-RIB-Out, no session,
        // and a route without its address family
        final Transport.Message.Builder update = Transport.Message.newBuilder();
        final Transport.Peer.Builder peer = peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY);
        peer.setPeerFlags(Transport.Peer.PeerFlags.parseFrom(new byte[]{0x20, 0x01}));
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = update.getRouteMonitoringBuilder().setPeer(peer);
        routeMonitoring.addAttributesBuilder().getMpReachNrliBuilder().setAfi(2).addAdvertised(route("2001:db8::", 32));

        final List<BmpRibOperation> operations = receive(update);

        assertThat(operations.stream().anyMatch(o -> o instanceof BmpRibOperation.RouterSession), is(false));
        final BmpRibOperation.RouteAnnounced announced = (BmpRibOperation.RouteAnnounced) operations.get(operations.size() - 1);
        assertThat(announced.rib, is(BmpRibOperation.RIB_ADJ_OUT_PRE_POLICY));
        assertThat(announced.safi, is(BmpRibOperation.SAFI_UNICAST));
    }

    @Test
    public void aPrefixInTwoAddressFamiliesIsTwoRoutes() {
        final Transport.Message.Builder update = Transport.Message.newBuilder();
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = update.getRouteMonitoringBuilder()
                .setPeer(peer(Transport.Peer.PeerFlags.Policy.PRE_POLICY))
                .addReachables(route("10.0.0.1", 32));
        routeMonitoring.addAttributesBuilder().getMpReachNrliBuilder().setAfi(1).setSafi(4)
                .addAdvertised(Transport.RouteMonitoringPacket.Route.newBuilder().setPrefix(address("10.0.0.1")).setLength(32).setLabels("16001"));
        routeMonitoring.addAttributesBuilder().getMpUnreachNrliBuilder().setAfi(1).setSafi(4).addWithdrawn(route("10.0.0.2", 32));

        final List<BmpRibOperation> operations = receive(update);

        assertThat(operations.stream().filter(o -> o instanceof BmpRibOperation.RouteAnnounced)
                .map(o -> ((BmpRibOperation.RouteAnnounced) o).safi).collect(Collectors.toList()), contains(1, 4));
        assertThat(operations.stream().filter(o -> o instanceof BmpRibOperation.RouteWithdrawn)
                .map(o -> ((BmpRibOperation.RouteWithdrawn) o).safi).collect(Collectors.toList()), contains(4));
    }
}
