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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.events.api.EventForwarder;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.monitoringLocations.OnmsMonitoringLocation;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;
import org.opennms.netmgt.xml.event.Event;

import com.codahale.metrics.MetricRegistry;
import com.google.protobuf.ByteString;
import com.google.protobuf.Empty;

public class BmpPeerStatusAdapterTest {
    private static final String SOURCE = "192.0.2.1";

    private final List<Event> events = new ArrayList<>();
    private BmpPeerStatusAdapter adapter;

    @Before
    public void setUp() {
        final InterfaceToNodeCache interfaceToNodeCache = mock(InterfaceToNodeCache.class);
        when(interfaceToNodeCache.getFirstNodeId(anyString(), any())).thenReturn(Optional.empty());
        when(interfaceToNodeCache.getFirstNodeId("Default", InetAddressUtils.addr(SOURCE))).thenReturn(Optional.of(1));

        final EventForwarder eventForwarder = mock(EventForwarder.class);
        doAnswer(invocation -> this.events.add(invocation.getArgument(0))).when(eventForwarder).sendNow(any(Event.class));

        final AdapterDefinition adapterDefinition = mock(AdapterDefinition.class);
        when(adapterDefinition.getFullName()).thenReturn("BMP.BMP-Peer-Status-Adapter");

        this.adapter = new BmpPeerStatusAdapter(adapterDefinition, interfaceToNodeCache, eventForwarder, new MetricRegistry(), nodeWithBgpIdentifier(7, "10.0.0.7"), null);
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

    private void receive(final Transport.Message.Builder message) {
        receive(message, SOURCE);
    }

    private void receive(final Transport.Message.Builder message, final String source) {
        final TelemetryMessageLogEntry entry = mock(TelemetryMessageLogEntry.class);
        when(entry.getByteArray()).thenReturn(message.build().toByteArray());
        when(entry.getTimestamp()).thenReturn(1700000000000L);

        final TelemetryMessageLog log = mock(TelemetryMessageLog.class);
        when(log.getLocation()).thenReturn("Default");
        when(log.getSourceAddress()).thenReturn(source);

        this.adapter.handleMessage(entry, log);
    }

    private static Transport.Peer.Builder peer() {
        return Transport.Peer.newBuilder()
                .setType(Transport.Peer.Type.RD_INSTANCE)
                .setDistinguisher(0x0000FDE800000001L)
                .setAddress(address("192.0.2.2"))
                .setAs((int) 4200000001L)
                .setId(address("192.0.2.2"));
    }

    private static String parm(final Event event, final String name) {
        return event.getParm(name).getValue().getContent();
    }

    @Test
    public void peerDownCarriesADecodedReason() {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        message.getPeerDownBuilder().setPeer(peer()).getRemoteBgpNotificationBuilder().setCode(6).setSubcode(2);
        receive(message);

        assertThat(this.events, hasSize(1));
        final Event event = this.events.get(0);
        assertThat(event.getUei(), is(EventConstants.BMP_PEER_DOWN));
        assertThat(event.getNodeid(), is(1L));
        assertThat(parm(event, "error"), containsString("Administrative shutdown"));
        assertThat(parm(event, "as"), is("4200000001"));
        assertThat(parm(event, "distinguisher"), is("65000:1"));
        assertThat(parm(event, "instance"), is("192.0.2.2_65000_1"));
    }

    @Test
    public void peerDeconfiguredHasAReason() {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        message.getPeerDownBuilder().setPeer(peer()).setPeerDeconfigured(Empty.getDefaultInstance());
        receive(message);

        assertThat(parm(this.events.get(0), "error"), is("The router no longer monitors the peer"));
    }

    @Test
    public void locRibPeerUp() {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        message.getPeerUpBuilder().setTableName("default").getPeerBuilder()
                .setType(Transport.Peer.Type.LOC_RIB_INSTANCE)
                .setAs(65001)
                .setId(address("10.0.0.1"));
        receive(message);

        assertThat(this.events.get(0).getUei(), is(EventConstants.BMP_PEER_UP));
        assertThat(parm(this.events.get(0), "instance"), is("loc-rib"));
        assertThat(parm(this.events.get(0), "distinguisher"), is(""));
    }

    @Test
    public void lostSessionIsReported() {
        // The listener still has another router connected, but not this one
        final Transport.Message.Builder closed = Transport.Message.newBuilder();
        closed.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.CHANGE).addRouters(address("192.0.2.99"));
        receive(closed);

        assertThat(this.events, hasSize(1));
        assertThat(this.events.get(0).getUei(), is(EventConstants.BMP_ROUTER_DOWN));
        assertThat(parm(this.events.get(0), "reason"), is("Connection closed"));
    }

    @Test
    public void openedSessionIsNotReportedAsLost() {
        final Transport.Message.Builder opened = Transport.Message.newBuilder();
        opened.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.CHANGE).addRouters(address(SOURCE));
        receive(opened);

        assertThat(this.events, is(empty()));
    }

    @Test
    public void initiationAndTermination() {
        final Transport.Message.Builder initiation = Transport.Message.newBuilder();
        initiation.getInitiationBuilder().setSysName("router1");
        receive(initiation);

        final Transport.Message.Builder termination = Transport.Message.newBuilder();
        termination.getTerminationBuilder().setReason(2);
        receive(termination);

        assertThat(this.events, hasSize(2));
        assertThat(this.events.get(0).getUei(), is(EventConstants.BMP_ROUTER_UP));
        assertThat(this.events.get(1).getUei(), is(EventConstants.BMP_ROUTER_DOWN));
        assertThat(parm(this.events.get(1), "reason"), containsString("out of resources"));
    }

    @Test
    public void sessionEndIsReportedOnce() {
        final Transport.Message.Builder initiation = Transport.Message.newBuilder();
        initiation.getInitiationBuilder().setSysName("router1");
        receive(initiation);

        final Transport.Message.Builder termination = Transport.Message.newBuilder();
        termination.getTerminationBuilder().setReason(0);
        receive(termination);

        // The listener reports the closed connection after the router announced the end itself
        final Transport.Message.Builder closed = Transport.Message.newBuilder();
        closed.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.CHANGE);
        receive(closed);

        assertThat(this.events.stream().map(Event::getUei).collect(java.util.stream.Collectors.toList()),
                is(java.util.Arrays.asList(EventConstants.BMP_ROUTER_UP, EventConstants.BMP_ROUTER_DOWN)));
        assertThat(parm(this.events.get(1), "reason"), containsString("administratively closed"));
    }

    @Test
    public void routerKnownByItsBgpIdentifierOnly() {
        final String source = "198.51.100.9";

        // Nothing tells which node this is yet
        final Transport.Message.Builder initiation = Transport.Message.newBuilder();
        initiation.getInitiationBuilder().setSysName("router7");
        receive(initiation, source);
        assertThat(this.events, is(empty()));

        // From the first Peer Up on, messages carry the BGP identifier of the router
        final Transport.Message.Builder peerUp = Transport.Message.newBuilder().setBgpId(address("10.0.0.7"));
        peerUp.getPeerUpBuilder().setPeer(peer());
        receive(peerUp, source);

        assertThat(this.events, hasSize(2));
        assertThat(this.events.get(0).getUei(), is(EventConstants.BMP_ROUTER_UP));
        assertThat(this.events.get(0).getNodeid(), is(7L));
        assertThat(parm(this.events.get(0), "sysName"), is("router7"));
        assertThat(this.events.get(1).getUei(), is(EventConstants.BMP_PEER_UP));

        // The loss of the connection is reported without the identifier
        final Transport.Message.Builder closed = Transport.Message.newBuilder();
        closed.getHeartbeatBuilder().setMode(Transport.Heartbeat.Mode.CHANGE);
        receive(closed, source);

        assertThat(this.events, hasSize(3));
        assertThat(this.events.get(2).getUei(), is(EventConstants.BMP_ROUTER_DOWN));
        assertThat(this.events.get(2).getNodeid(), is(7L));

        // And so is the start of the next session
        receive(initiation, source);
        assertThat(this.events, hasSize(4));
        assertThat(this.events.get(3).getUei(), is(EventConstants.BMP_ROUTER_UP));
        assertThat(this.events.get(3).getNodeid(), is(7L));
    }

    private static Transport.Message.Builder heartbeat(final Transport.Heartbeat.Mode mode, final long session, final String... routers) {
        final Transport.Message.Builder message = Transport.Message.newBuilder().setSession(session);
        message.getHeartbeatBuilder().setMode(mode);
        Arrays.stream(routers).forEach(router -> message.getHeartbeatBuilder().addRouters(address(router)));
        return message;
    }

    private void connect(final long session) {
        final Transport.Message.Builder initiation = Transport.Message.newBuilder().setSession(session);
        initiation.getInitiationBuilder().setSysName("router1");
        receive(initiation);
        this.events.clear();
    }

    @Test
    public void listenerThatStartsHasLostItsRouters() {
        connect(1000);
        receive(heartbeat(Transport.Heartbeat.Mode.STARTED, 0), "0.0.0.0");

        assertThat(this.events, hasSize(1));
        assertThat(this.events.get(0).getUei(), is(EventConstants.BMP_ROUTER_DOWN));
        assertThat(parm(this.events.get(0), "reason"), is("Listener started"));
        assertThat(parm(this.events.get(0), "sourceAddress"), is(SOURCE));
    }

    @Test
    public void periodicHeartbeatCatchesUpOnASessionThatEnded() {
        connect(1000);

        // Still connected
        receive(heartbeat(Transport.Heartbeat.Mode.PERIODIC, 0, SOURCE), "0.0.0.0");
        assertThat(this.events, hasSize(0));

        receive(heartbeat(Transport.Heartbeat.Mode.PERIODIC, 0), "0.0.0.0");
        assertThat(this.events, hasSize(1));
        assertThat(this.events.get(0).getUei(), is(EventConstants.BMP_ROUTER_DOWN));

        // Told once
        receive(heartbeat(Transport.Heartbeat.Mode.PERIODIC, 0), "0.0.0.0");
        assertThat(this.events, hasSize(1));
    }

    @Test
    public void periodicHeartbeatLeavesASessionAloneThatBeganAfterIt() {
        // The heartbeat is of 1700000000000, as every message of this test
        connect(1700000000001L);
        receive(heartbeat(Transport.Heartbeat.Mode.PERIODIC, 0), "0.0.0.0");

        assertThat(this.events, hasSize(0));
    }

    @Test
    public void endOfAnEarlierSessionIsNotTheEndOfTheCurrentOne() {
        connect(2000);
        receive(heartbeat(Transport.Heartbeat.Mode.CHANGE, 1000));
        assertThat(this.events, hasSize(0));

        receive(heartbeat(Transport.Heartbeat.Mode.CHANGE, 2000));
        assertThat(this.events, hasSize(1));
        assertThat(this.events.get(0).getUei(), is(EventConstants.BMP_ROUTER_DOWN));
    }
}
