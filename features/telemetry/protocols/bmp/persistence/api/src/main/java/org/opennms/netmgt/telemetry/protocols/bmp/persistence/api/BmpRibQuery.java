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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the stored state of monitored routers, their peers and routes.
 */
public interface BmpRibQuery {

    /** How a prefix given to {@link RouteFilter} is compared with the prefixes of routes. */
    enum Match {
        /** The routes for exactly this prefix */
        EXACT,
        /** The routes that cover the prefix or address, most specific first: what a router would forward by */
        COVERING,
        /** The routes within the prefix, itself included */
        MORE_SPECIFIC
    }

    class RouteFilter {
        public String prefix;
        public Match match = Match.COVERING;
        public Long peerId;
        public Long routerId;
        public Integer nodeId;
        public Integer rib;
        public Long originAs;
        /** Any AS on the path */
        public Long pathAs;
        /** Only for the history, in milliseconds since the epoch */
        public Long from;
        public Long to;
        public int limit = 100;
        public int offset = 0;
    }

    class NlriFilter {
        /** The name of the address family, such as evpn or ls-link */
        public String family;
        public Long peerId;
        public Long routerId;
        public Integer nodeId;
        public Integer rib;
        /** Fields the entries must have with exactly these values */
        public Map<String, String> match = new LinkedHashMap<>();
        /**
         * Fields that may hold an address of the device an entry is about. The first one that is an
         * address of an interface of a node, at the location of the router, gives the entry its node.
         */
        public List<String> nodeAddressFields = new ArrayList<>();
        public int limit = 100;
        public int offset = 0;
    }

    enum ChurnBy {
        PREFIX, ORIGIN_AS, PEER
    }

    BmpSummary getSummary();

    List<BmpRouterState> findRouters(Integer nodeId, int limit, int offset);

    BmpRouterState getRouter(long id);

    List<BmpPeerState> findPeers(Long routerId, Integer nodeId, Long asn, Boolean up, int limit, int offset);

    /** The peer with the number of routes in each of its RIBs, or null. */
    BmpPeerState getPeer(long id);

    /**
     * @throws IllegalArgumentException if the prefix of the filter is not an address or prefix
     */
    List<BmpRouteState> findRoutes(RouteFilter filter);

    /** The entries of the address families that are not made of prefixes, such as EVPN and BGP-LS. */
    List<BmpNlriState> findNlri(NlriFilter filter);

    /** The number of stored entries of each such address family. */
    Map<String, Long> countNlri();

    /** The changes to routes, newest first. Empty unless the persisting adapter keeps the history. */
    List<BmpRouteState> findRouteHistory(RouteFilter filter);

    /** What changed most often in the route history since the given time. */
    List<BmpChurn> findChurn(ChurnBy by, long sinceMillis, int limit);
}
