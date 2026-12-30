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
package org.opennms.netmgt.telemetry.protocols.bmp.adapter;

import static org.opennms.netmgt.telemetry.protocols.bmp.adapter.BmpAdapterTools.address;
import static org.opennms.netmgt.telemetry.protocols.bmp.adapter.BmpAdapterTools.uint32;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPathAttributes;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterKey;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.google.common.base.Strings;
import com.google.common.primitives.Ints;

/**
 * Turns the messages of a router into changes to the stored routers, peers and routes.
 */
final class BmpRibMapper {

    private BmpRibMapper() {
    }

    static BmpPeerKey peerKey(final BmpRouterKey router, final Transport.Peer peer) {
        return new BmpPeerKey(router,
                peer.getTypeValue(),
                peer.getDistinguisher(),
                BmpAdapterCommon.peerAddress(peer),
                uint32(peer.getAs()),
                peer.hasId() ? address(peer.getId()) : null);
    }

    static int rib(final Transport.Peer peer) {
        if (peer.getType() == Transport.Peer.Type.LOC_RIB_INSTANCE) {
            return BmpRibOperation.RIB_LOC;
        }
        final boolean postPolicy = peer.getPeerFlags().getPolicy() == Transport.Peer.PeerFlags.Policy.POST_POLICY;
        if (peer.getPeerFlags().getAdjRibOut()) {
            return postPolicy ? BmpRibOperation.RIB_ADJ_OUT_POST_POLICY : BmpRibOperation.RIB_ADJ_OUT_PRE_POLICY;
        }
        return postPolicy ? BmpRibOperation.RIB_ADJ_IN_POST_POLICY : BmpRibOperation.RIB_ADJ_IN_PRE_POLICY;
    }

    /**
     * @param received when the message was received, used where the router gives no time of its own
     */
    static void map(final Transport.Message message, final BmpRouterKey router, final String systemId, final Instant received, final List<BmpRibOperation> operations) {
        switch (message.getPacketCase()) {
            case INITIATION: {
                final Transport.InitiationPacket initiation = message.getInitiation();
                operations.add(new BmpRibOperation.RouterConnected(received, router, systemId,
                        Strings.emptyToNull(!Strings.isNullOrEmpty(initiation.getSysName()) ? initiation.getSysName() : initiation.getHostname()),
                        Strings.emptyToNull(String.join("\n", initiation.getSysDescList()))));
                break;
            }
            case TERMINATION:
                operations.add(new BmpRibOperation.RouterDisconnected(received, router,
                        "Terminated by the router: " + BmpPeerStatusAdapter.terminationReason(message.getTermination().getReason())));
                break;

            case PEER_UP: {
                final Transport.PeerUpPacket peerUp = message.getPeerUp();
                final Transport.Peer peer = peerUp.getPeer();
                operations.add(new BmpRibOperation.PeerUp(timestamp(peer, received), peerKey(router, peer),
                        Strings.emptyToNull(peer.getHostname()),
                        Strings.emptyToNull(peerUp.getTableName()),
                        peerUp.hasLocalAddress() ? address(peerUp.getLocalAddress()) : null,
                        peerUp.getLocalPort(),
                        peerUp.getRemotePort(),
                        peerUp.hasSendMsg() ? uint32(peerUp.getSendMsg().getAs()) : null,
                        peerUp.hasSendMsg() && peerUp.getSendMsg().hasId() ? address(peerUp.getSendMsg().getId()) : null,
                        peerUp.hasSendMsg() ? peerUp.getSendMsg().getHoldTime() : null,
                        peerUp.hasRecvMsg() ? peerUp.getRecvMsg().getHoldTime() : null,
                        capabilities(peerUp.getSendMsg()),
                        capabilities(peerUp.getRecvMsg())));
                break;
            }
            case PEER_DOWN: {
                final Transport.PeerDownPacket peerDown = message.getPeerDown();
                operations.add(new BmpRibOperation.PeerDown(timestamp(peerDown.getPeer(), received), peerKey(router, peerDown.getPeer()), BmpPeerStatusAdapter.error(peerDown)));
                break;
            }
            case ROUTE_MONITORING:
                mapRoutes(message.getRouteMonitoring(), router, received, operations);
                break;

            default:
                break;
        }
    }

    private static void mapRoutes(final Transport.RouteMonitoringPacket routeMonitoring, final BmpRouterKey router, final Instant received, final List<BmpRibOperation> operations) {
        final BmpPeerKey peer = peerKey(router, routeMonitoring.getPeer());
        final int rib = rib(routeMonitoring.getPeer());

        // IPv4 unicast routes are carried in the message itself, every other family in MP_REACH and MP_UNREACH
        final List<Route> withdrawn = new ArrayList<>();
        final List<Route> announced = new ArrayList<>();
        routeMonitoring.getWithdrawsList().forEach(route -> withdrawn.add(new Route(BmpRibOperation.SAFI_UNICAST, route)));
        routeMonitoring.getReachablesList().forEach(route -> announced.add(new Route(BmpRibOperation.SAFI_UNICAST, route)));
        for (final Transport.RouteMonitoringPacket.PathAttribute attribute : routeMonitoring.getAttributesList()) {
            if (attribute.hasMpReachNrli()) {
                final int safi = attribute.getMpReachNrli().getSafi();
                attribute.getMpReachNrli().getAdvertisedList().forEach(route -> announced.add(new Route(safi, route)));
                attribute.getMpReachNrli().getVpnAdvertisedList().forEach(route -> announced.add(new Route(BmpRibOperation.SAFI_VPN, route)));
            } else if (attribute.hasMpUnreachNrli()) {
                final int safi = attribute.getMpUnreachNrli().getSafi();
                attribute.getMpUnreachNrli().getWithdrawnList().forEach(route -> withdrawn.add(new Route(safi, route)));
                attribute.getMpUnreachNrli().getVpnWithdrawnList().forEach(route -> withdrawn.add(new Route(BmpRibOperation.SAFI_VPN, route)));
            }
        }

        // The address families that are not made of prefixes, each mapped by its own class
        final List<BmpRibOperation> announcedEntries = new ArrayList<>();
        final BmpPathAttributes[] entryAttributes = new BmpPathAttributes[1];
        final BmpAddressFamily.Entries entries = new BmpAddressFamily.Entries() {
            @Override
            public void announced(final String family, final byte[] key, final long pathId, final Map<String, Object> data) {
                if (entryAttributes[0] == null) {
                    entryAttributes[0] = attributes(routeMonitoring);
                }
                announcedEntries.add(new BmpRibOperation.NlriAnnounced(received, peer, rib, family, key, pathId, data, entryAttributes[0]));
            }

            @Override
            public void withdrawn(final String family, final byte[] key, final long pathId) {
                operations.add(new BmpRibOperation.NlriWithdrawn(received, peer, rib, family, key, pathId));
            }
        };
        for (final Transport.RouteMonitoringPacket.PathAttribute attribute : routeMonitoring.getAttributesList()) {
            for (final BmpAddressFamily family : BmpAddressFamily.ALL) {
                if (attribute.hasMpUnreachNrli()) {
                    family.withdrawn(attribute.getMpUnreachNrli(), entries);
                } else if (attribute.hasMpReachNrli()) {
                    family.announced(attribute.getMpReachNrli(), routeMonitoring, entries);
                }
            }
        }
        operations.addAll(announcedEntries);

        for (final Route withdrawal : withdrawn) {
            final Transport.RouteMonitoringPacket.Route route = withdrawal.route;
            operations.add(new BmpRibOperation.RouteWithdrawn(received, peer, rib, withdrawal.safi, route.getDistinguisher(), address(route.getPrefix()), route.getLength(), route.getPathId()));
        }

        if (!announced.isEmpty()) {
            final BmpPathAttributes attributes = attributes(routeMonitoring);
            for (final Route announcement : announced) {
                final Transport.RouteMonitoringPacket.Route route = announcement.route;
                operations.add(new BmpRibOperation.RouteAnnounced(received, peer, rib, announcement.safi, route.getDistinguisher(), address(route.getPrefix()), route.getLength(), route.getPathId(),
                        Strings.emptyToNull(route.getLabels()), attributes));
            }
        }
    }

    /** A prefix with the address family it was sent in: a peer may hold the same prefix in several. */
    private static final class Route {
        private final int safi;
        private final Transport.RouteMonitoringPacket.Route route;

        private Route(final int safi, final Transport.RouteMonitoringPacket.Route route) {
            // Releases before 38 do not say which
            this.safi = safi != 0 ? safi : BmpRibOperation.SAFI_UNICAST;
            this.route = route;
        }
    }

    static BmpPathAttributes attributes(final Transport.RouteMonitoringPacket routeMonitoring) {
        String origin = null;
        final StringBuilder asPath = new StringBuilder();
        final List<Long> asns = new ArrayList<>();
        int asPathLength = 0;
        Long originAs = null;
        InetAddress nextHop = null;
        InetAddress mpNextHop = null;
        Long med = null;
        Long localPref = null;
        String aggregator = null;
        String communities = null;
        final List<String> extCommunities = new ArrayList<>();
        String largeCommunities = null;
        String clusterList = null;
        InetAddress originatorId = null;
        boolean atomicAggregate = false;

        for (final Transport.RouteMonitoringPacket.PathAttribute attribute : routeMonitoring.getAttributesList()) {
            switch (attribute.getValueCase()) {
                case ORIGIN:
                    origin = attribute.getOrigin().name().toLowerCase();
                    break;
                case AS_PATH:
                    for (final Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment segment : attribute.getAsPath().getSegmentsList()) {
                        final boolean set = segment.getType() == Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_SET;
                        final boolean confederation = segment.getType() == Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_CONFED_SEQUENCE
                                || segment.getType() == Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_CONFED_SET;
                        if (asPath.length() > 0) {
                            asPath.append(' ');
                        }
                        asPath.append(set ? "{" : confederation ? "(" : "")
                                .append(segment.getPathsList().stream().map(as -> Long.toString(uint32(as))).collect(Collectors.joining(" ")))
                                .append(set ? "}" : confederation ? ")" : "");
                        // Confederation members are neither part of the path length nor an origin
                        if (!confederation && segment.getPathsCount() > 0) {
                            segment.getPathsList().forEach(as -> asns.add(uint32(as)));
                            asPathLength += set ? 1 : segment.getPathsCount();
                            originAs = uint32(segment.getPaths(segment.getPathsCount() - 1));
                        }
                    }
                    break;
                case NEXT_HOP:
                    nextHop = address(attribute.getNextHop().getAddress());
                    break;
                case MPREACHNRLI:
                    if (attribute.getMpReachNrli().hasNextHop()) {
                        mpNextHop = address(attribute.getMpReachNrli().getNextHop());
                    }
                    break;
                case MULTI_EXIT_DISC:
                    med = uint32(attribute.getMultiExitDisc().getDiscriminator());
                    break;
                case LOCAL_PREF:
                    localPref = uint32(attribute.getLocalPref().getPreference());
                    break;
                case AGGREGATOR:
                    aggregator = uint32(attribute.getAggregator().getAs()) + " " + BmpAdapterTools.addressAsStr(attribute.getAggregator().getAddress());
                    break;
                case COMMUNITIES:
                    communities = attribute.getCommunities().getCommunitiesList().stream().map(BmpAdapterTools::asAttr).collect(Collectors.joining(" "));
                    break;
                case EXTENDED_COMMUNITIES:
                    attribute.getExtendedCommunities().getExtendedCommunitiesList().forEach(c -> extCommunities.add(c.getType() + "=" + c.getValue()));
                    break;
                case EXTENDED_V6_COMMUNITIES:
                    attribute.getExtendedV6Communities().getExtendedCommunitiesList().forEach(c -> extCommunities.add(c.getType() + "=" + c.getValue()));
                    break;
                case LARGE_COMMUNITIES:
                    largeCommunities = attribute.getLargeCommunities().getLargeCommunitiesList().stream()
                            .map(c -> uint32(c.getGlobalAdministrator()) + ":" + uint32(c.getLocalDataPart1()) + ":" + uint32(c.getLocalDataPart2()))
                            .collect(Collectors.joining(" "));
                    break;
                case CLUSTER_LIST:
                    clusterList = attribute.getClusterList().getClusterIdList().stream().map(BmpAdapterTools::addressAsStr).collect(Collectors.joining(" "));
                    break;
                case ORIGINATOR_ID:
                    originatorId = InetAddressUtils.getInetAddress(Ints.toByteArray(attribute.getOriginatorId()));
                    break;
                case ATOMIC_AGGREGATE:
                    atomicAggregate = true;
                    break;
                default:
                    break;
            }
        }

        // Routes of other families than IPv4 unicast carry their next hop in MP_REACH
        if (nextHop == null) {
            nextHop = mpNextHop;
        }
        final String extCommunityList = extCommunities.isEmpty() ? null : String.join(" ", extCommunities);

        // The identity of the set is its content, so that peers announcing the same attributes share one row
        final String content = String.join("|", String.valueOf(origin), asPath, String.valueOf(nextHop), String.valueOf(med),
                String.valueOf(localPref), String.valueOf(aggregator), String.valueOf(communities), String.valueOf(extCommunityList),
                String.valueOf(largeCommunities), String.valueOf(clusterList), String.valueOf(originatorId), String.valueOf(atomicAggregate));

        return new BmpPathAttributes(UUID.nameUUIDFromBytes(content.getBytes(StandardCharsets.UTF_8)), origin, asPath.toString(), asns,
                asPathLength, originAs, nextHop, med, localPref, aggregator, communities, extCommunityList, largeCommunities,
                clusterList, originatorId, atomicAggregate);
    }

    private static String capabilities(final Transport.PeerUpPacket.OpenMessage open) {
        return Strings.emptyToNull(open.getCapabilities().getCapabilityList().stream()
                .map(c -> BmpAdapterCommon.generateCapabilityMessage(c.getCode(), c.getValue()))
                .collect(Collectors.joining(", ")));
    }

    private static Instant timestamp(final Transport.Peer peer, final Instant received) {
        return peer.hasTimestamp() && peer.getTimestamp().getSeconds() > 0
                ? Instant.ofEpochSecond(peer.getTimestamp().getSeconds(), peer.getTimestamp().getNanos())
                : received;
    }
}
