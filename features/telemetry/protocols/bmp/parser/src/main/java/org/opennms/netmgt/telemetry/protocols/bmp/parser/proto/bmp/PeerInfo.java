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
package org.opennms.netmgt.telemetry.protocols.bmp.parser.proto.bmp;

import java.util.HashMap;
import java.util.Map;

/**
 * Session state learned from the OPEN messages of a Peer Up notification.
 */
public class PeerInfo {
    private static final int ADD_PATH_RECEIVE = 1;
    private static final int ADD_PATH_SEND = 2;

    private static class AddPath {
        private int sent;
        private int received;
    }

    private final Map<Long, AddPath> addPath = new HashMap<>();

    private static long key(final int afi, final int safi) {
        return ((long) afi << 8) | safi;
    }

    public void addPathCapability(final int afi, final int safi, final int sendReceive, final boolean sentOpen) {
        final AddPath entry = this.addPath.computeIfAbsent(key(afi, safi), k -> new AddPath());
        if (sentOpen) {
            entry.sent = sendReceive;
        } else {
            entry.received = sendReceive;
        }
    }

    /**
     * Whether NLRI of the given family carries a path identifier in the RIB view described by the flags.
     */
    public boolean isAddPathEnabled(final int afi, final int safi, final PeerFlags flags) {
        final AddPath entry = this.addPath.get(key(afi, safi));
        if (entry == null) {
            return false;
        }
        if (flags.locRib) {
            // The OPEN messages of a Loc-RIB peer are fabricated by the router and identical
            return entry.sent != 0 || entry.received != 0;
        }
        if (flags.adjOut) {
            return (entry.sent & ADD_PATH_SEND) != 0 && (entry.received & ADD_PATH_RECEIVE) != 0;
        }
        return (entry.sent & ADD_PATH_RECEIVE) != 0 && (entry.received & ADD_PATH_SEND) != 0;
    }
}
