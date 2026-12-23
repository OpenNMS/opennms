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
package org.opennms.netmgt.graph.provider.vmware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.function.Supplier;

import org.junit.Before;
import org.junit.Test;
import org.opennms.netmgt.dao.api.IpInterfaceDao;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.dao.api.SessionUtils;
import org.opennms.netmgt.graph.api.VertexRef;
import org.opennms.netmgt.graph.api.generic.GenericEdge;
import org.opennms.netmgt.graph.api.generic.GenericGraph;
import org.opennms.netmgt.graph.api.generic.GenericProperties;
import org.opennms.netmgt.graph.api.generic.GenericVertex;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;

public class VmwareGraphProviderTest {

    private NodeDao nodeDao;
    private IpInterfaceDao ipInterfaceDao;
    private VmwareGraphProvider provider;

    @Before
    public void setUp() {
        nodeDao = mock(NodeDao.class);
        ipInterfaceDao = mock(IpInterfaceDao.class);
        final SessionUtils sessionUtils = mock(SessionUtils.class);
        when(sessionUtils.withReadOnlyTransaction(any(Supplier.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, Supplier.class).get());
        provider = new VmwareGraphProvider(nodeDao, ipInterfaceDao, sessionUtils);
    }

    private static OnmsNode node(final int id, final String label, final String type, final String managedObjectId,
            final String state, final String topologyInfo) {
        final OnmsNode node = new OnmsNode();
        node.setId(id);
        node.setLabel(label);
        node.addMetaData("VMware", "managementServer", "vcenter");
        node.addMetaData("VMware", "managedEntityType", type);
        node.addMetaData("VMware", "managedObjectId", managedObjectId);
        node.addMetaData("VMware", "state", state);
        node.addMetaData("VMware", "topologyInfo", topologyInfo);
        return node;
    }

    private void provision(final OnmsNode[] hosts, final OnmsNode[] virtualMachines) {
        when(nodeDao.findNodeWithMetaData("VMware", "managedEntityType", "HostSystem")).thenReturn(Arrays.asList(hosts));
        when(nodeDao.findNodeWithMetaData("VMware", "managedEntityType", "VirtualMachine")).thenReturn(Arrays.asList(virtualMachines));
    }

    private GenericGraph load() {
        return provider.loadGraph().asGenericGraph();
    }

    @Test
    public void isEmptyWithoutVmwareNodes() {
        provision(new OnmsNode[0], new OnmsNode[0]);
        final GenericGraph graph = load();
        assertEquals("vmware", graph.getNamespace());
        assertEquals("VMware Topology Provider", graph.getLabel());
        assertTrue(graph.getVertices().isEmpty());
        assertTrue(graph.getDefaultFocus().getVertexRefs().isEmpty());
    }

    @Test
    public void buildsTheInfrastructureGraph() {
        final OnmsNode host = node(1, "esx1", "HostSystem", "host-10", "poweredOn",
                "datacenter-2/DC%20One, network-7/VM+Network, datastore-9/ds1");
        final OnmsNode vm = node(2, "vm1", "VirtualMachine", "vm-20", "suspended", "host-10/esx1, network-7/VM+Network");
        provision(new OnmsNode[] { host }, new OnmsNode[] { vm });
        final OnmsIpInterface primary = new OnmsIpInterface();
        primary.setIpHostName("esx1.example.org");
        when(ipInterfaceDao.findPrimaryInterfaceByNodeId(1)).thenReturn(primary);

        final GenericGraph graph = load();
        assertEquals(true, graph.getProperty(GenericProperties.Enrichment.RESOLVE_NODES));
        assertEquals(true, graph.getProperty(GenericProperties.Enrichment.DEFAULT_STATUS));
        assertEquals(5, graph.getVertices().size());

        final GenericVertex hostVertex = graph.getVertex("vcenter/host-10");
        assertEquals("esx1", hostVertex.getLabel());
        assertEquals("esx1", hostVertex.getProperty("tooltipText"));
        assertEquals(Integer.valueOf(1), hostVertex.getProperty(GenericProperties.NODE_ID));
        assertEquals("esx1.example.org", hostVertex.getProperty("ipAddress"));
        assertEquals("vmware.HOSTSYSTEM_ICON_ON", hostVertex.getProperty("iconKey"));
        assertFalse(hostVertex.getProperties().containsKey("x"));

        final GenericVertex datacenter = graph.getVertex("vcenter");
        assertEquals("DC One (vcenter)", datacenter.getLabel());
        assertEquals("vmware.DATACENTER_ICON", datacenter.getProperty("iconKey"));
        assertNull(datacenter.getProperty(GenericProperties.NODE_ID));
        assertNull(datacenter.getProperty("ipAddress"));

        assertEquals("VM Network", graph.getVertex("vcenter/network-7").getLabel());
        assertEquals("vmware.NETWORK_ICON", graph.getVertex("vcenter/network-7").getProperty("iconKey"));
        assertEquals("vmware.DATASTORE_ICON", graph.getVertex("vcenter/datastore-9").getProperty("iconKey"));

        final GenericVertex vmVertex = graph.getVertex("vcenter/vm-20");
        assertEquals("vmware.VIRTUALMACHINE_ICON_SUSPENDED", vmVertex.getProperty("iconKey"));
        assertEquals("unknown", vmVertex.getProperty("ipAddress"));
        assertEquals(Integer.valueOf(2), vmVertex.getProperty(GenericProperties.NODE_ID));

        assertEquals(4, graph.getEdges().size());
        assertEdge(graph, "DC One (vcenter)/vcenter/host-10", "vcenter/host-10", "vcenter");
        assertEdge(graph, "vcenter/host-10->network-7", "vcenter/host-10", "vcenter/network-7");
        assertEdge(graph, "vcenter/host-10->datastore-9", "vcenter/host-10", "vcenter/datastore-9");
        assertEdge(graph, "vcenter/vm-20->vcenter/host-10", "vcenter/vm-20", "vcenter/host-10");

        assertEquals(Collections.singletonList(new VertexRef("vmware", "vcenter")), graph.getDefaultFocus().getVertexRefs());
    }

    @Test
    public void keepsAVirtualMachineWhoseHostIsUnknown() {
        provision(new OnmsNode[0], new OnmsNode[] { node(2, "vm1", "VirtualMachine", "vm-20", "poweredOff", "host-10/esx1") });
        final GenericGraph graph = load();
        assertEquals(1, graph.getVertices().size());
        assertEquals("vmware.VIRTUALMACHINE_ICON_OFF", graph.getVertex("vcenter/vm-20").getProperty("iconKey"));
        assertTrue(graph.getEdges().isEmpty());
    }

    @Test
    public void sharesDatacenterAndNetworkBetweenHosts() {
        final OnmsNode first = node(1, "esx1", "HostSystem", "host-10", "poweredOff", "datacenter-2/DC%20One, network-7/Shared");
        final OnmsNode second = node(2, "esx2", "HostSystem", "host-11", "", "datacenter-2/Renamed, network-7/Other+Name");
        provision(new OnmsNode[] { first, second }, new OnmsNode[0]);

        final GenericGraph graph = load();
        assertEquals(4, graph.getVertices().size());
        // A shared entity keeps the label of the host that listed it first.
        assertEquals("DC One (vcenter)", graph.getVertex("vcenter").getLabel());
        assertEquals("Shared", graph.getVertex("vcenter/network-7").getLabel());
        assertEquals("vmware.HOSTSYSTEM_ICON_OFF", graph.getVertex("vcenter/host-10").getProperty("iconKey"));
        assertEquals("vmware.HOSTSYSTEM_ICON_UNKNOWN", graph.getVertex("vcenter/host-11").getProperty("iconKey"));

        assertEquals(4, graph.getEdges().size());
        // The datacenter edge id carries the name as each host reported it.
        assertEdge(graph, "DC One (vcenter)/vcenter/host-10", "vcenter/host-10", "vcenter");
        assertEdge(graph, "Renamed (vcenter)/vcenter/host-11", "vcenter/host-11", "vcenter");
        assertEdge(graph, "vcenter/host-10->network-7", "vcenter/host-10", "vcenter/network-7");
        assertEdge(graph, "vcenter/host-11->network-7", "vcenter/host-11", "vcenter/network-7");
    }

    @Test
    public void namesTheDatacenterAfterItsServerWhenNoneIsListed() {
        final OnmsNode host = node(1, "esx1", "HostSystem", "host-10", "standBy", "");
        final OnmsNode other = node(2, "esx2", "HostSystem", "host-10", "poweredOn", "");
        other.removeMetaData("VMware", "managementServer");
        other.addMetaData("VMware", "managementServer", "second");
        provision(new OnmsNode[] { host, other }, new OnmsNode[0]);

        final GenericGraph graph = load();
        assertEquals("Datacenter (vcenter)", graph.getVertex("vcenter").getLabel());
        assertEquals("vmware.HOSTSYSTEM_ICON_STANDBY", graph.getVertex("vcenter/host-10").getProperty("iconKey"));
        assertEquals("vmware.HOSTSYSTEM_ICON_ON", graph.getVertex("second/host-10").getProperty("iconKey"));
        // Every datacenter is in the default focus.
        assertEquals(Arrays.asList(new VertexRef("vmware", "vcenter"), new VertexRef("vmware", "second")),
                graph.getDefaultFocus().getVertexRefs());
    }

    @Test
    public void keepsAVirtualMachineThatListsNoHost() {
        provision(new OnmsNode[0], new OnmsNode[] {
                node(2, "vm1", "VirtualMachine", "vm-20", "poweredOn", "network-7/VM+Network"),
                node(3, "vm2", "VirtualMachine", "vm-21", "", "") });
        final GenericGraph graph = load();
        assertEquals(2, graph.getVertices().size());
        assertEquals("vmware.VIRTUALMACHINE_ICON_ON", graph.getVertex("vcenter/vm-20").getProperty("iconKey"));
        assertEquals("vmware.VIRTUALMACHINE_ICON_UNKNOWN", graph.getVertex("vcenter/vm-21").getProperty("iconKey"));
        assertTrue(graph.getEdges().isEmpty());
    }

    private static void assertEdge(final GenericGraph graph, final String id, final String source, final String target) {
        final GenericEdge edge = graph.getEdge(id);
        assertEquals("vmware:" + id, edge.getLabel());
        assertEquals(new VertexRef("vmware", source), edge.getSource());
        assertEquals(new VertexRef("vmware", target), edge.getTarget());
    }
}
