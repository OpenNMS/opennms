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

import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.repeatCount;
import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.uint8;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import org.opennms.netmgt.telemetry.listeners.utils.BufferUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpParser;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.InvalidPacketException;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;

import com.google.common.base.MoreObjects;

import io.netty.buffer.ByteBuf;

public class AsPath implements Attribute {
    public final List<Segment> segments;

    public AsPath(final ByteBuf buffer, final PeerFlags flags) throws InvalidPacketException {
        this(buffer, !flags.legacyASPath);
    }

    public AsPath(final ByteBuf buffer, final boolean fourOctet) throws InvalidPacketException {
        this.segments = BufferUtils.repeatRemaining(buffer, segmentBuffer -> new Segment(segmentBuffer, fourOctet));
    }

    public AsPath(final List<Segment> segments) {
        this.segments = Objects.requireNonNull(segments);
    }

    /**
     * Rebuilds the path of a two-octet session from AS_PATH and AS4_PATH (RFC 6793, section 4.2.3).
     */
    public static AsPath merge(final AsPath asPath, final AsPath as4Path) {
        // AS4_PATH must not carry confederation segments, and those it does carry are discarded (section 6)
        final List<Segment> as4Segments = new ArrayList<>();
        for (final Segment segment : as4Path.segments) {
            if (!segment.isConfederation()) {
                as4Segments.add(segment);
            }
        }
        final int length = asPath.length();
        final int as4Length = new AsPath(as4Segments).length();
        if (length < as4Length) {
            return asPath;
        }

        // As many AS numbers are taken from the head of AS_PATH as AS4_PATH is short of
        final List<Segment> merged = new ArrayList<>();
        int remaining = length - as4Length;
        // Whether everything up to here was taken whole
        boolean adjacent = true;
        for (final Segment segment : asPath.segments) {
            if (segment.isConfederation()) {
                // Not counted, and taken when leading or next to a segment that is taken
                if (!adjacent) {
                    break;
                }
                merged.add(segment);
            } else if (remaining <= 0) {
                break;
            } else if (segment.type == Segment.Type.AS_SET) {
                merged.add(segment);
                remaining -= 1;
            } else {
                final int count = Math.min(remaining, segment.path.size());
                merged.add(new Segment(segment.type, new ArrayList<>(segment.path.subList(0, count))));
                remaining -= count;
                adjacent = count == segment.path.size();
            }
        }
        merged.addAll(as4Segments);
        return new AsPath(merged);
    }

    private int length() {
        int length = 0;
        for (final Segment segment : this.segments) {
            switch (segment.type) {
                case AS_SEQUENCE:
                    length += segment.path.size();
                    break;
                case AS_SET:
                    length += 1;
                    break;
                default:
                    break;
            }
        }
        return length;
    }

    public static class Segment {
        public final Type type;
        public final List<Long> path;

        public Segment(final ByteBuf buffer, final boolean fourOctet) throws InvalidPacketException {
            this.type = Type.from(uint8(buffer));
            this.path = repeatCount(buffer, uint8(buffer), fourOctet ? BufferUtils::uint32 : b -> (long) BufferUtils.uint16(b));
        }

        public boolean isConfederation() {
            return this.type == Type.AS_CONFED_SEQUENCE || this.type == Type.AS_CONFED_SET;
        }

        public Segment(final Type type, final List<Long> path) {
            this.type = Objects.requireNonNull(type);
            this.path = Objects.requireNonNull(path);
        }

        public enum Type {
            AS_SET,
            AS_SEQUENCE,
            AS_CONFED_SEQUENCE,
            AS_CONFED_SET,
            UNKNOWN;

            public static Type from(final int type) {
                switch (type) {
                    case 1: return AS_SET;
                    case 2: return AS_SEQUENCE;
                    case 3: return AS_CONFED_SEQUENCE; // See RFC5065
                    case 4: return AS_CONFED_SET; // See RFC5065
                    default:
                        BmpParser.RATE_LIMITED_LOG.debug("Unknown AS Path Type: {}", type);
                        return UNKNOWN;
                }
            }

            public <R> R map(final Function<Type, R> mapper) {
                return mapper.apply(this);
            }
        }

        @Override
        public String toString() {
            return MoreObjects.toStringHelper(this)
                    .add("type", this.type)
                    .add("path", this.path)
                    .toString();
        }
    }

    @Override
    public void accept(final Visitor visitor) {
        visitor.visit(this);
    }

    @Override
    public String toString() {
        return MoreObjects.toStringHelper(this)
                .add("segments", this.segments)
                .toString();
    }
}
