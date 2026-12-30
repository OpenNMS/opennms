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
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.slice;
import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.*;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.Test;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.UpdatePacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Aggregator;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.AsPath;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Attribute;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.Community;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.MultiprotocolReachableNlri;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.MultiprotocolUnreachableNlri;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr.NextHop;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.Header;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.Packet;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerHeader;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.PeerDownPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.PeerUpPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.RouteMonitoringPacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.LocalSystemClosed;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.packets.down.PeerDeconfigured;

import io.netty.buffer.ByteBuf;

public class BmpWireFormatTest {

    private static final ByteBuf ORIGIN_IGP = attr(ATTR_ORIGIN, buf(0));

    private static Packet parse(final ByteBuf buffer) throws Exception {
        final Header header = new Header(slice(buffer, Header.SIZE));
        final Packet packet = header.parsePayload(slice(buffer, header.payloadLength()), peerHeader -> Optional.empty());
        assertThat(buffer.isReadable(), is(false));
        return packet;
    }

    static UpdatePacket update(final ByteBuf peerHeader, final ByteBuf update) throws Exception {
        final RouteMonitoringPacket packet = (RouteMonitoringPacket) parse(bmp(ROUTE_MONITORING, peerHeader, update));
        return packet.updateMessage.get();
    }

    @SuppressWarnings("unchecked")
    static <T extends Attribute> T attribute(final UpdatePacket update, final Class<T> type) {
        final List<Attribute> matches = update.pathAttributes.stream()
                .map(a -> a.attribute)
                .filter(type::isInstance)
                .collect(Collectors.toList());
        assertThat(matches, hasSize(1));
        return (T) matches.get(0);
    }

    static ByteBuf globalPeer(final int flags) {
        return peerHeader(PEER_GLOBAL, flags, 0, (flags & FLAG_V6) != 0 ? ip("2001:db8::2") : ip("192.0.2.2"), 65002, "192.0.2.2");
    }

    @Test
    public void locRibRouteMonitoring() throws Exception {
        final RouteMonitoringPacket packet = (RouteMonitoringPacket) parse(bmp(ROUTE_MONITORING,
                peerHeader(PEER_LOC_RIB, 0x80, 0, null, 4200000001L, "10.0.0.1"),
                BmpPackets.update(none(),
                        buf(ORIGIN_IGP,
                                attr(ATTR_AS_PATH, buf(2, 1, u32(4200000002L))),
                                attr(ATTR_MP_REACH, u16(2), buf(1, 16, ip("2001:db8::1"), 0, 48, new byte[]{0x20, 0x01, 0x0d, (byte) 0xb8, 0x00, 0x01}))),
                        none())));

        assertThat(packet.peerHeader.type, is(PeerHeader.Type.LOC_RIB_INSTANCE));
        assertThat(packet.peerHeader.locRibFlags.filtered, is(true));
        assertThat(packet.peerHeader.address, is(nullValue()));
        assertThat(packet.peerHeader.as, is(4200000001L));
        assertThat(packet.peerHeader.id, is(ip("10.0.0.1")));

        final UpdatePacket update = packet.updateMessage.get();
        assertThat(attribute(update, AsPath.class).segments.get(0).path, contains(4200000002L));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.nextHop, is(ip("2001:db8::1")));
        assertThat(mpReach.advertised, hasSize(1));
        assertThat(mpReach.advertised.get(0).prefix, is(ip("2001:db8:1::")));
        assertThat(mpReach.advertised.get(0).length, is(48));
    }

    @Test
    public void locRibPeerUp() throws Exception {
        final ByteBuf open = open(23456, "10.0.0.1", capability(65, u32(4200000001L)));
        final PeerUpPacket packet = (PeerUpPacket) parse(buf(peerUp(
                peerHeader(PEER_LOC_RIB, 0, 0, null, 4200000001L, "10.0.0.1"), null, open, open)));

        assertThat(packet.peerHeader.type, is(PeerHeader.Type.LOC_RIB_INSTANCE));
        assertThat(packet.sendOpenMessage.get().as, is(23456));
        assertThat(packet.sendOpenMessage.get().asn, is(4200000001L));
        assertThat(packet.recvOpenMessage.get().id, is(ip("10.0.0.1")));
    }

    @Test
    public void extendedOptionalParameters() throws Exception {
        // RFC 9072: a length of 255 followed by a type of 255 announces two-octet lengths
        final ByteBuf capabilities = capability(65, u32(4200000001L));
        final ByteBuf parameter = buf(2, u16(capabilities.readableBytes()), capabilities);
        final ByteBuf open = bgp(1, buf(4, u16(23456), u16(180), ip("192.0.2.1"), 255, 255, u16(parameter.readableBytes()), parameter));

        final PeerUpPacket packet = (PeerUpPacket) parse(buf(peerUp(globalPeer(0), ip("192.0.2.1"), open, open)));
        assertThat(packet.sendOpenMessage.get().asn, is(4200000001L));
    }

    @Test
    public void ribViewFlags() {
        assertThat(new PeerFlags(0).adjIn, is(true));
        assertThat(new PeerFlags(0).adjOut, is(false));
        assertThat(new PeerFlags(FLAG_ADJ_RIB_OUT).adjIn, is(false));
        assertThat(new PeerFlags(FLAG_ADJ_RIB_OUT).adjOut, is(true));
        assertThat(new PeerFlags(FLAG_ADJ_RIB_OUT | FLAG_POST_POLICY).policy, is(PeerFlags.Policy.POST_POLICY));
    }

    @Test
    public void ipv4RouteOverIpv6Session() throws Exception {
        final UpdatePacket update = update(globalPeer(FLAG_V6), BmpPackets.update(none(),
                buf(ORIGIN_IGP, attr(ATTR_AS_PATH, buf(2, 1, u32(65002))), attr(ATTR_NEXT_HOP, buf(ip("192.0.2.1")))),
                buf(16, 10, 1)));

        assertThat(attribute(update, NextHop.class).address, is(ip("192.0.2.1")));
        assertThat(update.reachableRoutes, hasSize(1));
        assertThat(update.reachableRoutes.get(0).prefix, is(ip("10.1.0.0")));
        assertThat(update.reachableRoutes.get(0).length, is(16));
    }

    @Test
    public void ipv6Withdraw() throws Exception {
        final UpdatePacket update = update(globalPeer(FLAG_V6), BmpPackets.update(none(),
                buf(attr(ATTR_MP_UNREACH, u16(2), buf(1, 32, new byte[]{0x20, 0x01, 0x0d, (byte) 0xb8}))),
                none()));

        final MultiprotocolUnreachableNlri mpUnreach = attribute(update, MultiprotocolUnreachableNlri.class);
        assertThat(mpUnreach.withdrawn, hasSize(1));
        assertThat(mpUnreach.withdrawn.get(0).prefix, is(ip("2001:db8::")));
        assertThat(mpUnreach.withdrawn.get(0).length, is(32));
    }

    @Test
    public void allCommunitiesAndFourOctetAggregator() throws Exception {
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(ORIGIN_IGP,
                        attr(ATTR_COMMUNITY, u32(0xFDE80064L), u32(0xFDE800C8L), u32(0xFFFFFF01L)),
                        attr(ATTR_AGGREGATOR, u32(4200000003L), buf(ip("192.0.2.9")))),
                none()));

        assertThat(attribute(update, Community.class).communities, contains(0xFDE80064L, 0xFDE800C8L, 0xFFFFFF01L));
        assertThat(attribute(update, Aggregator.class).as, is(4200000003L));
        assertThat(attribute(update, Aggregator.class).address, is(ip("192.0.2.9")));
    }

    @Test
    public void twoOctetAggregator() throws Exception {
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_AGGREGATOR, u16(65010), buf(ip("192.0.2.9")))), none()));

        assertThat(attribute(update, Aggregator.class).as, is(65010L));
    }

    @Test
    public void as4PathIsMergedOnLegacySession() throws Exception {
        final UpdatePacket update = update(globalPeer(FLAG_LEGACY_AS), BmpPackets.update(none(),
                buf(attr(ATTR_AS_PATH, buf(2, 3), u16(65001), u16(23456), u16(23456)),
                        buf(0xC0, ATTR_AS4_PATH, 10, 2, 2, u32(4200000001L), u32(4200000002L))),
                none()));

        assertThat(update.pathAttributes, hasSize(1));
        final List<Long> path = attribute(update, AsPath.class).segments.stream()
                .flatMap(s -> s.path.stream())
                .collect(Collectors.toList());
        assertThat(path, contains(65001L, 4200000001L, 4200000002L));
    }

    private static List<String> segments(final AsPath asPath) {
        return asPath.segments.stream().map(s -> s.type + " " + s.path).collect(Collectors.toList());
    }

    @Test
    public void as4PathOfTheSameLengthKeepsTheLeadingConfederation() throws Exception {
        // RFC 6793, section 4.2.3: a leading confederation segment is taken although no AS number is
        final UpdatePacket update = update(globalPeer(FLAG_LEGACY_AS), BmpPackets.update(none(),
                buf(attr(ATTR_AS_PATH, buf(3, 1), u16(64512), buf(2, 2), u16(23456), u16(23456)),
                        buf(0xC0, ATTR_AS4_PATH, 10, 2, 2, u32(4200000001L), u32(4200000002L))),
                none()));

        assertThat(segments(attribute(update, AsPath.class)),
                contains("AS_CONFED_SEQUENCE [64512]", "AS_SEQUENCE [4200000001, 4200000002]"));
    }

    @Test
    public void confederationSegmentsInAs4PathAreDiscarded() throws Exception {
        final UpdatePacket update = update(globalPeer(FLAG_LEGACY_AS), BmpPackets.update(none(),
                buf(attr(ATTR_AS_PATH, buf(2, 2), u16(65001), u16(23456)),
                        buf(0xC0, ATTR_AS4_PATH, 12, 3, 1, u32(64512), 2, 1, u32(4200000002L))),
                none()));

        assertThat(segments(attribute(update, AsPath.class)), contains("AS_SEQUENCE [65001]", "AS_SEQUENCE [4200000002]"));
    }

    @Test
    public void confederationSegmentAfterAPartOfASegmentIsNotTaken() throws Exception {
        final UpdatePacket update = update(globalPeer(FLAG_LEGACY_AS), BmpPackets.update(none(),
                buf(attr(ATTR_AS_PATH, buf(2, 2), u16(65001), u16(23456), buf(3, 1), u16(64512)),
                        buf(0xC0, ATTR_AS4_PATH, 6, 2, 1, u32(4200000002L))),
                none()));

        assertThat(segments(attribute(update, AsPath.class)), contains("AS_SEQUENCE [65001]", "AS_SEQUENCE [4200000002]"));
    }

    @Test
    public void confederationSegments() throws Exception {
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_AS_PATH, buf(3, 1), u32(64512), buf(2, 1), u32(65002))), none()));

        final AsPath asPath = attribute(update, AsPath.class);
        assertThat(asPath.segments.get(0).type, is(AsPath.Segment.Type.AS_CONFED_SEQUENCE));
        assertThat(asPath.segments.get(1).type, is(AsPath.Segment.Type.AS_SEQUENCE));
    }

    @Test
    public void vpnRouteKeepsLabelAndDistinguisher() throws Exception {
        final long distinguisher = 0x0000FDE800000001L; // 65000:1
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(1), buf(128, 12, new byte[8], ip("192.0.2.1"), 0),
                        buf(24 + 64 + 24), u24((100 << 4) | 1), u64(distinguisher), buf(10, 2, 3))),
                none()));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.nextHop, is(ip("192.0.2.1")));
        assertThat(mpReach.advertised, is(empty()));
        assertThat(mpReach.vpnAdvertised, hasSize(1));

        final UpdatePacket.Prefix prefix = mpReach.vpnAdvertised.get(0);
        assertThat(prefix.prefix, is(ip("10.2.3.0")));
        assertThat(prefix.length, is(24));
        assertThat(prefix.labels, is("100"));
        assertThat(prefix.distinguisher, is(distinguisher));
    }

    private static final byte[] V6_PREFIX_48 = {0x20, 0x01, 0x0d, (byte) 0xb8, 0x00, 0x07};

    @Test
    public void vpnv6RouteKeepsLabelAndDistinguisher() throws Exception {
        final long distinguisher = 0x0000FDE800000002L; // 65000:2
        final UpdatePacket update = update(globalPeer(FLAG_V6), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(2), buf(128, 24, new byte[8], ip("2001:db8::1"), 0),
                        buf(24 + 64 + 48), u24((300 << 4) | 1), u64(distinguisher), buf(V6_PREFIX_48))),
                none()));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.nextHop, is(ip("2001:db8::1")));
        assertThat(mpReach.vpnAdvertised, hasSize(1));

        final UpdatePacket.Prefix prefix = mpReach.vpnAdvertised.get(0);
        assertThat(prefix.prefix, is(ip("2001:db8:7::")));
        assertThat(prefix.length, is(48));
        assertThat(prefix.labels, is("300"));
        assertThat(prefix.distinguisher, is(distinguisher));
    }

    @Test
    public void labeledIpv6Route() throws Exception {
        final UpdatePacket update = update(globalPeer(FLAG_V6), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(2), buf(4, 16, ip("2001:db8::1"), 0),
                        buf(24 + 48), u24((200 << 4) | 1), buf(V6_PREFIX_48))),
                none()));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.vpnAdvertised, is(empty()));
        assertThat(mpReach.advertised, hasSize(1));
        assertThat(mpReach.advertised.get(0).prefix, is(ip("2001:db8:7::")));
        assertThat(mpReach.advertised.get(0).length, is(48));
        assertThat(mpReach.advertised.get(0).labels, is("200"));
        assertThat(mpReach.advertised.get(0).distinguisher, is(0L));
    }

    @Test
    public void ipv4RouteWithIpv6NextHop() throws Exception {
        // RFC 8950: IPv4 NLRI in MP_REACH, reached over an IPv6 next hop
        final UpdatePacket update = update(globalPeer(FLAG_V6), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(1), buf(1, 16, ip("2001:db8::1"), 0), buf(24, 10, 1, 2))),
                none()));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.nextHop, is(ip("2001:db8::1")));
        assertThat(mpReach.advertised.get(0).prefix, is(ip("10.1.2.0")));
        assertThat(mpReach.advertised.get(0).length, is(24));
    }

    @Test
    public void globalNextHopIsKeptWhenALinkLocalOneFollows() throws Exception {
        final UpdatePacket update = update(globalPeer(FLAG_V6), BmpPackets.update(none(),
                buf(attr(ATTR_MP_REACH, u16(2), buf(1, 32, ip("2001:db8::1"), ip("fe80::1"), 0), buf(48), buf(V6_PREFIX_48))),
                none()));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.nextHop, is(ip("2001:db8::1")));
        assertThat(mpReach.advertised.get(0).prefix, is(ip("2001:db8:7::")));
    }

    @Test
    public void unsupportedAddressFamilyIsSkipped() throws Exception {
        // IPv4 flow specification: no next hop, NLRI this parser does not understand
        final UpdatePacket update = update(globalPeer(0), BmpPackets.update(none(),
                buf(ORIGIN_IGP, attr(ATTR_MP_REACH, u16(1), buf(133, 0, 0, 3, 1, 24, 10))),
                none()));

        final MultiprotocolReachableNlri mpReach = attribute(update, MultiprotocolReachableNlri.class);
        assertThat(mpReach.nextHop, is(nullValue()));
        assertThat(mpReach.advertised, is(empty()));
        assertThat(mpReach.vpnAdvertised, is(empty()));
    }

    @Test
    public void peerDownReasons() throws Exception {
        final PeerDownPacket deconfigured = (PeerDownPacket) parse(bmp(PEER_DOWN, globalPeer(0), buf(5)));
        assertThat(deconfigured.reason, instanceOf(PeerDeconfigured.class));

        final PeerDownPacket closed = (PeerDownPacket) parse(bmp(PEER_DOWN,
                peerHeader(PEER_LOC_RIB, 0, 0, null, 65001, "10.0.0.1"), buf(6)));
        assertThat(closed.reason, instanceOf(LocalSystemClosed.class));
    }
}
