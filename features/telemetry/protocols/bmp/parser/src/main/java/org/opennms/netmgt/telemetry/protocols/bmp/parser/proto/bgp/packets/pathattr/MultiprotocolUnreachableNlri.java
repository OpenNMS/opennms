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

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.opennms.netmgt.telemetry.listeners.utils.BufferUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.InvalidPacketException;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bgp.packets.UpdatePacket;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerFlags;
import org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp.PeerInfo;

import com.google.common.base.MoreObjects;

import io.netty.buffer.ByteBuf;

public class MultiprotocolUnreachableNlri implements Attribute {
    public final int afi;
    public final int safi;

    public final List<UpdatePacket.Prefix> withdrawn;
    public final List<UpdatePacket.Prefix> vpnWithdrawn;

    public MultiprotocolUnreachableNlri(final ByteBuf buffer, final PeerFlags flags, final Optional<PeerInfo> peerInfo) throws InvalidPacketException {
        this.afi = BufferUtils.uint16(buffer);
        this.safi = BufferUtils.uint8(buffer);

        final List<UpdatePacket.Prefix> prefixes = MultiprotocolReachableNlri.parseNlri("MP_UNREACH", this.afi, this.safi, buffer, flags, peerInfo);
        if (this.safi == MultiprotocolReachableNlri.BGP_SAFI_MPLS) {
            this.withdrawn = Collections.emptyList();
            this.vpnWithdrawn = prefixes;
        } else {
            this.withdrawn = prefixes;
            this.vpnWithdrawn = Collections.emptyList();
        }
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
                .add("withdrawn", this.withdrawn)
                .add("vpnWithdrawn", this.vpnWithdrawn)
                .toString();
    }
}
