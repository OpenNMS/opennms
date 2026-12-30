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
package org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.pathattr;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.opennms.netmgt.telemetry.listeners.utils.BufferUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpParser;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.InvalidPacketException;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.UpdatePacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerInfo;

import io.netty.buffer.ByteBuf;

/**
 * The NLRI of an MP_REACH or MP_UNREACH attribute, by the kind of route its address family has.
 *
 * To support another address family, write a {@link FamilyParser} for it and register it in {@link #FAMILIES}.
 */
public class Nlri {

    /** Parses the NLRI of one address family, to the end of the buffer. */
    @FunctionalInterface
    public interface FamilyParser {
        void parse(String attribute, int afi, int safi, ByteBuf buffer, PeerFlags flags, Optional<PeerInfo> peerInfo, Nlri nlri) throws InvalidPacketException;
    }

    private static final Map<Integer, FamilyParser> FAMILIES = new HashMap<>();

    private static void register(final int afi, final int safi, final FamilyParser parser) {
        FAMILIES.put(afi << 8 | safi, parser);
    }

    static {
        final FamilyParser prefixes = (attribute, afi, safi, buffer, flags, peerInfo, nlri) ->
                (safi == MultiprotocolReachableNlri.BGP_SAFI_MPLS ? nlri.vpnPrefixes : nlri.prefixes)
                        .addAll(MultiprotocolReachableNlri.parsePrefixes(attribute, afi, safi, buffer, flags, peerInfo));
        for (final int afi : new int[]{MultiprotocolReachableNlri.BGP_AFI_IPV4, MultiprotocolReachableNlri.BGP_AFI_IPV6}) {
            register(afi, MultiprotocolReachableNlri.BGP_SAFI_UNICAST, prefixes);
            register(afi, MultiprotocolReachableNlri.BGP_SAFI_NLRI_LABEL, prefixes);
            register(afi, MultiprotocolReachableNlri.BGP_SAFI_MPLS, prefixes);
        }

        register(EvpnRoute.BGP_AFI_L2VPN, EvpnRoute.BGP_SAFI_EVPN, (attribute, afi, safi, buffer, flags, peerInfo, nlri) ->
                nlri.evpn.addAll(EvpnRoute.parse(attribute, buffer, flags, peerInfo)));

        final FamilyParser linkState = (attribute, afi, safi, buffer, flags, peerInfo, nlri) ->
                nlri.linkState.addAll(LinkStateNlri.parse(attribute, safi, buffer, flags, peerInfo));
        register(LinkStateNlri.BGP_AFI_LINK_STATE, LinkStateNlri.BGP_SAFI_LINK_STATE, linkState);
        register(LinkStateNlri.BGP_AFI_LINK_STATE, LinkStateNlri.BGP_SAFI_LINK_STATE_VPN, linkState);
    }

    public final List<UpdatePacket.Prefix> prefixes = new ArrayList<>();
    public final List<UpdatePacket.Prefix> vpnPrefixes = new ArrayList<>();
    public final List<EvpnRoute> evpn = new ArrayList<>();
    public final List<LinkStateNlri> linkState = new ArrayList<>();

    /**
     * Parses the NLRI of a family that has a parser. NLRI of any other family is skipped, so that
     * the remainder of the message stays usable.
     */
    static Nlri parse(final String attribute, final int afi, final int safi, final ByteBuf buffer, final PeerFlags flags, final Optional<PeerInfo> peerInfo) throws InvalidPacketException {
        final Nlri nlri = new Nlri();
        final FamilyParser parser = FAMILIES.get(afi << 8 | safi);
        if (parser == null) {
            BmpParser.RATE_LIMITED_LOG.debug("{} AFI={} SAFI={} is not supported, skipping", attribute, afi, safi);
            BufferUtils.skip(buffer, buffer.readableBytes());
        } else {
            parser.parse(attribute, afi, safi, buffer, flags, peerInfo, nlri);
        }
        return nlri;
    }
}
