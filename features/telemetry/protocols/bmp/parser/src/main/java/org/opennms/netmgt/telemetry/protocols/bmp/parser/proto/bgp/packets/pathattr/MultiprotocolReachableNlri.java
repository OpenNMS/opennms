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

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.listeners.utils.BufferUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpParser;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.InvalidPacketException;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.UpdatePacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerInfo;

import com.google.common.base.MoreObjects;

import io.netty.buffer.ByteBuf;

public class MultiprotocolReachableNlri implements Attribute {
    public static final int BGP_AFI_IPV4 = 1;
    public static final int BGP_AFI_IPV6 = 2;

    public static final int BGP_SAFI_UNICAST = 1;
    public static final int BGP_SAFI_NLRI_LABEL = 4;
    public static final int BGP_SAFI_MPLS = 128;

    private static final int ROUTE_DISTINGUISHER_SIZE = 8;

    public final int afi;
    public final int safi;
    public final int length;
    public final byte[] nextHopBytes;

    /** The (global) next hop, or null if its encoding is not understood. */
    public final InetAddress nextHop;

    public final List<UpdatePacket.Prefix> advertised;
    public final List<UpdatePacket.Prefix> vpnAdvertised;

    public MultiprotocolReachableNlri(final ByteBuf buffer, final PeerFlags flags, final Optional<PeerInfo> peerInfo) throws InvalidPacketException {
        this.afi = BufferUtils.uint16(buffer);
        this.safi = BufferUtils.uint8(buffer);
        this.length = BufferUtils.uint8(buffer);
        this.nextHopBytes = BufferUtils.bytes(buffer, this.length);
        this.nextHop = parseNextHop(this.safi, this.nextHopBytes);

        BufferUtils.skip(buffer, 1); // Reserved

        final List<UpdatePacket.Prefix> prefixes = parseNlri("MP_REACH", this.afi, this.safi, buffer, flags, peerInfo);
        if (this.safi == BGP_SAFI_MPLS) {
            this.advertised = Collections.emptyList();
            this.vpnAdvertised = prefixes;
        } else {
            this.advertised = prefixes;
            this.vpnAdvertised = Collections.emptyList();
        }
    }

    static InetAddress parseNextHop(final int safi, final byte[] bytes) {
        byte[] address = bytes;
        if (safi == BGP_SAFI_MPLS && address.length >= ROUTE_DISTINGUISHER_SIZE + 4) {
            // The next hop of a VPN family is prefixed with an all-zero route distinguisher
            address = Arrays.copyOfRange(address, ROUTE_DISTINGUISHER_SIZE, address.length);
        }
        if (address.length == 4) {
            return InetAddressUtils.getInetAddress(address);
        }
        if (address.length >= 16) {
            // A link-local address may follow the global one
            return InetAddressUtils.getInetAddress(Arrays.copyOf(address, 16));
        }
        return null;
    }

    /**
     * Parses the NLRI of the families this parser understands. NLRI of any other family is skipped,
     * so that the remainder of the message stays usable.
     */
    static List<UpdatePacket.Prefix> parseNlri(final String attribute,
                                                final int afi,
                                                final int safi,
                                                final ByteBuf buffer,
                                                final PeerFlags flags,
                                                final Optional<PeerInfo> peerInfo) throws InvalidPacketException {
        if ((afi != BGP_AFI_IPV4 && afi != BGP_AFI_IPV6)
                || (safi != BGP_SAFI_UNICAST && safi != BGP_SAFI_NLRI_LABEL && safi != BGP_SAFI_MPLS)) {
            BmpParser.RATE_LIMITED_LOG.debug("{} AFI={} SAFI={} is not supported, skipping", attribute, afi, safi);
            BufferUtils.skip(buffer, buffer.readableBytes());
            return Collections.emptyList();
        }

        final boolean ipv4 = afi == BGP_AFI_IPV4;
        final boolean labeled = safi != BGP_SAFI_UNICAST;
        final boolean vpn = safi == BGP_SAFI_MPLS;
        final boolean addPath = peerInfo.map(info -> info.isAddPathEnabled(afi, safi, flags)).orElse(false);

        final List<UpdatePacket.Prefix> prefixes = new ArrayList<>();
        while (buffer.isReadable()) {
            final UpdatePacket.Prefix prefix = new UpdatePacket.Prefix();
            if (addPath) {
                prefix.pathId = BufferUtils.uint32(buffer);
            }

            int bits = BufferUtils.uint8(buffer);

            if (labeled) {
                final List<String> labels = new ArrayList<>();
                while (true) {
                    if (bits < 24) {
                        throw new InvalidPacketException(buffer, "Truncated label in %s NLRI", attribute);
                    }
                    final int entry = BufferUtils.uint24(buffer);
                    bits -= 24;
                    // A withdrawn route carries a compatibility value in place of a label, see RFC8277
                    if (entry == 0x800000 || entry == 0x000000) {
                        break;
                    }
                    labels.add(String.valueOf(entry >>> 4));
                    if ((entry & 0x01) == 1) {
                        break;
                    }
                }
                prefix.labels = String.join(",", labels);
            }

            if (vpn) {
                if (bits < ROUTE_DISTINGUISHER_SIZE * 8) {
                    throw new InvalidPacketException(buffer, "Truncated route distinguisher in %s NLRI", attribute);
                }
                prefix.distinguisher = BufferUtils.uint64(buffer).longValue();
                bits -= ROUTE_DISTINGUISHER_SIZE * 8;
            }

            if (bits > (ipv4 ? 32 : 128)) {
                throw new InvalidPacketException(buffer, "Invalid prefix length in %s NLRI: %d", attribute, bits);
            }
            prefix.length = bits;
            prefix.prefix = InetAddressUtils.getInetAddress(Arrays.copyOf(BufferUtils.bytes(buffer, (bits + 7) / 8), ipv4 ? 4 : 16));

            prefixes.add(prefix);
        }
        return prefixes;
    }

    @Override
    public void accept(final Visitor visitor) {
        visitor.visit(this);
    }

    @Override
    public String toString() {
        return MoreObjects.toStringHelper(this)
                .add("afi", this.afi)
                .add("safi", this.safi)
                .add("nextHop", this.nextHop)
                .add("advertised", this.advertised)
                .add("vpnAdvertised", this.vpnAdvertised)
                .toString();
    }
}
