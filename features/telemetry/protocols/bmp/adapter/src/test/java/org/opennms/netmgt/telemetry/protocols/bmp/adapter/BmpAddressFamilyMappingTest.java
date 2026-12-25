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
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterKey;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.google.protobuf.ByteString;

/**
 * What is stored of the address families that are not made of prefixes.
 */
public class BmpAddressFamilyMappingTest {
    private static final BmpRouterKey ROUTER = new BmpRouterKey("Default", InetAddressUtils.addr("192.0.2.1"));

    private static Transport.IpAddress address(final String address) {
        final InetAddress inetAddress = InetAddressUtils.addr(address);
        final ByteString bytes = ByteString.copyFrom(inetAddress.getAddress());
        return inetAddress.getAddress().length == 4
                ? Transport.IpAddress.newBuilder().setV4(bytes).build()
                : Transport.IpAddress.newBuilder().setV6(bytes).build();
    }

    private static ByteString bytes(final int... values) {
        final byte[] bytes = new byte[values.length];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return ByteString.copyFrom(bytes);
    }

    private static Transport.RouteMonitoringPacket.Builder update() {
        final Transport.RouteMonitoringPacket.Builder update = Transport.RouteMonitoringPacket.newBuilder();
        update.getPeerBuilder()
                .setType(Transport.Peer.Type.GLOBAL_INSTANCE)
                .setAddress(address("192.0.2.2"))
                .setAs(65002)
                .getPeerFlagsBuilder().setAdjIn(true);
        update.addAttributesBuilder().getLocalPrefBuilder().setPreference(100);
        return update;
    }

    private static List<BmpRibOperation> map(final Transport.RouteMonitoringPacket.Builder update) {
        final List<BmpRibOperation> operations = new ArrayList<>();
        BmpRibMapper.map(Transport.Message.newBuilder().setRouteMonitoring(update).build(), ROUTER, "system", Instant.EPOCH, operations);
        return operations;
    }

    private static Transport.RouteMonitoringPacket.EvpnRoute.Builder macRoute() {
        return Transport.RouteMonitoringPacket.EvpnRoute.newBuilder()
                .setRouteType(2)
                .setDistinguisher(0x0000FDE800000064L)
                .setEsi(ByteString.copyFrom(new byte[10]))
                .setMac(bytes(0x00, 0x1b, 0x21, 0x3c, 0x4d, 0x5e))
                .setAddress(address("10.1.1.5"))
                .addLabels(10100)
                .addLabels(50000)
                .setKey(bytes(2, 1));
    }

    @Test
    public void evpnRouteOverVxlan() {
        final Transport.RouteMonitoringPacket.Builder update = update();
        update.addAttributesBuilder().getExtendedCommunitiesBuilder().addExtendedCommunitiesBuilder().setType("encap").setValue("8");
        update.addAttributesBuilder().getMpReachNrliBuilder().setAfi(25).setSafi(70).setNextHop(address("192.0.2.9")).addEvpnAdvertised(macRoute());

        final List<BmpRibOperation> operations = map(update);
        assertThat(operations, hasSize(1));

        final BmpRibOperation.NlriAnnounced route = (BmpRibOperation.NlriAnnounced) operations.get(0);
        assertThat(route.family, is("evpn"));
        assertThat(route.key, is(new byte[]{2, 1}));
        assertThat(route.rib, is(BmpRibOperation.RIB_ADJ_IN_PRE_POLICY));
        assertThat(route.attributes.nextHop, is(InetAddressUtils.addr("192.0.2.9")));
        assertThat(route.attributes.localPref, is(100L));
        assertThat(route.data.get("typeName"), is("mac-ip"));
        assertThat(route.data.get("rd"), is("65000:100"));
        assertThat(route.data.get("esi"), is(nullValue()));
        assertThat(route.data.get("mac"), is("00:1b:21:3c:4d:5e"));
        assertThat(route.data.get("ip"), is("10.1.1.5"));
        assertThat(route.data.get("encapsulation"), is("vxlan"));
        assertThat(route.data.get("vni"), is(10100));
        assertThat(route.data.get("l3vni"), is(50000));
    }

    @Test
    public void evpnRouteOverMplsAndItsWithdrawal() {
        final Transport.RouteMonitoringPacket.Builder update = update();
        update.addAttributesBuilder().getMpReachNrliBuilder().setAfi(25).setSafi(70).addEvpnAdvertised(macRoute().clearLabels().addLabels(1000 << 4 | 1));
        update.addAttributesBuilder().getMpUnreachNrliBuilder().setAfi(25).setSafi(70).addEvpnWithdrawn(macRoute().setKey(bytes(2, 9)));

        final List<BmpRibOperation> operations = map(update);
        assertThat(operations, hasSize(2));

        // Withdrawals come first, as in the message
        assertThat(operations.get(0), instanceOf(BmpRibOperation.NlriWithdrawn.class));
        assertThat(((BmpRibOperation.NlriWithdrawn) operations.get(0)).key, is(new byte[]{2, 9}));

        final BmpRibOperation.NlriAnnounced route = (BmpRibOperation.NlriAnnounced) operations.get(1);
        assertThat(route.data.get("label"), is(1000));
        assertThat(route.data.get("vni"), is(nullValue()));
    }

    @Test
    public void evpnRouteOverMplsInGreHasLabels() {
        final Transport.RouteMonitoringPacket.Builder update = update();
        update.addAttributesBuilder().getExtendedCommunitiesBuilder().addExtendedCommunitiesBuilder().setType("encap").setValue("11");
        update.addAttributesBuilder().getMpReachNrliBuilder().setAfi(25).setSafi(70).addEvpnAdvertised(macRoute().clearLabels().addLabels(1000 << 4 | 1));

        final BmpRibOperation.NlriAnnounced route = (BmpRibOperation.NlriAnnounced) map(update).get(0);
        assertThat(route.data.get("encapsulation"), is("mpls-gre"));
        assertThat(route.data.get("label"), is(1000));
        assertThat(route.data.get("vni"), is(nullValue()));
    }

    @Test
    public void evpnPrefixRoute() {
        final Transport.RouteMonitoringPacket.Builder update = update();
        update.addAttributesBuilder().getExtendedCommunitiesBuilder().addExtendedCommunitiesBuilder().setType("encap").setValue("8");
        update.addAttributesBuilder().getMpReachNrliBuilder().setAfi(25).setSafi(70).addEvpnAdvertised(
                Transport.RouteMonitoringPacket.EvpnRoute.newBuilder().setRouteType(5).setAddress(address("10.9.8.0")).setLength(24)
                        .setGateway(address("0.0.0.0")).addLabels(5000).setKey(bytes(5)));

        final BmpRibOperation.NlriAnnounced route = (BmpRibOperation.NlriAnnounced) map(update).get(0);
        assertThat(route.data.get("typeName"), is("ip-prefix"));
        assertThat(route.data.get("prefix"), is("10.9.8.0/24"));
        assertThat(route.data.get("l3vni"), is(5000));
    }

    private static Transport.RouteMonitoringPacket.LinkStateNlri.NodeDescriptor.Builder isisNode(final int id) {
        return Transport.RouteMonitoringPacket.LinkStateNlri.NodeDescriptor.newBuilder().setAsn(65000).setIgpRouterId(bytes(0, 0, 0, 0, 0, id));
    }

    @Test
    public void linkStateNodeLinkAndPrefix() {
        final Transport.RouteMonitoringPacket.Builder update = update();
        update.addAttributesBuilder().getLinkStateBuilder()
                .setNodeName("pe1")
                .setLocalRouterId(address("10.0.0.1"))
                .setRemoteRouterId(address("10.0.0.2"))
                .setIgpMetric(10)
                .setMaxLinkBandwidth(125_000_000f)
                .addSrlg(100).addSrlg(200)
                .setPrefixMetric(30)
                .addPrefixSid(101)
                .setSrgbBase(16000).setSrgbRange(8000);
        update.addAttributesBuilder().getMpReachNrliBuilder().setAfi(16388).setSafi(71)
                .addLinkStateAdvertised(Transport.RouteMonitoringPacket.LinkStateNlri.newBuilder().setType(1).setProtocol(2)
                        .setLocalNode(isisNode(1)).setKey(bytes(1)))
                .addLinkStateAdvertised(Transport.RouteMonitoringPacket.LinkStateNlri.newBuilder().setType(2).setProtocol(2)
                        .setLocalNode(isisNode(1)).setRemoteNode(isisNode(2))
                        .setInterfaceAddress(address("10.1.2.1")).setNeighborAddress(address("10.1.2.2")).setKey(bytes(2)))
                .addLinkStateAdvertised(Transport.RouteMonitoringPacket.LinkStateNlri.newBuilder().setType(3).setProtocol(3)
                        .setLocalNode(Transport.RouteMonitoringPacket.LinkStateNlri.NodeDescriptor.newBuilder().setOspfAreaId(0).setIgpRouterId(bytes(10, 0, 0, 1)))
                        .setPrefix(address("10.20.30.0")).setLength(24).setKey(bytes(3)));

        final List<BmpRibOperation> operations = map(update);
        assertThat(operations, hasSize(3));

        final BmpRibOperation.NlriAnnounced node = (BmpRibOperation.NlriAnnounced) operations.get(0);
        assertThat(node.family, is("ls-node"));
        assertThat(node.data.get("protocol"), is("isis-l2"));
        assertThat(node.data.get("asn"), is(65000L));
        assertThat(node.data.get("igpRouterId"), is("0000.0000.0001"));
        assertThat(node.data.get("name"), is("pe1"));
        assertThat(node.data.get("routerId"), is("10.0.0.1"));
        assertThat(node.data.get("srgbBase"), is(16000L));

        final BmpRibOperation.NlriAnnounced link = (BmpRibOperation.NlriAnnounced) operations.get(1);
        assertThat(link.family, is("ls-link"));
        assertThat(link.data.get("localIgpRouterId"), is("0000.0000.0001"));
        assertThat(link.data.get("remoteIgpRouterId"), is("0000.0000.0002"));
        assertThat(link.data.get("interfaceAddress"), is("10.1.2.1"));
        assertThat(link.data.get("neighborAddress"), is("10.1.2.2"));
        assertThat(link.data.get("igpMetric"), is(10L));
        assertThat(link.data.get("maxBandwidth"), is(1_000_000_000L));
        assertThat(link.data.get("srlg"), is("100 200"));

        final BmpRibOperation.NlriAnnounced prefix = (BmpRibOperation.NlriAnnounced) operations.get(2);
        assertThat(prefix.family, is("ls-prefix"));
        assertThat(prefix.data.get("protocol"), is("ospfv2"));
        assertThat(prefix.data.get("igpRouterId"), is("10.0.0.1"));
        assertThat(prefix.data.get("ospfAreaId"), is("0.0.0.0"));
        assertThat(prefix.data.get("prefix"), is("10.20.30.0/24"));
        assertThat(prefix.data.get("metric"), is(30L));
        assertThat(prefix.data.get("prefixSids"), is("101"));
    }

    @Test
    public void routerIdentifiersAsTheProtocolsWriteThem() {
        assertThat(BmpLinkStateFamily.igpRouterId(bytes(0x19, 0x21, 0x68, 0x00, 0x10, 0x01)), is("1921.6800.1001"));
        assertThat(BmpLinkStateFamily.igpRouterId(bytes(0x19, 0x21, 0x68, 0x00, 0x10, 0x01, 0x02)), is("1921.6800.1001.02"));
        assertThat(BmpLinkStateFamily.igpRouterId(bytes(10, 0, 0, 1, 10, 1, 2, 2)), is("10.0.0.1:10.1.2.2"));
    }
}
