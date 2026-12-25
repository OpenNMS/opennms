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

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.listeners.utils.BufferUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.InvalidPacketException;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerInfo;

import com.google.common.base.MoreObjects;

import io.netty.buffer.ByteBuf;

/**
 * A route of the EVPN address family, see RFC 7432 and RFC 9136.
 */
public class EvpnRoute {
    public static final int BGP_AFI_L2VPN = 25;
    public static final int BGP_SAFI_EVPN = 70;

    public static final int TYPE_ETHERNET_AUTO_DISCOVERY = 1;
    public static final int TYPE_MAC_IP_ADVERTISEMENT = 2;
    public static final int TYPE_INCLUSIVE_MULTICAST = 3;
    public static final int TYPE_ETHERNET_SEGMENT = 4;
    public static final int TYPE_IP_PREFIX = 5;

    private static final int ESI_SIZE = 10;
    private static final int MAC_SIZE = 6;

    public final int type;
    public long pathId = 0;
    public long distinguisher = 0;
    public byte[] esi;
    public Long ethernetTag;
    public byte[] mac;

    /** The host address (type 2), the originating router (types 3 and 4) or the prefix (type 5) */
    public InetAddress address;
    /** Prefix length of a type 5 route */
    public int length = 0;
    public InetAddress gateway;

    /** The 24 bit label fields as sent: an MPLS label in the upper 20 bits, or a VNI */
    public final List<Integer> labels = new ArrayList<>(2);

    /** The fields that identify the route, which are the same in its announcement and its withdrawal */
    public byte[] key;

    private EvpnRoute(final int type) {
        this.type = type;
    }

    static List<EvpnRoute> parse(final String attribute, final ByteBuf buffer, final PeerFlags flags, final Optional<PeerInfo> peerInfo) throws InvalidPacketException {
        final boolean addPath = peerInfo.map(info -> info.isAddPathEnabled(BGP_AFI_L2VPN, BGP_SAFI_EVPN, flags)).orElse(false);

        final List<EvpnRoute> routes = new ArrayList<>();
        while (buffer.isReadable()) {
            final long pathId = addPath ? BufferUtils.uint32(buffer) : 0;
            final int type = BufferUtils.uint8(buffer);
            final int size = BufferUtils.uint8(buffer);
            if (size > buffer.readableBytes()) {
                throw new InvalidPacketException(buffer, "Truncated EVPN route in %s NLRI", attribute);
            }
            final ByteBuf value = BufferUtils.slice(buffer, size);

            final EvpnRoute route = new EvpnRoute(type);
            route.pathId = pathId;
            try {
                route.parse(value);
            } catch (final IndexOutOfBoundsException | java.nio.BufferUnderflowException e) {
                throw new InvalidPacketException(buffer, "Malformed EVPN route of type %d in %s NLRI", type, attribute);
            }
            routes.add(route);
        }
        return routes;
    }

    private void parse(final ByteBuf value) {
        final ByteArrayOutputStream key = new ByteArrayOutputStream();
        key.write(this.type);

        if (this.type < TYPE_ETHERNET_AUTO_DISCOVERY || this.type > TYPE_IP_PREFIX) {
            // A type this parser has no fields for is still told apart by what it sent
            key.writeBytes(BufferUtils.bytes(value, value.readableBytes()));
            this.key = key.toByteArray();
            return;
        }

        final byte[] distinguisher = BufferUtils.bytes(value, 8);
        this.distinguisher = io.netty.buffer.Unpooled.wrappedBuffer(distinguisher).readLong();
        key.writeBytes(distinguisher);

        switch (this.type) {
            case TYPE_ETHERNET_AUTO_DISCOVERY:
                this.esi = BufferUtils.bytes(value, ESI_SIZE);
                key.writeBytes(this.esi);
                this.ethernetTag = tag(value, key);
                label(value);
                break;

            case TYPE_MAC_IP_ADVERTISEMENT: {
                this.esi = BufferUtils.bytes(value, ESI_SIZE);
                this.ethernetTag = tag(value, key);
                BufferUtils.skip(value, 1); // MAC address length, always 48
                this.mac = BufferUtils.bytes(value, MAC_SIZE);
                key.writeBytes(this.mac);
                this.address = address(value, key);
                label(value);
                label(value);
                break;
            }
            case TYPE_INCLUSIVE_MULTICAST:
                this.ethernetTag = tag(value, key);
                this.address = address(value, key);
                break;

            case TYPE_ETHERNET_SEGMENT:
                this.esi = BufferUtils.bytes(value, ESI_SIZE);
                key.writeBytes(this.esi);
                this.address = address(value, key);
                break;

            case TYPE_IP_PREFIX: {
                this.esi = BufferUtils.bytes(value, ESI_SIZE);
                this.ethernetTag = tag(value, key);
                this.length = BufferUtils.uint8(value);
                key.write(this.length);
                // The length of the route tells the address family: 34 octets for IPv4, 58 for IPv6
                final int size = value.readableBytes() >= 2 * 16 + 3 ? 16 : 4;
                final byte[] prefix = BufferUtils.bytes(value, size);
                key.writeBytes(prefix);
                this.address = InetAddressUtils.getInetAddress(prefix);
                this.gateway = InetAddressUtils.getInetAddress(BufferUtils.bytes(value, size));
                label(value);
                break;
            }
            default:
                break;
        }
        this.key = key.toByteArray();
    }

    private static long tag(final ByteBuf value, final ByteArrayOutputStream key) {
        final byte[] tag = BufferUtils.bytes(value, 4);
        key.writeBytes(tag);
        return io.netty.buffer.Unpooled.wrappedBuffer(tag).readUnsignedInt();
    }

    /** An address preceded by its length in bits, which is 0 when there is none. */
    private static InetAddress address(final ByteBuf value, final ByteArrayOutputStream key) {
        final int bits = BufferUtils.uint8(value);
        key.write(bits);
        if (bits != 32 && bits != 128) {
            return null;
        }
        final byte[] address = BufferUtils.bytes(value, bits / 8);
        key.writeBytes(address);
        return InetAddressUtils.getInetAddress(address);
    }

    private void label(final ByteBuf value) {
        if (value.readableBytes() >= 3) {
            this.labels.add(BufferUtils.uint24(value));
        }
    }

    @Override
    public String toString() {
        return MoreObjects.toStringHelper(this)
                .add("type", this.type)
                .add("pathId", this.pathId)
                .add("distinguisher", this.distinguisher)
                .add("ethernetTag", this.ethernetTag)
                .add("mac", this.mac)
                .add("address", this.address)
                .add("length", this.length)
                .add("gateway", this.gateway)
                .add("labels", this.labels)
                .toString();
    }
}
