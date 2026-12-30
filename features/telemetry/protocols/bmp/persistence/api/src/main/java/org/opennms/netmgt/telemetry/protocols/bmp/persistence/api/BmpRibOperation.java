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
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * A change to the stored state of monitored routers, their peers and routes.
 */
public abstract class BmpRibOperation {
    /** rib values of {@link RouteAnnounced} and {@link RouteWithdrawn} */
    public static final int RIB_ADJ_IN_PRE_POLICY = 0;
    public static final int RIB_ADJ_IN_POST_POLICY = 1;
    public static final int RIB_ADJ_OUT_PRE_POLICY = 2;
    public static final int RIB_ADJ_OUT_POST_POLICY = 3;
    public static final int RIB_LOC = 4;

    /** safi values of {@link RouteAnnounced} and {@link RouteWithdrawn}, as BGP numbers them */
    public static final int SAFI_UNICAST = 1;
    public static final int SAFI_LABELED_UNICAST = 4;
    public static final int SAFI_VPN = 128;

    public final Instant timestamp;

    private BmpRibOperation(final Instant timestamp) {
        this.timestamp = Objects.requireNonNull(timestamp);
    }

    public abstract BmpRouterKey router();

    /** The router opened its BMP session. Whatever was known about its peers and routes is void. */
    public static final class RouterConnected extends BmpRibOperation {
        public final BmpRouterKey router;
        public final String systemId;
        public final String name;
        public final String description;

        public RouterConnected(final Instant timestamp, final BmpRouterKey router, final String systemId, final String name, final String description) {
            super(timestamp);
            this.router = Objects.requireNonNull(router);
            this.systemId = systemId;
            this.name = name;
            this.description = description;
        }

        @Override
        public BmpRouterKey router() {
            return this.router;
        }
    }

    /**
     * The operations that follow for the router belong to this BMP session. A session that began
     * after the one the router is known by replaces it, and what was known of its peers and routes
     * is void. Operations of a session that was replaced are ignored.
     */
    public static final class RouterSession extends BmpRibOperation {
        public final BmpRouterKey router;
        /** When the session was accepted, in milliseconds since the epoch */
        public final long session;

        public RouterSession(final Instant timestamp, final BmpRouterKey router, final long session) {
            super(timestamp);
            this.router = Objects.requireNonNull(router);
            this.session = session;
        }

        @Override
        public BmpRouterKey router() {
            return this.router;
        }
    }

    /** The BMP session ended, announced or not. Peers and routes are no longer known to be current. */
    public static final class RouterDisconnected extends BmpRibOperation {
        public final BmpRouterKey router;
        public final String reason;

        public RouterDisconnected(final Instant timestamp, final BmpRouterKey router, final String reason) {
            super(timestamp);
            this.router = Objects.requireNonNull(router);
            this.reason = reason;
        }

        @Override
        public BmpRouterKey router() {
            return this.router;
        }
    }

    /**
     * What is known about a router that sends messages: the system holding its session, its BGP
     * identifier and the node it resolves to. Values that are null leave what is stored untouched.
     */
    public static final class RouterIdentified extends BmpRibOperation {
        public final BmpRouterKey router;
        public final String systemId;
        public final InetAddress bgpId;
        public final Integer nodeId;

        public RouterIdentified(final Instant timestamp, final BmpRouterKey router, final String systemId, final InetAddress bgpId, final Integer nodeId) {
            super(timestamp);
            this.router = Objects.requireNonNull(router);
            this.systemId = systemId;
            this.bgpId = bgpId;
            this.nodeId = nodeId;
        }

        @Override
        public BmpRouterKey router() {
            return this.router;
        }
    }

    /** A peer session was established. Routes of an earlier session of the peer are void. */
    public static final class PeerUp extends BmpRibOperation {
        public final BmpPeerKey peer;
        public final String hostname;
        public final String tableName;
        public final InetAddress localAddress;
        public final Integer localPort;
        public final Integer remotePort;
        public final Long localAsn;
        public final InetAddress localBgpId;
        public final Integer holdTimeSent;
        public final Integer holdTimeReceived;
        public final String capabilitiesSent;
        public final String capabilitiesReceived;

        public PeerUp(final Instant timestamp, final BmpPeerKey peer, final String hostname, final String tableName,
                      final InetAddress localAddress, final Integer localPort, final Integer remotePort,
                      final Long localAsn, final InetAddress localBgpId, final Integer holdTimeSent,
                      final Integer holdTimeReceived, final String capabilitiesSent, final String capabilitiesReceived) {
            super(timestamp);
            this.peer = Objects.requireNonNull(peer);
            this.hostname = hostname;
            this.tableName = tableName;
            this.localAddress = localAddress;
            this.localPort = localPort;
            this.remotePort = remotePort;
            this.localAsn = localAsn;
            this.localBgpId = localBgpId;
            this.holdTimeSent = holdTimeSent;
            this.holdTimeReceived = holdTimeReceived;
            this.capabilitiesSent = capabilitiesSent;
            this.capabilitiesReceived = capabilitiesReceived;
        }

        @Override
        public BmpRouterKey router() {
            return this.peer.router;
        }
    }

    public static final class PeerDown extends BmpRibOperation {
        public final BmpPeerKey peer;
        public final String reason;

        public PeerDown(final Instant timestamp, final BmpPeerKey peer, final String reason) {
            super(timestamp);
            this.peer = Objects.requireNonNull(peer);
            this.reason = reason;
        }

        @Override
        public BmpRouterKey router() {
            return this.peer.router;
        }
    }

    public static final class RouteAnnounced extends BmpRibOperation {
        public final BmpPeerKey peer;
        public final int rib;
        public final int safi;
        public final long distinguisher;
        public final InetAddress prefix;
        public final int length;
        public final long pathId;
        public final String labels;
        public final BmpPathAttributes attributes;

        public RouteAnnounced(final Instant timestamp, final BmpPeerKey peer, final int rib, final int safi, final long distinguisher,
                              final InetAddress prefix, final int length, final long pathId, final String labels,
                              final BmpPathAttributes attributes) {
            super(timestamp);
            this.peer = Objects.requireNonNull(peer);
            this.rib = rib;
            this.safi = safi;
            this.distinguisher = distinguisher;
            this.prefix = Objects.requireNonNull(prefix);
            this.length = length;
            this.pathId = pathId;
            this.labels = labels;
            this.attributes = Objects.requireNonNull(attributes);
        }

        @Override
        public BmpRouterKey router() {
            return this.peer.router;
        }
    }

    public static final class RouteWithdrawn extends BmpRibOperation {
        public final BmpPeerKey peer;
        public final int rib;
        public final int safi;
        public final long distinguisher;
        public final InetAddress prefix;
        public final int length;
        public final long pathId;

        public RouteWithdrawn(final Instant timestamp, final BmpPeerKey peer, final int rib, final int safi, final long distinguisher,
                              final InetAddress prefix, final int length, final long pathId) {
            super(timestamp);
            this.peer = Objects.requireNonNull(peer);
            this.rib = rib;
            this.safi = safi;
            this.distinguisher = distinguisher;
            this.prefix = Objects.requireNonNull(prefix);
            this.length = length;
            this.pathId = pathId;
        }

        @Override
        public BmpRouterKey router() {
            return this.peer.router;
        }
    }

    /**
     * An entry of an address family that is not made of prefixes was announced, such as an EVPN route
     * or a node of a link-state database. Stored as it is given: supporting another address family
     * takes a name for it and the fields it has, and no change to the store.
     */
    public static final class NlriAnnounced extends BmpRibOperation {
        public final BmpPeerKey peer;
        public final int rib;
        public final String family;
        /** What identifies the entry within its family, the same in its withdrawal */
        public final byte[] key;
        public final long pathId;
        /** The fields of the entry by name. Values are strings, numbers or booleans; null values are left out. */
        public final Map<String, Object> data;
        public final BmpPathAttributes attributes;

        public NlriAnnounced(final Instant timestamp, final BmpPeerKey peer, final int rib, final String family, final byte[] key,
                             final long pathId, final Map<String, Object> data, final BmpPathAttributes attributes) {
            super(timestamp);
            this.peer = Objects.requireNonNull(peer);
            this.rib = rib;
            this.family = Objects.requireNonNull(family);
            this.key = Objects.requireNonNull(key);
            this.pathId = pathId;
            this.data = Objects.requireNonNull(data);
            this.attributes = Objects.requireNonNull(attributes);
        }

        @Override
        public BmpRouterKey router() {
            return this.peer.router;
        }
    }

    public static final class NlriWithdrawn extends BmpRibOperation {
        public final BmpPeerKey peer;
        public final int rib;
        public final String family;
        public final byte[] key;
        public final long pathId;

        public NlriWithdrawn(final Instant timestamp, final BmpPeerKey peer, final int rib, final String family, final byte[] key, final long pathId) {
            super(timestamp);
            this.peer = Objects.requireNonNull(peer);
            this.rib = rib;
            this.family = Objects.requireNonNull(family);
            this.key = Objects.requireNonNull(key);
            this.pathId = pathId;
        }

        @Override
        public BmpRouterKey router() {
            return this.peer.router;
        }
    }
}
