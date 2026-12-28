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
import java.util.Arrays;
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
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpNlriState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds a read-only graph of the link-state databases reported with BGP-LS over BMP: the routers
 * of the IGP as vertices and their adjacencies as edges. A node or link is usually reported by
 * more than one peer and RIB, and a link by both of its ends; each is shown once. A router that
 * reports an address a node has as an interface is a vertex backed by that node.
 *
 * <p>Registered as a bare {@link GraphProvider}; the graph service wraps it in a single-graph
 * container whose id defaults to the namespace, so it is served at {@code /api/v2/graphs/bgp-ls/bgp-ls}.</p>
 */
public class LinkStateGraphProvider implements GraphProvider {
    public static final String NAMESPACE = "bgp-ls";

    /** Vertex property: the identifier of the router in its IGP */
    public static final String IGP_ROUTER_ID = "igpRouterId";
    /** Vertex property: the IGP the router was learned from */
    public static final String PROTOCOL = "protocol";
    /** Edge property: the IGP metrics of the link, in each direction that reported one */
    public static final String IGP_METRIC = "igpMetric";

    private static final Logger LOG = LoggerFactory.getLogger(LinkStateGraphProvider.class);

    private static final String LABEL = "Link State (BGP-LS)";
    private static final String DESCRIPTION = "The IGP topology that routers monitored with BMP report with BGP-LS.";

    // Where a router of the IGP may give an address of its own: its router identifiers, and the
    // identifier OSPF knows it by, which is an address as well
    private static final List<String> NODE_ADDRESS_FIELDS = Arrays.asList("routerId", "routerIdV6", "igpRouterId");

    private static final int PAGE = 1000;

    // More entries than this are not a picture any more
    private static final int MAX_ENTRIES = 20_000;

    private final BmpRibQuery query;

    public LinkStateGraphProvider(final BmpRibQuery query) {
        this.query = Objects.requireNonNull(query);
    }

    private static final class Link {
        private final String source;
        private final String target;
        private final List<String> labels = new ArrayList<>();
        private final List<String> metrics = new ArrayList<>();

        private Link(final String source, final String target) {
            this.source = source;
            this.target = target;
        }
    }

    private List<BmpNlriState> entries(final String family) {
        final List<BmpNlriState> entries = new ArrayList<>();
        for (int offset = 0; offset < MAX_ENTRIES; offset += PAGE) {
            final BmpRibQuery.NlriFilter filter = new BmpRibQuery.NlriFilter();
            filter.family = family;
            filter.nodeAddressFields = NODE_ADDRESS_FIELDS;
            filter.limit = PAGE;
            filter.offset = offset;
            final List<BmpNlriState> page = this.query.findNlri(filter);
            entries.addAll(page);
            if (page.size() < PAGE) {
                return entries;
            }
        }
        LOG.warn("The link-state graph shows the first {} {} entries only", MAX_ENTRIES, family);
        return entries;
    }

    private static String text(final BmpNlriState entry, final String field) {
        final Object value = entry.data.get(field);
        return value == null ? null : value.toString();
    }

    private static String field(final String end, final String name) {
        return end.isEmpty() ? name : end + Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /**
     * Routers of separate routing domains may use the same identifier, so what tells the domains
     * apart is part of the vertex: the instance, the autonomous system and the BGP-LS identifier.
     *
     * @param end which node of the entry: none for a node, local or remote for a link
     */
    private static String vertexId(final BmpNlriState entry, final String end) {
        final String routerId = text(entry, field(end, "igpRouterId"));
        if (routerId == null) {
            return null;
        }
        final StringBuilder id = new StringBuilder(Objects.toString(text(entry, "identifier"), "0"));
        final String asn = text(entry, field(end, "asn"));
        if (asn != null) {
            id.append(":as").append(asn);
        }
        final String bgpLsId = text(entry, field(end, "bgpLsId"));
        if (bgpLsId != null) {
            id.append(":ls").append(bgpLsId);
        }
        return id.append(':').append(routerId).toString();
    }

    private static GenericVertex vertex(final String id, final String label, final String routerId, final String protocol, final Integer nodeId) {
        final GenericVertex.GenericVertexBuilder vertex = GenericVertex.builder()
                .namespace(NAMESPACE)
                .id(id)
                .property(GenericProperties.LABEL, label)
                .property(IGP_ROUTER_ID, routerId);
        if (nodeId != null) {
            vertex.property(GenericProperties.NODE_ID, String.valueOf(nodeId));
        }
        if (protocol != null) {
            vertex.property(PROTOCOL, protocol);
        }
        return vertex.build();
    }

    private static String pair(final String local, final String remote) {
        return (local.compareTo(remote) < 0 ? local + "|" + remote : remote + "|" + local) + "|";
    }

    /** What tells the link apart at one of its ends: an address of either family, or the identifier of an unnumbered link. */
    private static String address(final BmpNlriState entry, final String... fields) {
        for (final String field : fields) {
            final String value = text(entry, field);
            if (value != null) {
                return value;
            }
        }
        return "";
    }

    private static void metric(final Link link, final BmpNlriState entry) {
        final String metric = text(entry, "igpMetric");
        if (metric != null && !link.metrics.contains(metric)) {
            link.metrics.add(metric);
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
        for (final BmpNlriState node : this.entries("ls-node")) {
            final String id = vertexId(node, "");
            if (id == null) {
                continue;
            }
            final String routerId = text(node, "igpRouterId");
            final String name = text(node, "name");
            final String label = name != null ? name : node.entryNodeLabel != null ? node.entryNodeLabel : routerId;
            // Of the peers that report the node, any may be the one whose location has it as a node
            final GenericVertex known = vertices.get(id);
            if (known == null || (known.getNodeRef() == null && node.entryNodeId != null)) {
                vertices.put(id, vertex(id, label, routerId, text(node, "protocol"), node.entryNodeId));
            }
        }

        final Map<String, Link> links = new LinkedHashMap<>();
        final List<BmpNlriState> unaddressed = new ArrayList<>();
        for (final BmpNlriState entry : this.entries("ls-link")) {
            final String local = vertexId(entry, "local");
            final String remote = vertexId(entry, "remote");
            if (local == null || remote == null || local.equals(remote)) {
                continue;
            }
            // A link may be known before, or without, the nodes at its ends
            for (final String[] end : new String[][]{{local, "localIgpRouterId"}, {remote, "remoteIgpRouterId"}}) {
                final String routerId = text(entry, end[1]);
                vertices.computeIfAbsent(end[0], id -> vertex(id, routerId, routerId, text(entry, "protocol"), null));
            }

            final String localAddress = address(entry, "interfaceAddress", "interfaceAddressV6", "localLinkId");
            final String remoteAddress = address(entry, "neighborAddress", "neighborAddressV6", "remoteLinkId");
            if (localAddress.isEmpty() && remoteAddress.isEmpty()) {
                unaddressed.add(entry);
                continue;
            }

            // Both directions of an adjacency are one edge, parallel adjacencies are not
            final boolean ordered = local.compareTo(remote) < 0;
            final String key = pair(local, remote) + (ordered ? localAddress + "|" + remoteAddress : remoteAddress + "|" + localAddress);
            final Link link = links.computeIfAbsent(key, k -> new Link(ordered ? local : remote, ordered ? remote : local));
            final String label = ordered ? localAddress + " - " + remoteAddress : remoteAddress + " - " + localAddress;
            if (!link.labels.contains(label)) {
                link.labels.add(label);
            }
            metric(link, entry);
        }

        // A direction reported without addresses, as that from the pseudonode of a network to its
        // routers is, belongs to the adjacency the other direction made, if there is one
        for (final BmpNlriState entry : unaddressed) {
            final String local = vertexId(entry, "local");
            final String remote = vertexId(entry, "remote");
            final String pair = pair(local, remote);
            final boolean ordered = local.compareTo(remote) < 0;
            final Link link = links.entrySet().stream()
                    .filter(known -> known.getKey().startsWith(pair))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElseGet(() -> links.computeIfAbsent(pair + "|", k -> new Link(ordered ? local : remote, ordered ? remote : local)));
            metric(link, entry);
        }

        // Vertices first: an edge requires its endpoints to be present
        vertices.values().forEach(builder::addVertex);
        for (final Map.Entry<String, Link> entry : links.entrySet()) {
            final Link link = entry.getValue();
            final GenericEdge.GenericEdgeBuilder edge = GenericEdge.builder()
                    .namespace(NAMESPACE)
                    // Named by its addresses as well, so that parallel adjacencies stay apart
                    .id(entry.getKey())
                    .source(NAMESPACE, link.source)
                    .target(NAMESPACE, link.target)
                    .property(GenericProperties.LABEL, String.join(", ", link.labels));
            if (!link.metrics.isEmpty()) {
                edge.property(IGP_METRIC, String.join("/", link.metrics));
            }
            builder.addEdge(edge.build());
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
