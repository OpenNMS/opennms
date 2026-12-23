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
package org.opennms.netmgt.graph.provider.enlinkd;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.opennms.netmgt.enlinkd.service.api.ProtocolSupported;
import org.opennms.netmgt.graph.api.ImmutableGraphContainer;
import org.opennms.netmgt.graph.api.VertexRef;
import org.opennms.netmgt.graph.api.focus.Focus;
import org.opennms.netmgt.graph.api.focus.FocusStrategy;
import org.opennms.netmgt.graph.api.generic.GenericEdge;
import org.opennms.netmgt.graph.api.generic.GenericGraph;
import org.opennms.netmgt.graph.api.generic.GenericGraphContainer;
import org.opennms.netmgt.graph.api.generic.GenericProperties;
import org.opennms.netmgt.graph.api.generic.GenericVertex;
import org.opennms.netmgt.graph.api.info.DefaultGraphContainerInfo;
import org.opennms.netmgt.graph.api.info.DefaultGraphInfo;
import org.opennms.netmgt.graph.api.info.GraphContainerInfo;
import org.opennms.netmgt.graph.api.info.GraphInfo;
import org.opennms.netmgt.graph.api.service.GraphContainerProvider;
import org.opennms.netmgt.topologies.service.api.OnmsTopology;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyDao;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyEdge;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyPort;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyVertex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Serves the Enhanced Linkd topologies as the {@code enlinkd} graph container,
 * one graph per protocol view, read from the {@link OnmsTopologyDao} the daemon
 * publishes to.
 *
 * <p>Container id, namespaces, and vertex and edge properties match what the
 * topology map bridge used to produce. An edge that cannot be placed (no id, or
 * an endpoint its protocol did not report) is left out, and each load logs one
 * count of them per protocol.</p>
 */
public class EnlinkdGraphContainerProvider implements GraphContainerProvider {

    public static final String CONTAINER_ID = "enlinkd";
    public static final String NAMESPACE = "nodes";

    /** Edge properties, present only where discovery resolved them. */
    public interface Properties {
        String SOURCE_IFINDEX = "sourceIfIndex";
        String TARGET_IFINDEX = "targetIfIndex";
        String DISCOVERY_PROTOCOL = "discoveryProtocol";
    }

    private static final Logger LOG = LoggerFactory.getLogger(EnlinkdGraphContainerProvider.class);

    private static final String LABEL = "Enlinkd Graphs";
    private static final String DESCRIPTION = "Displays the topologies discovered by Enhanced Linkd.";

    /** One graph of the container; the first is the primary. Order is the listing order. */
    static final class View {
        final String namespace;
        final String label;
        final String description;
        final Set<ProtocolSupported> protocols;

        View(final String name, final String label, final String description, final ProtocolSupported... protocols) {
            this.namespace = name == null ? NAMESPACE : NAMESPACE + ":" + name;
            this.label = label;
            this.description = description;
            this.protocols = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(protocols)));
        }

        GraphInfo graphInfo() {
            final DefaultGraphInfo info = new DefaultGraphInfo(namespace);
            info.setLabel(label);
            info.setDescription(description);
            return info;
        }
    }

    static final List<View> VIEWS = Collections.unmodifiableList(Arrays.asList(
            new View(null, "All",
                    "This Topology Provider displays the topology information discovered by the Enhanced Linkd daemon. It uses the SNMP information of several protocols like OSPF, ISIS, LLDP and CDP to generate an overall topology.",
                    ProtocolSupported.NODES, ProtocolSupported.LLDP, ProtocolSupported.CDP, ProtocolSupported.BRIDGE,
                    ProtocolSupported.OSPF, ProtocolSupported.ISIS, ProtocolSupported.USERDEFINED),
            new View("Cdp", "Cdp",
                    "This Topology Provider displays the Cisco Discovery Protocol topology information discovered by the Enhanced Linkd daemon.",
                    ProtocolSupported.CDP),
            new View("Lldp", "Lldp",
                    "This Topology Provider displays the Link Layer Discovery Protocol topology information discovered by the Enhanced Linkd daemon.",
                    ProtocolSupported.LLDP),
            new View("Layer2", "Layer2",
                    "This Topology Provider displays the Layer2 CDP and LLDP combined topology information discovered by Enhanced Linkd daemon.",
                    ProtocolSupported.CDP, ProtocolSupported.LLDP),
            new View("Bridge", "Bridge",
                    "This Topology Provider displays the Bridge topology information discovered by Enhanced Linkd daemon.",
                    ProtocolSupported.BRIDGE),
            new View("Ospf", "Ospf",
                    "This Topology Provider displays the OSPF topology information discovered by the Enhanced Linkd daemon.",
                    ProtocolSupported.OSPF),
            new View("Isis", "Isis",
                    "This Topology Provider displays the IS-IS topology information discovered by the Enhanced Linkd daemon.",
                    ProtocolSupported.ISIS),
            new View("Layer3", "Layer3",
                    "This Topology Provider displays the Layer3 OSPF and ISIS combined topology information discovered by Enhanced Linkd daemon.",
                    ProtocolSupported.OSPF, ProtocolSupported.ISIS),
            new View("UserDefined", "UserDefined",
                    "This Topology Provider displays the User Defined topology information.",
                    ProtocolSupported.USERDEFINED),
            new View("OspfArea", "OspfArea",
                    "This Topology Provider displays the OSPF AREA topology information discovered by the Enhanced Linkd daemon.",
                    ProtocolSupported.OSPFAREA),
            new View("NetworkRouter", "NetworkRouter",
                    "This Topology Provider displays Sub Networks and Routers informations discovered by Enhanced Linkd.",
                    ProtocolSupported.NETWORKROUTER)));

    private final OnmsTopologyDao onmsTopologyDao;

    public EnlinkdGraphContainerProvider(final OnmsTopologyDao onmsTopologyDao) {
        this.onmsTopologyDao = Objects.requireNonNull(onmsTopologyDao);
    }

    @Override
    public ImmutableGraphContainer<?> loadGraphContainer() {
        final GenericGraphContainer.GenericGraphContainerBuilder builder = GenericGraphContainer.builder()
                .id(CONTAINER_ID)
                .label(LABEL)
                .description(DESCRIPTION);
        // Skipped edges per protocol: { without an id, with a missing endpoint }.
        final Map<ProtocolSupported, int[]> skipped = new EnumMap<>(ProtocolSupported.class);
        for (final View view : VIEWS) {
            builder.addGraph(loadGraph(view, skipped));
        }
        skipped.forEach((protocol, counts) -> {
            if (counts[0] + counts[1] > 0) {
                LOG.info("loadGraphContainer: {}: skipped {} edges without an id and {} edges with an endpoint missing from the topology",
                        protocol, counts[0], counts[1]);
            }
        });
        return builder.build();
    }

    @Override
    public GraphContainerInfo getContainerInfo() {
        final DefaultGraphContainerInfo info = new DefaultGraphContainerInfo(CONTAINER_ID);
        info.setLabel(LABEL);
        info.setDescription(DESCRIPTION);
        for (final View view : VIEWS) {
            info.addGraphInfo(view.graphInfo());
        }
        return info;
    }

    private GenericGraph loadGraph(final View view, final Map<ProtocolSupported, int[]> skipped) {
        // A vertex shared by several protocols keeps the attributes of the first
        // one that reported it. An edge id repeated by a later protocol replaces
        // the earlier edge in place.
        final Map<String, OnmsTopologyVertex> vertices = new LinkedHashMap<>();
        final Map<String, Set<ProtocolSupported>> protocolsByVertex = new LinkedHashMap<>();
        final Map<String, GenericEdge> edges = new LinkedHashMap<>();
        String defaultVertexId = null;
        boolean defaultVertexDecided = false;

        for (final ProtocolSupported protocol : view.protocols) {
            final OnmsTopology topology;
            try {
                topology = onmsTopologyDao.getTopology(protocol.name());
            } catch (final IllegalArgumentException e) {
                LOG.info("loadGraph: {}: protocol not supported: {}", view.namespace, protocol);
                continue;
            }
            // A protocol is in several views; count its skipped edges once per load.
            final int[] counts = new int[2];
            skipped.putIfAbsent(protocol, counts);
            final Set<String> reported = new LinkedHashSet<>();
            for (final OnmsTopologyVertex vertex : topology.getVertices()) {
                vertices.putIfAbsent(vertex.getId(), vertex);
                protocolsByVertex.computeIfAbsent(vertex.getId(), id -> EnumSet.noneOf(ProtocolSupported.class)).add(protocol);
                reported.add(vertex.getId());
            }
            for (final OnmsTopologyEdge edge : topology.getEdges()) {
                final String sourceId = edge.getSource().getVertex().getId();
                final String targetId = edge.getTarget().getVertex().getId();
                // One bad edge must not fail the load of every graph in the container.
                if (edge.getId() == null) {
                    LOG.debug("loadGraph: {}: {}: skipping edge without an id between {} and {}",
                            view.namespace, protocol, sourceId, targetId);
                    counts[0]++;
                    continue;
                }
                if (!reported.contains(sourceId) || !reported.contains(targetId)) {
                    LOG.debug("loadGraph: {}: {}: skipping edge {} with an endpoint missing from the topology",
                            view.namespace, protocol, edge.getId());
                    counts[1]++;
                    continue;
                }
                edges.put(edge.getId(), toEdge(view.namespace, edge, sourceId, targetId, protocol));
            }
            // The first protocol that names a default vertex decides the focus.
            if (!defaultVertexDecided && topology.getDefaultVertex() != null) {
                defaultVertexId = topology.getDefaultVertex().getId();
                defaultVertexDecided = true;
            }
        }

        final GenericGraph.GenericGraphBuilder builder = GenericGraph.builder()
                .graphInfo(view.graphInfo())
                .id(view.namespace)
                .property(GenericProperties.Enrichment.RESOLVE_NODES, true)
                .property(GenericProperties.Enrichment.DEFAULT_STATUS, true);
        for (final OnmsTopologyVertex vertex : vertices.values()) {
            builder.addVertex(toVertex(view.namespace, vertex, protocolsByVertex.get(vertex.getId())));
        }
        for (final GenericEdge edge : edges.values()) {
            builder.addEdge(edge);
        }

        final List<VertexRef> focus = new ArrayList<>();
        if (defaultVertexId != null && vertices.containsKey(defaultVertexId)) {
            focus.add(new VertexRef(view.namespace, defaultVertexId));
        }
        builder.focus(new Focus(FocusStrategy.SELECTION, focus));
        return builder.build();
    }

    private static GenericVertex toVertex(final String namespace, final OnmsTopologyVertex vertex, final Set<ProtocolSupported> protocols) {
        final String tooltip = vertex.getToolTipText() != null ? vertex.getToolTipText() : vertex.getLabel();
        // The builder drops null values, so an unresolved attribute is absent.
        return GenericVertex.builder()
                .id(vertex.getId())
                .label(vertex.getLabel())
                .namespace(namespace)
                .property(GenericProperties.NODE_ID, vertex.getNodeid())
                .property("iconKey", vertex.getIconKey())
                .property("ipAddress", vertex.getAddress())
                .property("tooltipText", "<p>" + tooltip + "</p><p>" + protocols + "</p>")
                .property("x", 0)
                .property("y", 0)
                .build();
    }

    private static GenericEdge toEdge(final String namespace, final OnmsTopologyEdge edge, final String sourceId,
            final String targetId, final ProtocolSupported protocol) {
        return GenericEdge.builder()
                .id(edge.getId())
                // Edges have no label of their own; this is the one they have always been served with.
                .label(namespace + ":" + edge.getId())
                .namespace(namespace)
                .source(new VertexRef(namespace, sourceId))
                .target(new VertexRef(namespace, targetId))
                // Strings, because the REST converters have no case for a boxed Integer.
                .property(Properties.SOURCE_IFINDEX, ifIndex(edge.getSource()))
                .property(Properties.TARGET_IFINDEX, ifIndex(edge.getTarget()))
                .property(Properties.DISCOVERY_PROTOCOL, protocol.name())
                .build();
    }

    private static String ifIndex(final OnmsTopologyPort port) {
        return port.getIfindex() == null ? null : String.valueOf(port.getIfindex());
    }
}
