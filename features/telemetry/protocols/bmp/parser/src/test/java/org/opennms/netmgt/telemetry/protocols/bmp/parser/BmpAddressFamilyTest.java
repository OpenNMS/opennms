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
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.ATTR_MP_REACH;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.ATTR_MP_UNREACH;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.attr;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.buf;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.ip;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.none;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.u16;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.u24;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.u32;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.u64;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpWireFormatTest.attribute;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpWireFormatTest.globalPeer;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpWireFormatTest.update;

import java.nio.charset.StandardCharsets;

import org.junit.Test;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.UpdatePacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.EvpnRoute;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.LinkState;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.LinkStateNlri;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.MultiprotocolReachableNlri;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.MultiprotocolUnreachableNlri;

import io.netty.buffer.ByteBuf;

/**
 * The address families that are not prefixes: EVPN (RFC 7432, RFC 9136) and BGP-LS (RFC 9552, RFC 9085).
 */
public class BmpAddressFamilyTest {
    private static final int ATTR_LINK_STATE = 29;

    private static final long RD = 0x0000FDE800000064L; // 65000:100
    private static final byte[] ESI = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9};
    private static final byte[] NO_ESI = new byte[10];
    private static final byte[] MAC = {0x00, 0x1b, 0x21, 0x3c, 0x4d, 0x5e};

    private static ByteBuf evpn(final int type, final ByteBuf value) {
        return buf(type, value.readableBytes(), value);
    }

    private static MultiprotocolReachableNlri evpnReach(final ByteBuf... routes) throws Exception {
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(25), buf(70, 4, ip("192.0.2.1"), 0), buf((Object[]) routes))),
                none()));
        return attribute(update, MultiprotocolReachableNlri.class);
    }

    @Test
    public void evpnMacIpRoute() throws Exception {
        final MultiprotocolReachableNlri mpReach = evpnReach(
                evpn(2, buf(u64(RD), NO_ESI, u32(0), 48, MAC, 32, ip("10.1.1.5"), u24(10100), u24(50000))));

        assertThat(mpReach.nextHop, is(ip("192.0.2.1")));
        assertThat(mpReach.advertised, is(empty()));
        assertThat(mpReach.evpnAdvertised, hasSize(1));

        final EvpnRoute route = mpReach.evpnAdvertised.get(0);
        assertThat(route.type, is(EvpnRoute.TYPE_MAC_IP_ADVERTISEMENT));
        assertThat(route.distinguisher, is(RD));
        assertThat(route.ethernetTag, is(0L));
        assertThat(route.mac, is(MAC));
        assertThat(route.address, is(ip("10.1.1.5")));
        assertThat(route.labels, contains(10100, 50000));
    }

    @Test
    public void evpnMacRouteWithoutAddress() throws Exception {
        final EvpnRoute route = evpnReach(evpn(2, buf(u64(RD), ESI, u32(7), 48, MAC, 0, u24(10100)))).evpnAdvertised.get(0);

        assertThat(route.esi, is(ESI));
        assertThat(route.ethernetTag, is(7L));
        assertThat(route.address, is(nullValue()));
        assertThat(route.labels, contains(10100));
    }

    @Test
    public void evpnRoutesOfEveryType() throws Exception {
        final MultiprotocolReachableNlri mpReach = evpnReach(
                evpn(1, buf(u64(RD), ESI, u32(0xFFFFFFFFL), u24(0))),
                evpn(3, buf(u64(RD), u32(0), 32, ip("192.0.2.1"))),
                evpn(4, buf(u64(RD), ESI, 128, ip("2001:db8::1"))),
                evpn(5, buf(u64(RD), NO_ESI, u32(0), 24, ip("10.9.8.0"), ip("0.0.0.0"), u24(5000))),
                evpn(5, buf(u64(RD), NO_ESI, u32(0), 48, ip("2001:db8:9::"), ip("::"), u24(5000))),
                evpn(9, buf(1, 2, 3)));

        assertThat(mpReach.evpnAdvertised, hasSize(6));
        assertThat(mpReach.evpnAdvertised.get(0).ethernetTag, is(0xFFFFFFFFL));
        assertThat(mpReach.evpnAdvertised.get(1).address, is(ip("192.0.2.1")));
        assertThat(mpReach.evpnAdvertised.get(2).address, is(ip("2001:db8::1")));

        final EvpnRoute prefix = mpReach.evpnAdvertised.get(3);
        assertThat(prefix.address, is(ip("10.9.8.0")));
        assertThat(prefix.length, is(24));
        assertThat(prefix.gateway, is(ip("0.0.0.0")));
        assertThat(prefix.labels, contains(5000));

        assertThat(mpReach.evpnAdvertised.get(4).address, is(ip("2001:db8:9::")));
        assertThat(mpReach.evpnAdvertised.get(4).length, is(48));

        // A type without a parser is kept, and told apart by what it sent
        assertThat(mpReach.evpnAdvertised.get(5).type, is(9));
        assertThat(mpReach.evpnAdvertised.get(5).key, is(new byte[]{9, 1, 2, 3}));
    }

    @Test
    public void evpnWithdrawalHasTheKeyOfTheAnnouncement() throws Exception {
        final EvpnRoute announced = evpnReach(
                evpn(2, buf(u64(RD), ESI, u32(0), 48, MAC, 32, ip("10.1.1.5"), u24(10100), u24(50000)))).evpnAdvertised.get(0);

        // Withdrawn without its second label, with the labels and the segment zeroed
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_MP_UNREACH, u16(25), buf(70),
                        evpn(2, buf(u64(RD), NO_ESI, u32(0), 48, MAC, 32, ip("10.1.1.5"), u24(0))),
                        evpn(2, buf(u64(RD), NO_ESI, u32(0), 48, MAC, 0, u24(0))))),
                none()));
        final MultiprotocolUnreachableNlri mpUnreach = attribute(update, MultiprotocolUnreachableNlri.class);

        assertThat(mpUnreach.evpnWithdrawn, hasSize(2));
        assertThat(mpUnreach.evpnWithdrawn.get(0).key, is(announced.key));
        assertThat(mpUnreach.evpnWithdrawn.get(1).key, is(not(announced.key)));
    }

    private static ByteBuf tlv(final int type, final ByteBuf... value) {
        final ByteBuf content = buf((Object[]) value);
        return buf(u16(type), u16(content.readableBytes()), content);
    }

    private static ByteBuf isisNode(final int descriptor, final int... systemId) {
        final byte[] id = new byte[systemId.length];
        for (int i = 0; i < id.length; i++) {
            id[i] = (byte) systemId[i];
        }
        return tlv(descriptor, tlv(512, u32(65000)), tlv(513, u32(0)), tlv(515, buf(id)));
    }

    private static UpdatePacket linkState(final ByteBuf nlri, final ByteBuf attributes) throws Exception {
        return update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(16388), buf(71, 4, ip("192.0.2.1"), 0), nlri),
                        attr(ATTR_LINK_STATE, attributes)),
                none()));
    }

    @Test
    public void linkStateNode() throws Exception {
        final ByteBuf node = buf(2 /* IS-IS level 2 */, u64(0), isisNode(256, 0, 0, 0, 0, 0, 1));
        final UpdatePacket update = linkState(tlv(1, node), buf(
                tlv(1026, buf("pe1".getBytes(StandardCharsets.UTF_8))),
                tlv(1027, buf(0x49, 0x00, 0x01)),
                tlv(1028, buf(ip("10.0.0.1"))),
                // Flags, reserved, a range of 8000 labels from 16000
                tlv(1034, buf(0x80, 0, u24(8000)), tlv(1161, u24(16000)))));

        final LinkStateNlri nlri = attribute(update, MultiprotocolReachableNlri.class).linkStateAdvertised.get(0);
        assertThat(nlri.type, is(LinkStateNlri.TYPE_NODE));
        assertThat(nlri.protocol, is(2));
        assertThat(nlri.localNode.asn, is(65000L));
        assertThat(nlri.localNode.igpRouterId, is(new byte[]{0, 0, 0, 0, 0, 1}));
        assertThat(nlri.remoteNode, is(nullValue()));

        final LinkState attributes = attribute(update, LinkState.class);
        assertThat(attributes.nodeName, is("pe1"));
        assertThat(attributes.isisAreaId, is(new byte[]{0x49, 0x00, 0x01}));
        assertThat(attributes.localRouterId, is(ip("10.0.0.1")));
        assertThat(attributes.srgbBase, is(16000L));
        assertThat(attributes.srgbRange, is(8000L));
    }

    @Test
    public void malformedLinkStateAttributeIsDiscardedAlone() throws Exception {
        final ByteBuf node = buf(2, u64(0), isisNode(256, 0, 0, 0, 0, 0, 1));
        // A router identifier of two octets
        final UpdatePacket update = linkState(tlv(1, node), buf(
                tlv(1026, buf("pe1".getBytes(StandardCharsets.UTF_8))),
                tlv(1028, buf(10, 0))));

        assertThat(attribute(update, MultiprotocolReachableNlri.class).linkStateAdvertised, hasSize(1));
        final LinkState attributes = attribute(update, LinkState.class);
        assertThat(attributes.nodeName, is(nullValue()));
        assertThat(attributes.localRouterId, is(nullValue()));
    }

    @Test
    public void linkStateLink() throws Exception {
        final ByteBuf link = buf(2, u64(0), isisNode(256, 0, 0, 0, 0, 0, 1), isisNode(257, 0, 0, 0, 0, 0, 2),
                tlv(259, buf(ip("10.1.2.1"))), tlv(260, buf(ip("10.1.2.2"))));
        final UpdatePacket update = linkState(tlv(2, link), buf(
                tlv(1088, u32(0x10)),
                tlv(1089, u32(Float.floatToIntBits(125_000_000f))),
                tlv(1092, u32(20)),
                tlv(1095, u24(10)),
                tlv(1096, u32(100), u32(200)),
                // Flags, weight, reserved, a label
                tlv(1099, buf(0x30, 0, 0, 0), u24(24001))));

        final LinkStateNlri nlri = attribute(update, MultiprotocolReachableNlri.class).linkStateAdvertised.get(0);
        assertThat(nlri.type, is(LinkStateNlri.TYPE_LINK));
        assertThat(nlri.localNode.igpRouterId, is(new byte[]{0, 0, 0, 0, 0, 1}));
        assertThat(nlri.remoteNode.igpRouterId, is(new byte[]{0, 0, 0, 0, 0, 2}));
        assertThat(nlri.interfaceAddress, is(ip("10.1.2.1")));
        assertThat(nlri.neighborAddress, is(ip("10.1.2.2")));

        final LinkState attributes = attribute(update, LinkState.class);
        assertThat(attributes.adminGroup, is(0x10L));
        assertThat(attributes.maxLinkBandwidth, is(125_000_000f));
        assertThat(attributes.teMetric, is(20L));
        assertThat(attributes.igpMetric, is(10L));
        assertThat(attributes.srlg, contains(100L, 200L));
        assertThat(attributes.adjacencySids, contains(24001L));
    }

    @Test
    public void linkStatePrefixes() throws Exception {
        final ByteBuf v4 = buf(3 /* OSPFv2 */, u64(0), tlv(256, tlv(512, u32(65000)), tlv(514, u32(0)), tlv(515, buf(ip("10.0.0.1")))),
                tlv(264, buf(1)), tlv(265, buf(24, 10, 20, 30)));
        final ByteBuf v6 = buf(2, u64(0), isisNode(256, 0, 0, 0, 0, 0, 1), tlv(265, buf(48, 0x20, 0x01, 0x0d, 0xb8, 0x00, 0x05)));
        final UpdatePacket update = linkState(buf(tlv(3, v4), tlv(4, v6)), buf(
                tlv(1155, u32(30)),
                // Flags, algorithm, reserved, an index
                tlv(1158, buf(0, 0, 0, 0), u32(101))));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.linkStateAdvertised, hasSize(2));

        final LinkStateNlri first = mpReach.linkStateAdvertised.get(0);
        assertThat(first.type, is(LinkStateNlri.TYPE_IPV4_PREFIX));
        assertThat(first.protocol, is(3));
        assertThat(first.localNode.ospfAreaId, is(0L));
        assertThat(first.ospfRouteType, is(1));
        assertThat(first.prefix, is(ip("10.20.30.0")));
        assertThat(first.length, is(24));

        final LinkStateNlri second = mpReach.linkStateAdvertised.get(1);
        assertThat(second.type, is(LinkStateNlri.TYPE_IPV6_PREFIX));
        assertThat(second.prefix, is(ip("2001:db8:5::")));
        assertThat(second.length, is(48));
        assertThat(second.key, is(not(first.key)));

        final LinkState attributes = attribute(update, LinkState.class);
        assertThat(attributes.prefixMetric, is(30L));
        assertThat(attributes.prefixSids, contains(101L));
    }

    @Test
    public void linkStateWithdrawalHasTheKeyOfTheAnnouncement() throws Exception {
        final ByteBuf node = tlv(1, buf(2, u64(0), isisNode(256, 0, 0, 0, 0, 0, 1)));
        final LinkStateNlri announced = attribute(linkState(node, none()), MultiprotocolReachableNlri.class).linkStateAdvertised.get(0);

        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_MP_UNREACH, u16(16388), buf(71), node)), none()));
        assertThat(attribute(update, MultiprotocolUnreachableNlri.class).linkStateWithdrawn.get(0).key, is(announced.key));
    }

    @Test
    public void linkStateLinkWithAddressesOfBothFamilies() throws Exception {
        final ByteBuf link = buf(2, u64(0), isisNode(256, 0, 0, 0, 0, 0, 1), isisNode(257, 0, 0, 0, 0, 0, 2),
                tlv(259, buf(ip("10.1.2.1"))), tlv(260, buf(ip("10.1.2.2"))),
                tlv(261, buf(ip("2001:db8:12::1"))), tlv(262, buf(ip("2001:db8:12::2"))));

        final LinkStateNlri nlri = attribute(linkState(tlv(2, link), none()), MultiprotocolReachableNlri.class).linkStateAdvertised.get(0);
        assertThat(nlri.interfaceAddress, is(ip("10.1.2.1")));
        assertThat(nlri.neighborAddress, is(ip("10.1.2.2")));
        assertThat(nlri.interfaceAddressV6, is(ip("2001:db8:12::1")));
        assertThat(nlri.neighborAddressV6, is(ip("2001:db8:12::2")));
    }

    @Test
    public void withdrawnLabeledRouteHasOneFieldInPlaceOfItsLabels() throws Exception {
        // RFC 8277: the field of a withdrawal means nothing, whatever it holds
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_MP_UNREACH, u16(1), buf(4),
                        buf(24 + 24), u24(0x123450), buf(10, 2, 3),
                        buf(24 + 24), u24(0x800000), buf(10, 2, 4))),
                none()));

        final MultiprotocolUnreachableNlri mpUnreach = attribute(update, MultiprotocolUnreachableNlri.class);
        assertThat(mpUnreach.withdrawn, hasSize(2));
        assertThat(mpUnreach.withdrawn.get(0).prefix, is(ip("10.2.3.0")));
        assertThat(mpUnreach.withdrawn.get(0).labels, is(""));
        assertThat(mpUnreach.withdrawn.get(1).prefix, is(ip("10.2.4.0")));
    }

    @Test
    public void announcedLabelStackMayStartWithLabelZero() throws Exception {
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(1), buf(4, 4, ip("192.0.2.1"), 0),
                        buf(24 + 24 + 24), u24(0), u24((100 << 4) | 1), buf(10, 2, 3))),
                none()));

        final UpdatePacket.Prefix prefix = attribute(update, MultiprotocolReachableNlri.class).advertised.get(0);
        assertThat(prefix.labels, is("0,100"));
        assertThat(prefix.prefix, is(ip("10.2.3.0")));
    }
}
