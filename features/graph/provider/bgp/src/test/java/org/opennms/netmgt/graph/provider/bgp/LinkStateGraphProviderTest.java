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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;

import org.junit.Test;
import org.opennms.netmgt.graph.api.generic.GenericGraph;
import org.opennms.netmgt.graph.api.generic.GenericProperties;
import org.opennms.netmgt.graph.api.generic.GenericVertex;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpNlriState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;

public class LinkStateGraphProviderTest {

    private static BmpNlriState entry(final Object... fields) {
        final BmpNlriState entry = new BmpNlriState();
        entry.data = new LinkedHashMap<>();
        entry.data.put("identifier", "7");
        entry.data.put("protocol", "isis-l2");
        for (int i = 0; i < fields.length; i += 2) {
            entry.data.put((String) fields[i], fields[i + 1]);
        }
        return entry;
    }

    private static BmpNlriState link(final String from, final String to, final String address, final String neighbor, final long metric) {
        return entry("localIgpRouterId", from, "remoteIgpRouterId", to, "interfaceAddress", address, "neighborAddress", neighbor, "igpMetric", metric);
    }

    private static BmpNlriState node(final BmpNlriState entry, final int nodeId) {
        entry.entryNodeId = nodeId;
        entry.entryNodeLabel = "node-" + nodeId;
        return entry;
    }

    @Test
    public void nodesAndAdjacenciesOfTheIgp() {
        final BmpRibQuery query = mock(BmpRibQuery.class);
        when(query.findNlri(argThat(filter -> filter != null && "ls-node".equals(filter.family)))).thenReturn(Arrays.asList(
                entry("igpRouterId", "0000.0000.0001", "name", "pe1"),
                // The same node, as another peer reports it, from a location where it is a node
                node(entry("igpRouterId", "0000.0000.0001", "name", "pe1"), 201),
                entry("igpRouterId", "0000.0000.0002")));
        when(query.findNlri(argThat(filter -> filter != null && "ls-link".equals(filter.family)))).thenReturn(Arrays.asList(
                // Both directions of one adjacency, with different metrics
                link("0000.0000.0001", "0000.0000.0002", "10.1.2.1", "10.1.2.2", 10),
                link("0000.0000.0002", "0000.0000.0001", "10.1.2.2", "10.1.2.1", 20),
                // A second, parallel adjacency
                link("0000.0000.0001", "0000.0000.0002", "10.9.2.1", "10.9.2.2", 10),
                // To a router no node was reported for
                link("0000.0000.0002", "0000.0000.0003", "10.2.3.2", "10.2.3.3", 10),
                // The way back from that router, reported without addresses
                entry("localIgpRouterId", "0000.0000.0003", "remoteIgpRouterId", "0000.0000.0002", "igpMetric", 0L)));

        final GenericGraph graph = (GenericGraph) new LinkStateGraphProvider(query).loadGraph();

        assertThat(graph.getVertices().stream().map(GenericVertex::getId).collect(Collectors.toList()),
                containsInAnyOrder("7:0000.0000.0001", "7:0000.0000.0002", "7:0000.0000.0003"));
        assertThat(graph.getVertex("7:0000.0000.0001").getProperty(GenericProperties.LABEL), is("pe1"));
        assertThat(graph.getVertex("7:0000.0000.0001").getProperty(GenericProperties.NODE_ID), is("201"));
        assertThat(graph.getVertex("7:0000.0000.0002").getNodeRef(), is(org.hamcrest.Matchers.nullValue()));
        assertThat(graph.getVertex("7:0000.0000.0002").getProperty(GenericProperties.LABEL), is("0000.0000.0002"));
        assertThat(graph.getVertex("7:0000.0000.0003").getProperty(LinkStateGraphProvider.PROTOCOL), is("isis-l2"));

        assertThat(graph.getEdges().stream()
                        .map(edge -> edge.getSource().getId() + " " + edge.getTarget().getId() + " " + edge.getProperty(GenericProperties.LABEL) + " " + edge.getProperty(LinkStateGraphProvider.IGP_METRIC))
                        .collect(Collectors.toList()),
                containsInAnyOrder(
                        "7:0000.0000.0001 7:0000.0000.0002 10.1.2.1 - 10.1.2.2 10/20",
                        "7:0000.0000.0001 7:0000.0000.0002 10.9.2.1 - 10.9.2.2 10",
                        "7:0000.0000.0002 7:0000.0000.0003 10.2.3.2 - 10.2.3.3 10/0"));
    }
}
