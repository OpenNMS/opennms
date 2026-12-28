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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.listeners.utils.BufferUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpParser;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.InvalidPacketException;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;

import com.google.common.base.MoreObjects;

import io.netty.buffer.ByteBuf;

/**
 * The BGP-LS attribute: what a link-state database knows about the node, link or prefix of the NLRI.
 * See RFC 9552, and RFC 9085 for segment routing.
 */
public class LinkState implements Attribute {
    public String nodeName;
    public byte[] isisAreaId;
    public InetAddress localRouterId;
    public InetAddress localRouterIdV6;
    public InetAddress remoteRouterId;
    public InetAddress remoteRouterIdV6;
    public Integer nodeFlags;

    public Long adminGroup;
    public Float maxLinkBandwidth;
    public Float maxReservableBandwidth;
    public final List<Float> unreservedBandwidth = new ArrayList<>();
    public Long teMetric;
    public Long igpMetric;
    public final List<Long> srlg = new ArrayList<>();
    public String linkName;
    public final List<Long> adjacencySids = new ArrayList<>();

    public Integer igpFlags;
    public final List<Long> routeTags = new ArrayList<>();
    public Long prefixMetric;
    public final List<Long> prefixSids = new ArrayList<>();

    public Long srgbBase;
    public Long srgbRange;

    private LinkState() {
    }

    /**
     * A malformed attribute is discarded (RFC 9552, section 8.2.2): the message keeps what else it
     * carries, such as withdrawals, and the entries it announces are without these properties.
     */
    public static LinkState parseOrDiscard(final ByteBuf buffer, final PeerFlags flags) {
        try {
            return new LinkState(buffer, flags);
        } catch (final InvalidPacketException e) {
            BmpParser.RATE_LIMITED_LOG.warn("Discarding malformed BGP-LS attribute: {}", e.getMessage());
            return new LinkState();
        }
    }

    public LinkState(final ByteBuf buffer, final PeerFlags flags) throws InvalidPacketException {
        try {
            while (buffer.readableBytes() >= 4) {
                final int tlv = BufferUtils.uint16(buffer);
                final ByteBuf data = BufferUtils.slice(buffer, BufferUtils.uint16(buffer));
                parse(tlv, data);
            }
        } catch (final IndexOutOfBoundsException | java.nio.BufferUnderflowException e) {
            throw new InvalidPacketException(buffer, "Malformed BGP-LS attribute");
        }
    }

    private void parse(final int tlv, final ByteBuf data) {
        switch (tlv) {
            case 1024:
                this.nodeFlags = BufferUtils.uint8(data);
                break;
            case 1026:
                this.nodeName = text(data);
                break;
            case 1027:
                this.isisAreaId = BufferUtils.bytes(data, data.readableBytes());
                break;
            case 1028:
                this.localRouterId = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 4));
                break;
            case 1029:
                this.localRouterIdV6 = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 16));
                break;
            case 1030:
                this.remoteRouterId = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 4));
                break;
            case 1031:
                this.remoteRouterIdV6 = InetAddressUtils.getInetAddress(BufferUtils.bytes(data, 16));
                break;
            case 1034: {
                // Flags and a reserved octet, then ranges of a size with the first label or index
                BufferUtils.skip(data, 2);
                if (data.readableBytes() >= 3 + 4 + 3) {
                    this.srgbRange = (long) BufferUtils.uint24(data);
                    BufferUtils.skip(data, 2);
                    this.srgbBase = sid(data, BufferUtils.uint16(data));
                }
                break;
            }
            case 1088:
                this.adminGroup = BufferUtils.uint32(data);
                break;
            case 1089:
                this.maxLinkBandwidth = BufferUtils.sfloat(data);
                break;
            case 1090:
                this.maxReservableBandwidth = BufferUtils.sfloat(data);
                break;
            case 1091:
                while (data.readableBytes() >= 4) {
                    this.unreservedBandwidth.add(BufferUtils.sfloat(data));
                }
                break;
            case 1092:
                this.teMetric = BufferUtils.uint32(data);
                break;
            case 1095:
                // One octet from IS-IS small metrics, two from OSPF, three from IS-IS wide metrics
                this.igpMetric = BufferUtils.uint(data, Math.min(data.readableBytes(), 3)).longValue();
                break;
            case 1096:
                while (data.readableBytes() >= 4) {
                    this.srlg.add(BufferUtils.uint32(data));
                }
                break;
            case 1098:
                this.linkName = text(data);
                break;
            case 1099:
                // Flags, weight and two reserved octets
                BufferUtils.skip(data, 4);
                this.adjacencySids.add(sid(data, data.readableBytes()));
                break;
            case 1152:
                this.igpFlags = BufferUtils.uint8(data);
                break;
            case 1153:
                while (data.readableBytes() >= 4) {
                    this.routeTags.add(BufferUtils.uint32(data));
                }
                break;
            case 1155:
                this.prefixMetric = BufferUtils.uint32(data);
                break;
            case 1158:
                // Flags, algorithm and two reserved octets
                BufferUtils.skip(data, 4);
                this.prefixSids.add(sid(data, data.readableBytes()));
                break;
            default:
                break;
        }
    }

    /** A label in the lower 20 bits of three octets, or an index of four octets. */
    private static long sid(final ByteBuf data, final int size) {
        return size == 3 ? BufferUtils.uint24(data) & 0x0fffff : BufferUtils.uint32(data);
    }

    private static String text(final ByteBuf data) {
        return new String(BufferUtils.bytes(data, data.readableBytes()), StandardCharsets.UTF_8);
    }

    @Override
    public void accept(final Visitor visitor) {
        visitor.visit(this);
    }

    @Override
    public String toString() {
        return MoreObjects.toStringHelper(this)
                .add("nodeName", this.nodeName)
                .add("localRouterId", this.localRouterId)
                .add("remoteRouterId", this.remoteRouterId)
                .add("igpMetric", this.igpMetric)
                .add("teMetric", this.teMetric)
                .add("maxLinkBandwidth", this.maxLinkBandwidth)
                .add("prefixMetric", this.prefixMetric)
                .toString();
    }
}
