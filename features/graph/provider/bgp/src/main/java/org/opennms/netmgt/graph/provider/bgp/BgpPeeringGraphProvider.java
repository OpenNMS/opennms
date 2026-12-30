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
package org.opennms.netmgt.graph.provider.bgp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.opennms.netmgt.graph.api.ImmutableGraph;
import org.opennms.netmgt.graph.api.generic.GenericEdge;
import org.opennms.netmgt.graph.api.generic.GenericGraph;
import org.opennms.netmgt.graph.api.generic.GenericProperties;
import org.opennms.netmgt.graph.api.generic.GenericVertex;
import org.opennms.netmgt.graph.api.info.DefaultGraphInfo;
import org.opennms.netmgt.graph.api.info.GraphInfo;
import org.opennms.netmgt.graph.api.service.GraphProvider;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterState;

/**
 * Builds a read-only graph of the BGP sessions reported over BMP. The routers monitored with BMP
 * and the nodes their peers resolve to are vertices backed by nodes. Peers that are no node become
 * one vertex per autonomous system, as a border router usually has more sessions to a neighboring
 * network than there is to tell apart on a map. Each session is an edge.
 *
 * <p>Registered as a bare {@link GraphProvider}; the graph service wraps it in a single-graph
 * container whose id defaults to the namespace, so it is served at {@code /api/v2/graphs/bgp/bgp}.</p>
 */
public class BgpPeeringGraphProvider implements GraphProvider {
    public static final String NAMESPACE = "bgp";

    /** Vertex property: router, node or as */
    public static final String KIND = "kind";
    /** Vertex property: the AS number of an autonomous system vertex */
    public static final String ASN = "asn";
    /** Edge property: the number of sessions the edge stands for */
    public static final String SESSIONS = "sessions";
    /** Edge property: how many of the sessions are up */
    public static final String SESSIONS_UP = "sessionsUp";
    /** Edge property: up if all sessions are up, down if none is, degraded otherwise */
    public static final String STATE = "state";

    private static final String LABEL = "BGP Peering";
    private static final String DESCRIPTION = "BGP sessions of the routers monitored with BMP.";

    private static final int PAGE = 1000;

    // More sessions than this are not a picture any more
    private static final int MAX_PEERS = 20_000;

    private final BmpRibQuery query;

    public BgpPeeringGraphProvider(final BmpRibQuery query) {
        this.query = Objects.requireNonNull(query);
    }

    private static final class Link {
        private final String source;
        private final String target;
        // By what identifies a session, with whether it is up and how it is labelled
        private final Map<String, Boolean> sessions = new LinkedHashMap<>();
        private final Map<String, String> labels = new LinkedHashMap<>();

        private Link(final String source, final String target) {
            this.source = source;
            this.target = target;
        }
    }

    @Override
    public ImmutableGraph<?, ?> loadGraph() {
        final GenericGraph.GenericGraphBuilder builder = GenericGraph.builder()
                .graphInfo(getGraphInfo())
                .id(NAMESPACE)
                .property(GenericProperties.Enrichment.RESOLVE_NODES, true)
                .property(GenericProperties.Enrichment.DEFAULT_STATUS, true);

        final Map<String, GenericVertex> vertices = new LinkedHashMap<>();
        final Map<Long, String> routerVertices = new LinkedHashMap<>();
        for (int offset = 0; ; offset += PAGE) {
            final List<BmpRouterState> routers = this.query.findRouters(null, PAGE, offset);
            for (final BmpRouterState router : routers) {
                final String label = router.nodeLabel != null ? router.nodeLabel : router.name != null ? router.name : router.sourceAddress;
                // A router that is a node shares its vertex with peers that resolve to the same node
                final String id = router.nodeId != null ? "node:" + router.nodeId : "router:" + router.id;
                final GenericVertex.GenericVertexBuilder vertex = GenericVertex.builder()
                        .namespace(NAMESPACE)
                        .id(id)
                        .property(GenericProperties.LABEL, label)
                        .property(KIND, "router");
                if (router.nodeId != null) {
                    vertex.property(GenericProperties.NODE_ID, String.valueOf(router.nodeId));
                }
                vertices.put(id, vertex.build());
                routerVertices.put(router.id, id);
            }
            if (routers.size() < PAGE) {
                break;
            }
        }

        // Sessions between the same two vertices are one edge: both ends of a session between two
        // monitored routers report it, and neighbors are usually reached over more than one session
        final Map<String, Link> links = new LinkedHashMap<>();
        for (int offset = 0; offset < MAX_PEERS; offset += PAGE) {
            final List<BmpPeerState> peers = this.query.findPeers(null, null, null, null, PAGE, offset);
            for (final BmpPeerState peer : peers) {
                final String routerVertex = routerVertices.get(peer.routerId);
                // The Loc-RIB is the router's own table
                if (routerVertex == null || "loc-rib".equals(peer.type)) {
                    continue;
                }

                final String peerVertex;
                if (peer.peerNodeId != null) {
                    peerVertex = "node:" + peer.peerNodeId;
                    vertices.computeIfAbsent(peerVertex, id -> GenericVertex.builder()
                            .namespace(NAMESPACE)
                            .id(id)
                            .property(GenericProperties.LABEL, peer.peerNodeLabel)
                            .property(GenericProperties.NODE_ID, String.valueOf(peer.peerNodeId))
                            .property(KIND, "node")
                            .build());
                } else {
                    peerVertex = "as:" + peer.asn;
                    vertices.computeIfAbsent(peerVertex, id -> GenericVertex.builder()
                            .namespace(NAMESPACE)
                            .id(id)
                            .property(GenericProperties.LABEL, peer.asName != null ? "AS" + peer.asn + " " + peer.asName : "AS" + peer.asn)
                            .property(KIND, "as")
                            .property(ASN, String.valueOf(peer.asn))
                            .build());
                }
                if (peerVertex.equals(routerVertex)) {
                    continue;
                }

                final boolean ordered = routerVertex.compareTo(peerVertex) < 0;
                final String source = ordered ? routerVertex : peerVertex;
                final String target = ordered ? peerVertex : routerVertex;
                final Link link = links.computeIfAbsent(source + "|" + target, key -> new Link(source, target));
                // A session between two monitored routers is reported by both, each naming the address
                // of the other as that of its peer. Counted once, and down if either says so.
                final String session = peer.localAddress == null || peer.address == null ? "peer:" + peer.id
                        : peer.localAddress.compareTo(peer.address) < 0 ? peer.localAddress + "|" + peer.address : peer.address + "|" + peer.localAddress;
                final boolean up = link.sessions.merge(session, peer.up, Boolean::logicalAnd);
                final String label = link.labels.getOrDefault(session, peer.address + (peer.distinguisher != null ? " (" + peer.distinguisher + ")" : ""));
                link.labels.put(session, label.replace(" down", "") + (up ? "" : " down"));
            }
            if (peers.size() < PAGE) {
                break;
            }
        }

        // Vertices first: an edge requires its endpoints to be present
        vertices.values().forEach(builder::addVertex);
        for (final Link link : links.values()) {
            final int sessions = link.sessions.size();
            final int sessionsUp = (int) link.sessions.values().stream().filter(up -> up).count();
            builder.addEdge(GenericEdge.builder()
                    .namespace(NAMESPACE)
                    .source(NAMESPACE, link.source)
                    .target(NAMESPACE, link.target)
                    .property(GenericProperties.LABEL, String.join(", ", link.labels.values()))
                    .property(SESSIONS, sessions)
                    .property(SESSIONS_UP, sessionsUp)
                    .property(STATE, sessionsUp == sessions ? "up" : sessionsUp == 0 ? "down" : "degraded")
                    .build());
        }

        builder.focus().all().apply();
        return builder.build();
    }

    @Override
    public GraphInfo getGraphInfo() {
        final DefaultGraphInfo graphInfo = new DefaultGraphInfo(NAMESPACE);
        graphInfo.setLabel(LABEL);
        graphInfo.setDescription(DESCRIPTION);
        return graphInfo;
    }
}
