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
package org.opennms.netmgt.telemetry.protocols.bmp.persistence.api;

import java.net.InetAddress;
import java.util.Objects;

/**
 * Identifies a BGP session of a monitored router, or its own table (Loc-RIB), which has an all-zero address.
 */
public final class BmpPeerKey {
    public static final int TYPE_GLOBAL = 0;
    public static final int TYPE_RD = 1;
    public static final int TYPE_LOCAL = 2;
    public static final int TYPE_LOC_RIB = 3;

    public final BmpRouterKey router;
    public final int type;
    public final long distinguisher;
    public final InetAddress address;

    // Not part of the identity, but known from every message about the peer
    public final long asn;
    public final InetAddress bgpId;

    public BmpPeerKey(final BmpRouterKey router, final int type, final long distinguisher, final InetAddress address,
                      final long asn, final InetAddress bgpId) {
        this.router = Objects.requireNonNull(router);
        this.type = type;
        this.distinguisher = distinguisher;
        this.address = Objects.requireNonNull(address);
        this.asn = asn;
        this.bgpId = bgpId;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) return true;
        if (!(o instanceof BmpPeerKey)) return false;
        final BmpPeerKey that = (BmpPeerKey) o;
        return this.type == that.type
                && this.distinguisher == that.distinguisher
                && this.router.equals(that.router)
                && this.address.equals(that.address);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.router, this.type, this.distinguisher, this.address);
    }

    @Override
    public String toString() {
        return this.router + "/" + this.type + "/" + Long.toUnsignedString(this.distinguisher) + "/" + this.address.getHostAddress();
    }
}
