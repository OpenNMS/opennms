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
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.BmpMessageHandler;
import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.Context;
import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.proto.Message;
import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.proto.Type;
import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.proto.records.BaseAttribute;
import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.proto.records.L3VpnPrefix;
import org.opennms.netmgt.telemetry.protocols.bmp.adapter.openbmp.proto.records.UnicastPrefix;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.google.protobuf.ByteString;

public class BmpRouteMappingTest {

    private static final Context CONTEXT = new Context("admin", "collector", "router", Instant.EPOCH,
            InetAddressUtils.addr("192.0.2.1"), 40000, "Default");

    private static Transport.IpAddress address(final String address) {
        final InetAddress inetAddress = InetAddressUtils.addr(address);
        final ByteString bytes = ByteString.copyFrom(inetAddress.getAddress());
        return inetAddress.getAddress().length == 4
                ? Transport.IpAddress.newBuilder().setV4(bytes).build()
                : Transport.IpAddress.newBuilder().setV6(bytes).build();
    }

    private static Transport.RouteMonitoringPacket.Route route(final String prefix, final int length) {
        return Transport.RouteMonitoringPacket.Route.newBuilder()
                .setPrefix(address(prefix))
                .setLength(length)
                .build();
    }

    private static Transport.Peer.Builder peer() {
        final Transport.Peer.Builder peer = Transport.Peer.newBuilder()
                .setType(Transport.Peer.Type.GLOBAL_INSTANCE)
                .setAddress(address("2001:db8::2"))
                .setAs(65002)
                .setId(address("192.0.2.2"));
        peer.getPeerFlagsBuilder().setAdjIn(true);
        return peer;
    }

    private static List<Message> map(final Transport.RouteMonitoringPacket.Builder routeMonitoring) {
        final List<Message> messages = new ArrayList<>();
        final BmpMessageHandler handler = new BmpMessageHandler() {
            @Override
            public void handle(final Message message, final Context context) {
                messages.add(message);
            }

            @Override
            public void close() {
            }
        };
        BmpAdapterCommon.handleRouteMonitoringMessage(handler, Transport.Message.getDefaultInstance(), routeMonitoring.build(), CONTEXT, new AtomicLong());
        return messages;
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> records(final List<Message> messages, final Type type) {
        return messages.stream()
                .filter(m -> m.getType() == type)
                .flatMap(m -> m.getRecords().stream())
                .map(r -> (T) r)
                .collect(Collectors.toList());
    }

    @Test
    public void ipv6OnlyUpdateIsMapped() {
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = Transport.RouteMonitoringPacket.newBuilder()
                .setPeer(peer());
        routeMonitoring.addAttributesBuilder().getAsPathBuilder().addSegmentsBuilder()
                .setType(Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_SEQUENCE)
                .addPaths(65002)
                .addPaths((int) 4200000001L);
        routeMonitoring.addAttributesBuilder().getMpReachNrliBuilder()
                .setAfi(2).setSafi(1)
                .setNextHop(address("2001:db8::1"))
                .addAdvertised(route("2001:db8:1::", 48));

        final List<Message> messages = map(routeMonitoring);

        final List<BaseAttribute> baseAttributes = records(messages, Type.BASE_ATTRIBUTE);
        assertThat(baseAttributes, hasSize(1));
        assertThat(baseAttributes.get(0).nextHop, is(InetAddressUtils.addr("2001:db8::1")));
        assertThat(baseAttributes.get(0).asPath.trim(), is("65002 4200000001"));
        assertThat(baseAttributes.get(0).originAs, is(4200000001L));

        final List<UnicastPrefix> prefixes = records(messages, Type.UNICAST_PREFIX);
        assertThat(prefixes, hasSize(1));
        assertThat(prefixes.get(0).action, is(UnicastPrefix.Action.ADD));
        assertThat(prefixes.get(0).prefix, is(InetAddressUtils.addr("2001:db8:1::")));
        assertThat(prefixes.get(0).baseAttrHash, is(baseAttributes.get(0).hash));
    }

    @Test
    public void multiprotocolWithdrawIsMapped() {
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = Transport.RouteMonitoringPacket.newBuilder()
                .setPeer(peer());
        routeMonitoring.addAttributesBuilder().getMpUnreachNrliBuilder()
                .setAfi(2).setSafi(1)
                .addWithdrawn(route("2001:db8:1::", 48));

        final List<Message> messages = map(routeMonitoring);

        assertThat(records(messages, Type.BASE_ATTRIBUTE), hasSize(0));
        final List<UnicastPrefix> prefixes = records(messages, Type.UNICAST_PREFIX);
        assertThat(prefixes, hasSize(1));
        assertThat(prefixes.get(0).action, is(UnicastPrefix.Action.DELETE));
        assertThat(prefixes.get(0).baseAttrHash, is(nullValue()));
    }

    @Test
    public void vpnRoutesBecomeL3VpnRecords() {
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = Transport.RouteMonitoringPacket.newBuilder()
                .setPeer(peer());
        routeMonitoring.addAttributesBuilder().getMpReachNrliBuilder()
                .setAfi(1).setSafi(128)
                .setNextHop(address("192.0.2.1"))
                .addVpnAdvertised(route("10.2.3.0", 24).toBuilder().setLabels("100").setDistinguisher(0x0000FDE800000001L))
                .addVpnAdvertised(route("10.2.3.0", 24).toBuilder().setLabels("100").setDistinguisher(0x0000FDE800000002L));

        final List<Message> messages = map(routeMonitoring);

        assertThat(records(messages, Type.UNICAST_PREFIX), hasSize(0));
        final List<L3VpnPrefix> prefixes = records(messages, Type.L3VPN);
        assertThat(prefixes.stream().map(p -> p.vpnRd).collect(Collectors.toList()), contains("65000:1", "65000:2"));
        // The same prefix in two VPNs is two routes
        assertThat(prefixes.get(0).hash, is(not(prefixes.get(1).hash)));
    }

    @Test
    public void l3VpnRecordFollowsTheOpenBmpFieldOrder() {
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = Transport.RouteMonitoringPacket.newBuilder()
                .setPeer(peer());
        routeMonitoring.addAttributesBuilder().getLargeCommunitiesBuilder().addLargeCommunitiesBuilder()
                .setGlobalAdministrator(65000).setLocalDataPart1(1).setLocalDataPart2(2);
        routeMonitoring.addAttributesBuilder().getMpReachNrliBuilder()
                .setAfi(1).setSafi(128)
                .setNextHop(address("192.0.2.1"))
                .addVpnAdvertised(route("10.2.3.0", 24).toBuilder().setLabels("100").setDistinguisher(0x0000FDE800000001L));

        final Message message = map(routeMonitoring).stream().filter(m -> m.getType() == Type.L3VPN).findFirst().get();
        final StringBuffer buffer = new StringBuffer();
        message.serialize(buffer);

        final String[] parts = buffer.toString().split("\n\n", 2);
        assertThat(parts[0].contains("T: l3vpn"), is(true));

        // 34 fields: those of a unicast prefix up to isAdjIn, the distinguisher, its type, the large communities
        final String[] fields = parts[1].split("\n")[0].split("\t", -1);
        assertThat(fields.length, is(34));
        assertThat(fields[10], is("10.2.3.0"));
        assertThat(fields[28], is("100"));
        assertThat(fields[31], is("65000:1"));
        assertThat(fields[32], is("0"));
        assertThat(fields[33], is("65000:1:2"));
    }

    @Test
    public void ribViewsOfAPeerDoNotCollide() {
        final Transport.RouteMonitoringPacket.Builder prePolicy = Transport.RouteMonitoringPacket.newBuilder()
                .setPeer(peer())
                .addReachables(route("10.1.0.0", 16));
        final Transport.Peer.Builder postPolicyPeer = peer();
        postPolicyPeer.getPeerFlagsBuilder().setPolicy(Transport.Peer.PeerFlags.Policy.POST_POLICY);
        final Transport.RouteMonitoringPacket.Builder postPolicy = Transport.RouteMonitoringPacket.newBuilder()
                .setPeer(postPolicyPeer)
                .addReachables(route("10.1.0.0", 16));

        final UnicastPrefix pre = BmpRouteMappingTest.<UnicastPrefix>records(map(prePolicy), Type.UNICAST_PREFIX).get(0);
        final UnicastPrefix post = BmpRouteMappingTest.<UnicastPrefix>records(map(postPolicy), Type.UNICAST_PREFIX).get(0);

        assertThat(pre.peerHash, is(post.peerHash));
        assertThat(pre.hash, is(not(post.hash)));
    }

    @Test
    public void locRibPeerHasNoAddress() {
        final Transport.Peer.Builder locRib = Transport.Peer.newBuilder()
                .setType(Transport.Peer.Type.LOC_RIB_INSTANCE)
                .setAs(65001)
                .setId(address("10.0.0.1"));
        locRib.getLocRibFlagsBuilder();
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = Transport.RouteMonitoringPacket.newBuilder()
                .setPeer(locRib)
                .addReachables(route("10.1.0.0", 16));

        final UnicastPrefix prefix = BmpRouteMappingTest.<UnicastPrefix>records(map(routeMonitoring), Type.UNICAST_PREFIX).get(0);
        assertThat(prefix.peerIp, is(InetAddressUtils.addr("0.0.0.0")));
        assertThat(prefix.locRib, is(true));
    }

    @Test
    public void distinguisherFormats() {
        assertThat(BmpAdapterCommon.distinguisher(0x0000FDE800000001L), is("65000:1"));
        assertThat(BmpAdapterCommon.distinguisher(0x0001C00002010064L), is("192.0.2.1:100"));
        assertThat(BmpAdapterCommon.distinguisher(0x0002FA56EA000064L), is("4200000000:100"));
    }
}
