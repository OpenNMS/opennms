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
package org.opennms.netmgt.telemetry.protocols.openconfig.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.net.InetAddress;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.opennms.features.openconfig.proto.gnmi.Gnmi;
import org.opennms.netmgt.collection.api.CollectionAgent;
import org.opennms.netmgt.collection.api.CollectionAgentFactory;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.collection.CollectionSetWithAgent;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import com.codahale.metrics.MetricRegistry;

public class OpenConfigAdapterNodeLookupTest {

    private static final String LOCATION = "Remote";
    private static final String SOURCE = "192.0.2.10";
    private static final long TIMESTAMP_MS = 1751293808127L;

    private final InterfaceToNodeCache interfaceToNodeCache = mock(InterfaceToNodeCache.class);
    private final NodeDao nodeDao = mock(NodeDao.class);
    private final CollectionAgentFactory collectionAgentFactory = mock(CollectionAgentFactory.class);
    private final CollectionAgent agent = mock(CollectionAgent.class);
    private final OnmsNode node = mock(OnmsNode.class);
    private final OnmsIpInterface primaryInterface = mock(OnmsIpInterface.class);
    private OpenConfigAdapter adapter;

    @Before
    public void setUp() throws Exception {
        adapter = new OpenConfigAdapter(mock(AdapterDefinition.class), new MetricRegistry());
        adapter.setMode("gnmi");
        adapter.setScript(new File(getClass().getResource("/openconfig-gnmi-telemetry.groovy").toURI()).getAbsolutePath());
        adapter.setInterfaceToNodeCache(interfaceToNodeCache);
        adapter.setNodeDao(nodeDao);
        adapter.setCollectionAgentFactory(collectionAgentFactory);
        final TransactionOperations transactions = mock(TransactionOperations.class);
        when(transactions.execute(any())).thenAnswer(invocation -> ((TransactionCallback<?>) invocation.getArgument(0)).doInTransaction(null));
        adapter.setTransactionTemplate(transactions);

        when(agent.getNodeId()).thenReturn(1);
        when(node.getPrimaryInterface()).thenReturn(primaryInterface);
        when(collectionAgentFactory.createCollectionAgent(primaryInterface)).thenReturn(agent);
        when(interfaceToNodeCache.getFirstNodeId(anyString(), any())).thenReturn(Optional.empty());
        when(nodeDao.findByLabelForLocation(anyString(), anyString())).thenReturn(Collections.emptyList());
        when(nodeDao.findByForeignIdForLocation(anyString(), anyString())).thenReturn(Collections.emptyList());
    }

    @Test
    public void prefixTargetIsMatchedBeforeTheSourceAddress() throws Exception {
        // Devices behind a NAT gateway share its address, and the gateway can be a node itself
        final CollectionAgent gateway = mock(CollectionAgent.class);
        when(interfaceToNodeCache.getFirstNodeId(LOCATION, InetAddress.getByName(SOURCE))).thenReturn(Optional.of(2));
        when(collectionAgentFactory.createCollectionAgent("2", InetAddress.getByName(SOURCE))).thenReturn(gateway);
        when(nodeDao.findByLabelForLocation("olt-1", LOCATION)).thenReturn(List.of(node));

        final List<CollectionSetWithAgent> result = handle("olt-1");
        assertEquals(1, result.size());
        assertSame(agent, result.get(0).getAgent());
    }

    @Test
    public void sourceAddressIsMatchedWhenTheTargetIsUnknown() throws Exception {
        when(interfaceToNodeCache.getFirstNodeId(LOCATION, InetAddress.getByName(SOURCE))).thenReturn(Optional.of(1));
        when(collectionAgentFactory.createCollectionAgent("1", InetAddress.getByName(SOURCE))).thenReturn(agent);

        assertEquals(1, handle("olt-1").size());
        assertEquals(1, handle("").size());
        verify(nodeDao, never()).findByLabelForLocation("", LOCATION);
    }

    @Test
    public void timestampIsConvertedFromNanoseconds() {
        when(nodeDao.findByLabelForLocation("olt-1", LOCATION)).thenReturn(List.of(node));

        assertEquals(new Date(TIMESTAMP_MS), handle("olt-1").get(0).getCollectionSet().getCollectionTimestamp());
    }

    @Test
    public void prefixTargetIsMatchedToTheNodeLabelAtTheLocation() {
        when(nodeDao.findByLabelForLocation("olt-1", LOCATION)).thenReturn(List.of(node));

        assertEquals(1, handle("olt-1").size());
    }

    @Test
    public void prefixTargetIsMatchedToTheForeignIdAtTheLocation() {
        when(nodeDao.findByForeignIdForLocation("olt-1", LOCATION)).thenReturn(List.of(node));

        assertEquals(1, handle("olt-1").size());
    }

    @Test
    public void nodeWithoutPrimaryInterfaceUsesAManagedInterface() {
        final OnmsNode natNode = mock(OnmsNode.class);
        final OnmsIpInterface unmanaged = mock(OnmsIpInterface.class);
        final OnmsIpInterface managed = mock(OnmsIpInterface.class);
        when(unmanaged.getId()).thenReturn(1);
        when(managed.getId()).thenReturn(2);
        when(managed.isManaged()).thenReturn(true);
        when(natNode.getIpInterfaces()).thenReturn(Set.of(unmanaged, managed));
        when(collectionAgentFactory.createCollectionAgent(managed)).thenReturn(agent);
        when(nodeDao.findByLabelForLocation("olt-1", LOCATION)).thenReturn(List.of(natNode));

        final List<CollectionSetWithAgent> result = handle("olt-1");
        assertEquals(1, result.size());
        assertSame(agent, result.get(0).getAgent());
    }

    @Test
    public void nodeWithoutInterfacesFallsBackToTheSourceAddress() throws Exception {
        final CollectionAgent gateway = mock(CollectionAgent.class);
        when(interfaceToNodeCache.getFirstNodeId(LOCATION, InetAddress.getByName(SOURCE))).thenReturn(Optional.of(2));
        when(collectionAgentFactory.createCollectionAgent("2", InetAddress.getByName(SOURCE))).thenReturn(gateway);
        when(nodeDao.findByLabelForLocation("olt-1", LOCATION)).thenReturn(List.of(mock(OnmsNode.class)));

        final List<CollectionSetWithAgent> result = handle("olt-1");
        assertEquals(1, result.size());
        assertSame(gateway, result.get(0).getAgent());
    }

    @Test
    public void messageOfUnknownDeviceIsDropped() {
        assertEquals(0, handle("olt-1").size());
        assertEquals(0, handle("").size());
        verify(nodeDao, never()).findByLabelForLocation("", LOCATION);
    }

    private List<CollectionSetWithAgent> handle(final String target) {
        final Gnmi.SubscribeResponse response = Gnmi.SubscribeResponse.newBuilder().setUpdate(Gnmi.Notification.newBuilder()
                .setTimestamp(TimeUnit.MILLISECONDS.toNanos(TIMESTAMP_MS))
                .setPrefix(Gnmi.Path.newBuilder()
                        .setTarget(target)
                        .addElem(Gnmi.PathElem.newBuilder().setName("interfaces"))
                        .addElem(Gnmi.PathElem.newBuilder().setName("interface").putKey("name", "eth1")))
                .addUpdate(Gnmi.Update.newBuilder()
                        .setPath(Gnmi.Path.newBuilder().addElem(Gnmi.PathElem.newBuilder().setName("ifInOctets")))
                        .setVal(Gnmi.TypedValue.newBuilder().setUintVal(4000)))).build();
        final TelemetryMessageLogEntry entry = mock(TelemetryMessageLogEntry.class);
        when(entry.getByteArray()).thenReturn(response.toByteArray());
        final TelemetryMessageLog log = mock(TelemetryMessageLog.class);
        when(log.getLocation()).thenReturn(LOCATION);
        when(log.getSourceAddress()).thenReturn(SOURCE);
        return adapter.handleCollectionMessage(entry, log).collect(Collectors.toList());
    }
}
