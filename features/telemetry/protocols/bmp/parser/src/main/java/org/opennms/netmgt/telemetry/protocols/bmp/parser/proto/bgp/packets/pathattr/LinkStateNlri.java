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
 * A node, link or prefix of a link-state database, see RFC 9552.
 */
public class LinkStateNlri {
    public static final int BGP_AFI_LINK_STATE = 16388;
    public static final int BGP_SAFI_LINK_STATE = 71;
    public static final int BGP_SAFI_LINK_STATE_VPN = 72;

    public static final int TYPE_NODE = 1;
    public static final int TYPE_LINK = 2;
    public static final int TYPE_IPV4_PREFIX = 3;
    public static final int TYPE_IPV6_PREFIX = 4;

    public static class NodeDescriptor {
        public Long asn;
        public Long bgpLsId;
        public Long ospfAreaId;
        public byte[] igpRouterId;

        @Override
        public String toString() {
            return MoreObjects.toStringHelper(this)
                    .add("asn", this.asn)
                    .add("bgpLsId", this.bgpLsId)
                    .add("ospfAreaId", this.ospfAreaId)
                    .add("igpRouterId", this.igpRouterId)
                    .toString();
        }
    }

    public final int type;
    public long pathId = 0;
    public long distinguisher = 0;
    public int protocol;
    public long identifier;
    public NodeDescriptor localNode;
    public NodeDescriptor remoteNode;

    public Long localLinkId;
    public Long remoteLinkId;
    public InetAddress interfaceAddress;
    public InetAddress neighborAddress;
    public InetAddress interfaceAddressV6;
    public InetAddress neighborAddressV6;
    public Integer multiTopologyId;

    public Integer ospfRouteType;
    public InetAddress prefix;
    public int length = 0;

    /** The NLRI as sent, which identifies it */
    public byte[] key;

    private LinkStateNlri(final int type) {
        this.type = type;
    }

    static List<LinkStateNlri> parse(final String attribute, final int safi, final ByteBuf buffer, final PeerFlags flags, final Optional<PeerInfo> peerInfo) throws InvalidPacketException {
        final boolean addPath = peerInfo.map(info -> info.isAddPathEnabled(BGP_AFI_LINK_STATE, safi, flags)).orElse(false);

        final List<LinkStateNlri> nlris = new ArrayList<>();
        while (buffer.isReadable()) {
            final long pathId = addPath ? BufferUtils.uint32(buffer) : 0;
            final int type = BufferUtils.uint16(buffer);
            final int size = BufferUtils.uint16(buffer);
            if (size > buffer.readableBytes()) {
                throw new InvalidPacketException(buffer, "Truncated link-state NLRI in %s", attribute);
            }
            final ByteBuf value = BufferUtils.slice(buffer, size);

            final LinkStateNlri nlri = new LinkStateNlri(type);
            nlri.pathId = pathId;
            nlri.key = new byte[2 + size];
            nlri.key[0] = (byte) (type >> 8);
            nlri.key[1] = (byte) type;
            value.getBytes(value.readerIndex(), nlri.key, 2, size);
            try {
                nlri.parse(value, safi == BGP_SAFI_LINK_STATE_VPN);
            } catch (final IndexOutOfBoundsException | java.nio.BufferUnderflowException e) {
                throw new InvalidPacketException(buffer, "Malformed link-state NLRI of type %d in %s", type, attribute);
            }
            nlris.add(nlri);
        }
        return nlris;
    }

    private void parse(final ByteBuf value, final boolean vpn) {
        if (this.type < TYPE_NODE || this.type > TYPE_IPV6_PREFIX) {
            return;
        }
        if (vpn) {
            this.distinguisher = BufferUtils.uint64(value).longValue();
        }
        this.protocol = BufferUtils.uint8(value);
        this.identifier = BufferUtils.uint64(value).longValue();

        while (value.readableBytes() >= 4) {
            final int tlv = BufferUtils.uint16(value);
            final ByteBuf data = BufferUtils.slice(value, BufferUtils.uint16(value));
            switch (tlv) {
                case 256:
                    this.localNode = node(data);
                    break;
                case 257:
                    this.remoteNode = node(data);
                    break;
                case 258:
                    this.localLinkId = BufferUtils.uint32(data);
                    this.remoteLinkId = BufferUtils.uint32(data);
                    break;
                case 259:
                    this.interfaceAddress = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 4));
                    break;
                case 260:
                    this.neighborAddress = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 4));
                    break;
                case 261:
                    this.interfaceAddressV6 = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 16));
                    break;
                case 262:
                    this.neighborAddressV6 = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 16));
                    break;
                case 263:
                    this.multiTopologyId = BufferUtils.uint16(data) & 0x0fff;
                    break;
                case 264:
                    this.ospfRouteType = BufferUtils.uint8(data);
                    break;
                case 265: {
                    this.length = BufferUtils.uint8(data);
                    final int size = this.type == TYPE_IPV4_PREFIX ? 4 : 16;
                    this.prefix = InetAddressUtils.getInetAddress(Arrays.copyOf(BufferUtils.bytes(data, (this.length + 7) / 8), size));
                    break;
                }
                default:
                    break;
            }
        }
    }

    private static NodeDescriptor node(final ByteBuf value) {
        final NodeDescriptor node = new NodeDescriptor();
        while (value.readableBytes() >= 4) {
            final int tlv = BufferUtils.uint16(value);
            final ByteBuf data = BufferUtils.slice(value, BufferUtils.uint16(value));
            switch (tlv) {
                case 512:
                    node.asn = BufferUtils.uint32(data);
                    break;
                case 513:
                    node.bgpLsId = BufferUtils.uint32(data);
                    break;
                case 514:
                    node.ospfAreaId = BufferUtils.uint32(data);
                    break;
                case 515:
                    node.igpRouterId = BufferUtils.bytes(data, data.readableBytes());
                    break;
                default:
                    break;
            }
        }
        return node;
    }

    @Override
    public String toString() {
        return MoreObjects.toStringHelper(this)
                .add("type", this.type)
                .add("pathId", this.pathId)
                .add("protocol", this.protocol)
                .add("identifier", this.identifier)
                .add("localNode", this.localNode)
                .add("remoteNode", this.remoteNode)
                .add("interfaceAddress", this.interfaceAddress)
                .add("neighborAddress", this.neighborAddress)
                .add("prefix", this.prefix)
                .add("length", this.length)
                .toString();
    }
}
