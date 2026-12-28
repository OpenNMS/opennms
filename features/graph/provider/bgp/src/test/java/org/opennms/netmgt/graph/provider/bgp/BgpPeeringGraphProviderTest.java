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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

import org.junit.Test;
import org.opennms.netmgt.graph.api.generic.GenericEdge;
import org.opennms.netmgt.graph.api.generic.GenericGraph;
import org.opennms.netmgt.graph.api.generic.GenericProperties;
import org.opennms.netmgt.graph.api.generic.GenericVertex;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterState;

public class BgpPeeringGraphProviderTest {

    private static BmpRouterState router(final long id, final Integer nodeId, final String label) {
        final BmpRouterState router = new BmpRouterState();
        router.id = id;
        router.nodeId = nodeId;
        router.nodeLabel = nodeId != null ? label : null;
        router.name = label;
        router.sourceAddress = "192.0.2." + id;
        return router;
    }

    private static long nextPeerId = 1;

    private static BmpPeerState peer(final long routerId, final String type, final String address, final long asn, final Integer peerNodeId, final boolean up) {
        return peer(routerId, type, null, address, asn, peerNodeId, up);
    }

    private static BmpPeerState peer(final long routerId, final String type, final String localAddress, final String address, final long asn, final Integer peerNodeId, final boolean up) {
        final BmpPeerState peer = new BmpPeerState();
        peer.id = nextPeerId++;
        peer.localAddress = localAddress;
        peer.routerId = routerId;
        peer.type = type;
        peer.address = address;
        peer.asn = asn;
        peer.asName = asn == 3356 ? "LEVEL3" : null;
        peer.peerNodeId = peerNodeId;
        peer.peerNodeLabel = peerNodeId != null ? "node-" + peerNodeId : null;
        peer.up = up;
        return peer;
    }

    @Test
    public void sessionsBecomeEdgesBetweenRoutersNodesAndAutonomousSystems() {
        final BmpRibQuery query = mock(BmpRibQuery.class);
        when(query.findRouters(any(), anyInt(), eq(0))).thenReturn(Arrays.asList(router(1, 101, "border1"), router(2, 102, "border2"), router(3, null, "unmanaged")));
        when(query.findPeers(any(), any(), any(), any(), anyInt(), eq(0))).thenReturn(Arrays.asList(
                // A session between two monitored routers, reported by both ends
                peer(1, "global", "10.0.0.1", "10.0.0.2", 65001, 102, true),
                peer(2, "global", "10.0.0.2", "10.0.0.1", 65001, 101, true),
                // Two sessions to the same transit network, one of them down
                peer(1, "global", "198.51.100.1", 3356, null, true),
                peer(1, "global", "198.51.100.5", 3356, null, false),
                // A session to a node that is not monitored with BMP
                peer(2, "global", "10.0.0.9", 65001, 109, false),
                // The router's own table is no session
                peer(1, "loc-rib", null, 65001, null, true),
                peer(3, "global", "203.0.113.1", 64500, null, true)));

        final GenericGraph graph = (GenericGraph) new BgpPeeringGraphProvider(query).loadGraph();

        assertThat(graph.getVertices().stream().map(GenericVertex::getId).collect(Collectors.toList()),
                containsInAnyOrder("node:101", "node:102", "router:3", "as:3356", "node:109", "as:64500"));
        assertThat(graph.getVertex("as:3356").getProperty(GenericProperties.LABEL), is("AS3356 LEVEL3"));
        assertThat(graph.getVertex("node:101").getProperty(GenericProperties.NODE_ID), is("101"));
        assertThat(graph.getVertex("node:109").getProperty(BgpPeeringGraphProvider.KIND), is("node"));

        assertThat(graph.getEdges().stream()
                        .map(edge -> edge.getSource().getId() + " " + edge.getTarget().getId() + " " + edge.getProperty(BgpPeeringGraphProvider.SESSIONS) + " " + edge.getProperty(BgpPeeringGraphProvider.STATE))
                        .collect(Collectors.toList()),
                containsInAnyOrder("node:101 node:102 1 up", "as:3356 node:101 2 degraded", "node:102 node:109 1 down", "as:64500 router:3 1 up"));
    }

    @Test
    public void nothingMonitoredIsAnEmptyGraph() {
        final BmpRibQuery query = mock(BmpRibQuery.class);
        when(query.findRouters(any(), anyInt(), anyInt())).thenReturn(Collections.emptyList());
        when(query.findPeers(any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(Collections.emptyList());

        final GenericGraph graph = (GenericGraph) new BgpPeeringGraphProvider(query).loadGraph();
        assertThat(graph.getVertices().size(), is(0));
        assertThat(graph.getEdges().stream().map(GenericEdge::getId).count(), is(0L));
    }
}
