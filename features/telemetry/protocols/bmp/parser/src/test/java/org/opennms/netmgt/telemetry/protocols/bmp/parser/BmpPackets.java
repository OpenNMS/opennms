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

import java.net.InetAddress;

import org.opennms.core.utils.InetAddressUtils;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * Builds BMP messages byte by byte, for tests of encodings no capture is available for.
 */
final class BmpPackets {
    static final int ROUTE_MONITORING = 0;
    static final int STATISTICS_REPORT = 1;
    static final int PEER_DOWN = 2;
    static final int PEER_UP = 3;
    static final int INITIATION = 4;

    static final int PEER_GLOBAL = 0;
    static final int PEER_LOC_RIB = 3;

    static final int FLAG_V6 = 0x80;
    static final int FLAG_POST_POLICY = 0x40;
    static final int FLAG_LEGACY_AS = 0x20;
    static final int FLAG_ADJ_RIB_OUT = 0x10;

    static final int ATTR_ORIGIN = 1;
    static final int ATTR_AS_PATH = 2;
    static final int ATTR_NEXT_HOP = 3;
    static final int ATTR_AGGREGATOR = 7;
    static final int ATTR_COMMUNITY = 8;
    static final int ATTR_MP_REACH = 14;
    static final int ATTR_MP_UNREACH = 15;
    static final int ATTR_AS4_PATH = 17;

    private BmpPackets() {
    }

    static ByteBuf buf(final Object... parts) {
        final ByteBuf buffer = Unpooled.buffer();
        for (final Object part : parts) {
            if (part instanceof ByteBuf) {
                buffer.writeBytes(((ByteBuf) part).duplicate());
            } else if (part instanceof byte[]) {
                buffer.writeBytes((byte[]) part);
            } else if (part instanceof InetAddress) {
                buffer.writeBytes(((InetAddress) part).getAddress());
            } else if (part instanceof Integer) {
                buffer.writeByte((Integer) part);
            } else {
                throw new IllegalArgumentException(String.valueOf(part));
            }
        }
        return buffer;
    }

    static ByteBuf u16(final int value) {
        return Unpooled.buffer().writeShort(value);
    }

    static ByteBuf u24(final int value) {
        return Unpooled.buffer().writeMedium(value);
    }

    static ByteBuf u32(final long value) {
        return Unpooled.buffer().writeInt((int) value);
    }

    static ByteBuf u64(final long value) {
        return Unpooled.buffer().writeLong(value);
    }

    static InetAddress ip(final String address) {
        return InetAddressUtils.addr(address);
    }

    static ByteBuf bmp(final int type, final ByteBuf... payload) {
        final ByteBuf body = buf((Object[]) payload);
        return buf(3, u32(6 + body.readableBytes()), type, body);
    }

    /**
     * @param address the peer address, or null for the zero-filled field of a Loc-RIB peer
     */
    static ByteBuf peerHeader(final int type, final int flags, final long distinguisher, final InetAddress address, final long as, final String id) {
        final byte[] padded = new byte[16];
        if (address != null) {
            final byte[] bytes = address.getAddress();
            System.arraycopy(bytes, 0, padded, 16 - bytes.length, bytes.length);
        }
        return buf(type, flags, u64(distinguisher), padded, u32(as), ip(id), u32(1700000000L), u32(0));
    }

    static ByteBuf bgp(final int type, final ByteBuf... body) {
        final ByteBuf content = buf((Object[]) body);
        final byte[] marker = new byte[16];
        java.util.Arrays.fill(marker, (byte) 0xFF);
        return buf(marker, u16(19 + content.readableBytes()), type, content);
    }

    static ByteBuf update(final ByteBuf withdrawn, final ByteBuf attributes, final ByteBuf nlri) {
        return bgp(2, u16(withdrawn.readableBytes()), withdrawn, u16(attributes.readableBytes()), attributes, nlri);
    }

    static ByteBuf attr(final int type, final ByteBuf... value) {
        final ByteBuf content = buf((Object[]) value);
        return buf(0x40, type, content.readableBytes(), content);
    }

    static ByteBuf open(final int as, final String id, final ByteBuf... capabilities) {
        final ByteBuf caps = buf((Object[]) capabilities);
        final ByteBuf parameters = caps.isReadable() ? buf(2, caps.readableBytes(), caps) : buf();
        return bgp(1, buf(4, u16(as), u16(180), ip(id), parameters.readableBytes(), parameters));
    }

    static ByteBuf capability(final int code, final ByteBuf... value) {
        final ByteBuf content = buf((Object[]) value);
        return buf(code, content.readableBytes(), content);
    }

    static ByteBuf peerUp(final ByteBuf peerHeader, final InetAddress localAddress, final ByteBuf sentOpen, final ByteBuf receivedOpen) {
        final byte[] padded = new byte[16];
        if (localAddress != null) {
            final byte[] bytes = localAddress.getAddress();
            System.arraycopy(bytes, 0, padded, 16 - bytes.length, bytes.length);
        }
        return bmp(PEER_UP, peerHeader, buf(padded), u16(179), u16(40000), sentOpen, receivedOpen);
    }

    static ByteBuf none() {
        return Unpooled.buffer();
    }
}
