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
package org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets;

import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.bytes;
import static org.opennms.netmgt.telemetry.listeners.utils.BufferUtils.uint8;

import com.google.protobuf.ByteString;

import io.netty.buffer.ByteBuf;

public class Capability {
    public static final int FOUR_OCTET_AS = 65; // See RFC6793
    public static final int ADD_PATH = 69;      // See RFC7911

    private final int code;
    private final int length;
    private final byte[] value;

    public Capability(final ByteBuf buffer) {
        this.code = uint8(buffer);
        this.length = uint8(buffer);
        // Copied, as the capability outlives the receive buffer
        this.value = bytes(buffer, this.length);
    }

    public int getCode() {
        return code;
    }

    public int getLength() {
        return length;
    }

    public ByteString getValue() {
        return ByteString.copyFrom(value);
    }

    public byte[] getBytes() {
        return value;
    }
}
