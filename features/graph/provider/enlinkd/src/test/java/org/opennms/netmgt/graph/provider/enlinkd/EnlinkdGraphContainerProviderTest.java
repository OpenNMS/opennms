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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.enlinkd.service.api.ProtocolSupported;
import org.opennms.netmgt.graph.api.VertexRef;
import org.opennms.netmgt.graph.api.focus.FocusStrategy;
import org.opennms.netmgt.graph.api.generic.GenericEdge;
import org.opennms.netmgt.graph.api.generic.GenericGraph;
import org.opennms.netmgt.graph.api.generic.GenericGraphContainer;
import org.opennms.netmgt.graph.api.generic.GenericProperties;
import org.opennms.netmgt.graph.api.generic.GenericVertex;
import org.opennms.netmgt.graph.api.info.GraphContainerInfo;
import org.opennms.netmgt.topologies.service.api.OnmsTopology;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyDao;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyEdge;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyPort;
import org.opennms.netmgt.topologies.service.api.OnmsTopologyVertex;

public class EnlinkdGraphContainerProviderTest {

    private static final List<String> NAMESPACES = Arrays.asList("nodes", "nodes:Cdp", "nodes:Lldp", "nodes:Layer2",
            "nodes:Bridge", "nodes:Ospf", "nodes:Isis", "nodes:Layer3", "nodes:UserDefined", "nodes:OspfArea",
            "nodes:NetworkRouter");

    private OnmsTopologyDao onmsTopologyDao;
    private EnlinkdGraphContainerProvider provider;

    @Before
    public void setUp() {
        onmsTopologyDao = mock(OnmsTopologyDao.class);
        // Protocols without an updater are reported this way by the real DAO.
        when(onmsTopologyDao.getTopology(anyString())).thenThrow(new IllegalArgumentException("not supported"));
        provider = new EnlinkdGraphContainerProvider(onmsTopologyDao);
    }

    private void publish(final String protocol, final OnmsTopology topology) {
        org.mockito.Mockito.doReturn(topology).when(onmsTopologyDao).getTopology(protocol);
    }

    private static OnmsTopologyVertex vertex(final String id, final Integer nodeId) {
        return vertex(id, nodeId, "label-" + id);
    }

    private static OnmsTopologyVertex vertex(final String id, final Integer nodeId, final String label) {
        final OnmsTopologyVertex vertex = OnmsTopologyVertex.create(id, label, "10.0.0." + id, "linkd.system");
        vertex.setNodeid(nodeId);
        return vertex;
    }

    private static OnmsTopology topology(final OnmsTopologyVertex... vertices) {
        final OnmsTopology topology = new OnmsTopology();
        for (final OnmsTopologyVertex vertex : vertices) {
            topology.addVertex(vertex);
        }
        return topology;
    }

    private static OnmsTopologyEdge edge(final String id, final OnmsTopologyVertex source, final Integer sourceIfIndex,
            final OnmsTopologyVertex target, final Integer targetIfIndex) {
        final OnmsTopologyPort sourcePort = OnmsTopologyPort.create(id + "-s", source, 1);
        sourcePort.setIfindex(sourceIfIndex);
        final OnmsTopologyPort targetPort = OnmsTopologyPort.create(id + "-t", target, 2);
        targetPort.setIfindex(targetIfIndex);
        return OnmsTopologyEdge.create(id, sourcePort, targetPort);
    }

    private GenericGraph load(final String namespace) {
        final GenericGraphContainer container = provider.loadGraphContainer().asGenericGraphContainer();
        final GenericGraph graph = container.getGraph(namespace);
        assertNotNull(namespace, graph);
        return graph;
    }

    @Test
    public void exposesTheSameContainerAndNamespacesWithoutLoading() {
        final GraphContainerInfo info = provider.getContainerInfo();
        assertEquals("enlinkd", info.getId());
        assertEquals("Enlinkd Graphs", info.getLabel());
        assertEquals(NAMESPACES, info.getNamespaces());
        assertEquals("nodes", info.getPrimaryGraphInfo().getNamespace());
        assertEquals("All", info.getPrimaryGraphInfo().getLabel());
        assertEquals("Layer2", info.getGraphInfo("nodes:Layer2").getLabel());
    }

    @Test
    public void loadsEveryGraphEvenWhenNoProtocolIsPublished() {
        final GenericGraphContainer container = provider.loadGraphContainer().asGenericGraphContainer();
        assertEquals("enlinkd", container.getId());
        // The generic container orders its graphs by namespace.
        assertEquals(NAMESPACES.stream().sorted().collect(Collectors.toList()), container.getNamespaces());
        for (final GenericGraph graph : container.getGraphs()) {
            assertTrue(graph.getVertices().isEmpty());
            assertEquals(FocusStrategy.SELECTION, graph.getDefaultFocus().getId());
            assertTrue(graph.getDefaultFocus().getVertexRefs().isEmpty());
        }
    }

    @Test
    public void convertsVerticesAndEdges() {
        final OnmsTopologyVertex a = vertex("1", 1);
        final OnmsTopologyVertex b = vertex("2", null);
        b.setToolTipText("tip");
        final OnmsTopology lldp = new OnmsTopology();
        lldp.addVertex(a);
        lldp.addVertex(b);
        lldp.addEdge(edge("e1", a, 10, b, null));
        lldp.setDefaultVertex(a);
        publish("LLDP", lldp);

        final GenericGraph graph = load("nodes:Lldp");
        assertEquals(true, graph.getProperty(GenericProperties.Enrichment.RESOLVE_NODES));
        assertEquals(true, graph.getProperty(GenericProperties.Enrichment.DEFAULT_STATUS));

        final GenericVertex va = graph.getVertex("1");
        assertEquals("nodes:Lldp", va.getNamespace());
        assertEquals("label-1", va.getLabel());
        assertEquals(Integer.valueOf(1), va.getProperty(GenericProperties.NODE_ID));
        assertEquals("linkd.system", va.getProperty("iconKey"));
        assertEquals("10.0.0.1", va.getProperty("ipAddress"));
        assertEquals("<p>label-1</p><p>[LLDP]</p>", va.getProperty("tooltipText"));
        assertEquals(Integer.valueOf(0), va.getProperty("x"));
        assertEquals(Integer.valueOf(0), va.getProperty("y"));

        final GenericVertex vb = graph.getVertex("2");
        assertNull(vb.getProperty(GenericProperties.NODE_ID));
        assertEquals("<p>tip</p><p>[LLDP]</p>", vb.getProperty("tooltipText"));

        final GenericEdge edge = graph.getEdge("e1");
        assertEquals("nodes:Lldp:e1", edge.getLabel());
        assertEquals(new VertexRef("nodes:Lldp", "1"), edge.getSource());
        assertEquals(new VertexRef("nodes:Lldp", "2"), edge.getTarget());
        assertEquals("10", edge.getProperty("sourceIfIndex"));
        assertFalse(edge.getProperties().containsKey("targetIfIndex"));
        assertEquals("LLDP", edge.getProperty("discoveryProtocol"));

        assertEquals(Collections.singletonList(new VertexRef("nodes:Lldp", "1")), graph.getDefaultFocus().getVertexRefs());
    }

    @Test
    public void combinesProtocolsInACombinedView() {
        final OnmsTopologyVertex a = vertex("1", 1);
        final OnmsTopologyVertex b = vertex("2", 2);
        final OnmsTopologyVertex c = vertex("3", 3);

        final OnmsTopology cdp = new OnmsTopology();
        cdp.addVertex(a);
        cdp.addVertex(b);
        cdp.addEdge(edge("shared", a, 1, b, 2));
        final OnmsTopology lldp = new OnmsTopology();
        lldp.addVertex(b);
        lldp.addVertex(c);
        lldp.addEdge(edge("shared", b, 3, c, 4));
        lldp.addEdge(edge("lldp-only", c, 5, b, 6));
        lldp.setDefaultVertex(c);
        publish("CDP", cdp);
        publish("LLDP", lldp);

        final GenericGraph graph = load("nodes:Layer2");
        assertEquals(3, graph.getVertices().size());
        assertEquals("<p>label-1</p><p>[CDP]</p>", graph.getVertex("1").getProperty("tooltipText"));
        assertEquals("<p>label-2</p><p>[CDP, LLDP]</p>", graph.getVertex("2").getProperty("tooltipText"));

        // An edge id repeated by a later protocol replaces the earlier edge.
        assertEquals(2, graph.getEdges().size());
        final GenericEdge shared = graph.getEdge("shared");
        assertEquals("LLDP", shared.getProperty("discoveryProtocol"));
        assertEquals(new VertexRef("nodes:Layer2", "2"), shared.getSource());

        assertEquals(Collections.singletonList(new VertexRef("nodes:Layer2", "3")), graph.getDefaultFocus().getVertexRefs());

        // The single-protocol view is unaffected by the other protocol.
        assertEquals(2, load("nodes:Cdp").getVertices().size());
        assertTrue(load("nodes:Cdp").getDefaultFocus().getVertexRefs().isEmpty());
    }

    /** The protocols behind each graph, in the order they are merged. */
    @Test
    public void mapsEachViewToItsProtocols() {
        final Map<String, String> expected = new LinkedHashMap<>();
        expected.put("nodes", "NODES,LLDP,CDP,BRIDGE,OSPF,ISIS,USERDEFINED");
        expected.put("nodes:Cdp", "CDP");
        expected.put("nodes:Lldp", "LLDP");
        expected.put("nodes:Layer2", "CDP,LLDP");
        expected.put("nodes:Bridge", "BRIDGE");
        expected.put("nodes:Ospf", "OSPF");
        expected.put("nodes:Isis", "ISIS");
        expected.put("nodes:Layer3", "OSPF,ISIS");
        expected.put("nodes:UserDefined", "USERDEFINED");
        expected.put("nodes:OspfArea", "OSPFAREA");
        expected.put("nodes:NetworkRouter", "NETWORKROUTER");

        final Map<String, String> actual = new LinkedHashMap<>();
        for (final EnlinkdGraphContainerProvider.View view : EnlinkdGraphContainerProvider.VIEWS) {
            actual.put(view.namespace, view.protocols.stream().map(Enum::name).collect(Collectors.joining(",")));
        }
        assertEquals(expected, actual);
        assertEquals(new ArrayList<>(expected.keySet()), new ArrayList<>(actual.keySet()));
    }

    /** Each view reads only its own protocols: a vertex published per protocol shows up exactly where expected. */
    @Test
    public void loadsEachViewFromItsProtocolsOnly() {
        for (final ProtocolSupported protocol : ProtocolSupported.values()) {
            publish(protocol.name(), topology(vertex(protocol.name(), null)));
        }
        for (final EnlinkdGraphContainerProvider.View view : EnlinkdGraphContainerProvider.VIEWS) {
            final List<String> expected = view.protocols.stream().map(Enum::name).sorted().collect(Collectors.toList());
            final List<String> actual = load(view.namespace).getVertices().stream().map(GenericVertex::getId).sorted().collect(Collectors.toList());
            assertEquals(view.namespace, expected, actual);
        }
    }

    @Test
    public void keepsTheVertexOfTheFirstProtocolThatReportsIt() {
        publish("CDP", topology(vertex("2", 2, "from-cdp")));
        publish("LLDP", topology(vertex("2", 22, "from-lldp")));

        final GenericVertex vertex = load("nodes:Layer2").getVertex("2");
        assertEquals("from-cdp", vertex.getLabel());
        assertEquals(Integer.valueOf(2), vertex.getProperty(GenericProperties.NODE_ID));
        assertEquals("<p>from-cdp</p><p>[CDP, LLDP]</p>", vertex.getProperty("tooltipText"));
    }

    @Test
    public void focusesOnTheDefaultVertexOfTheFirstProtocolThatHasOne() {
        final OnmsTopologyVertex a = vertex("1", 1);
        final OnmsTopologyVertex b = vertex("2", 2);
        final OnmsTopology cdp = topology(a);
        cdp.setDefaultVertex(a);
        final OnmsTopology lldp = topology(b);
        lldp.setDefaultVertex(b);
        publish("CDP", cdp);
        publish("LLDP", lldp);

        assertEquals(Collections.singletonList(new VertexRef("nodes:Layer2", "1")),
                load("nodes:Layer2").getDefaultFocus().getVertexRefs());
        // The all-protocols view merges LLDP before CDP.
        assertEquals(Collections.singletonList(new VertexRef("nodes", "2")),
                load("nodes").getDefaultFocus().getVertexRefs());
    }

    @Test
    public void hasNoFocusWhenTheDefaultVertexIsNotInTheGraph() {
        final OnmsTopology cdp = topology(vertex("1", 1));
        cdp.setDefaultVertex(vertex("gone", null));
        final OnmsTopologyVertex b = vertex("2", 2);
        final OnmsTopology lldp = topology(b);
        lldp.setDefaultVertex(b);
        publish("CDP", cdp);
        publish("LLDP", lldp);

        // CDP decides, and its default vertex is unknown: no fallback to LLDP's.
        assertTrue(load("nodes:Layer2").getDefaultFocus().getVertexRefs().isEmpty());
    }

    @Test
    public void skipsAnEdgeWithoutAnId() {
        final OnmsTopologyVertex a = vertex("1", 1);
        final OnmsTopologyVertex b = vertex("2", 2);
        final OnmsTopology isis = topology(a, b);
        isis.addEdge(edge(null, a, 1, b, 2));
        isis.addEdge(edge("ok", a, 3, b, 4));
        publish("ISIS", isis);

        final GenericGraph graph = load("nodes:Isis");
        assertEquals(1, graph.getEdges().size());
        assertNotNull(graph.getEdge("ok"));
        // The other graphs of the container still load.
        assertEquals(2, load("nodes:Layer3").getVertices().size());
    }

    @Test(expected = IllegalStateException.class)
    public void propagatesAnUnexpectedDaoFailure() {
        org.mockito.Mockito.doThrow(new IllegalStateException("broken")).when(onmsTopologyDao).getTopology("BRIDGE");
        provider.loadGraphContainer();
    }

    @Test
    public void skipsAnEdgeWhoseEndpointIsNotInTheTopology() {
        final OnmsTopologyVertex a = vertex("1", 1);
        final OnmsTopologyVertex stray = vertex("9", 9);
        final OnmsTopology ospf = new OnmsTopology();
        ospf.addVertex(a);
        ospf.addEdge(edge("dangling", a, 1, stray, 2));
        publish("OSPF", ospf);

        final GenericGraph graph = load("nodes:Ospf");
        assertEquals(1, graph.getVertices().size());
        assertTrue(graph.getEdges().isEmpty());
    }
}
