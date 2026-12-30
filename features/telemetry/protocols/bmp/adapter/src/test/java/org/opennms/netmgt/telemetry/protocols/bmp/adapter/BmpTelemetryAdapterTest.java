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

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.collection.api.CollectionAgent;
import org.opennms.netmgt.collection.api.CollectionAgentFactory;
import org.opennms.netmgt.collection.api.CollectionAttribute;
import org.opennms.netmgt.collection.api.CollectionResource;
import org.opennms.netmgt.collection.api.ResourceTypeMapper;
import org.opennms.netmgt.collection.support.AbstractCollectionSetVisitor;
import org.opennms.netmgt.collection.support.IndexStorageStrategy;
import org.opennms.netmgt.collection.support.PersistAllSelectorStrategy;
import org.opennms.netmgt.config.datacollection.PersistenceSelectorStrategy;
import org.opennms.netmgt.config.datacollection.ResourceType;
import org.opennms.netmgt.config.datacollection.StorageStrategy;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;
import org.opennms.netmgt.telemetry.protocols.collection.CollectionSetWithAgent;

import com.codahale.metrics.MetricRegistry;
import com.google.protobuf.ByteString;

public class BmpTelemetryAdapterTest {
    private static final String SOURCE = "192.0.2.1";

    private BmpTelemetryAdapter adapter;

    @Before
    public void setUp() {
        final ResourceType resourceType = new ResourceType();
        resourceType.setName(BmpTelemetryAdapter.RESOURCE_TYPE);
        resourceType.setLabel("BGP Peers");
        resourceType.setResourceLabel("${address}");
        resourceType.setStorageStrategy(new StorageStrategy(IndexStorageStrategy.class.getCanonicalName()));
        resourceType.setPersistenceSelectorStrategy(new PersistenceSelectorStrategy(PersistAllSelectorStrategy.class.getCanonicalName()));
        ResourceTypeMapper.getInstance().setResourceTypeMapper(name -> resourceType);

        final InterfaceToNodeCache interfaceToNodeCache = mock(InterfaceToNodeCache.class);
        when(interfaceToNodeCache.getFirstNodeId(anyString(), any())).thenReturn(Optional.empty());
        when(interfaceToNodeCache.getFirstNodeId("Default", InetAddressUtils.addr(SOURCE))).thenReturn(Optional.of(1));

        final CollectionAgent agent = mock(CollectionAgent.class);
        when(agent.getNodeId()).thenReturn(1);
        final CollectionAgentFactory collectionAgentFactory = mock(CollectionAgentFactory.class);
        when(collectionAgentFactory.createCollectionAgent(anyString(), any(InetAddress.class))).thenReturn(agent);

        final AdapterDefinition adapterDefinition = mock(AdapterDefinition.class);
        when(adapterDefinition.getFullName()).thenReturn("BMP.BMP-Telemetry-Adapter");

        this.adapter = new BmpTelemetryAdapter(adapterDefinition, new MetricRegistry(), null, null);
        this.adapter.setCollectionAgentFactory(collectionAgentFactory);
        this.adapter.setInterfaceToNodeCache(interfaceToNodeCache);
    }

    private static Transport.IpAddress address(final String address) {
        final InetAddress inetAddress = InetAddressUtils.addr(address);
        final ByteString bytes = ByteString.copyFrom(inetAddress.getAddress());
        return inetAddress.getAddress().length == 4
                ? Transport.IpAddress.newBuilder().setV4(bytes).build()
                : Transport.IpAddress.newBuilder().setV6(bytes).build();
    }

    private static Transport.Peer.Builder peer(final String address) {
        return Transport.Peer.newBuilder()
                .setType(Transport.Peer.Type.GLOBAL_INSTANCE)
                .setAddress(address(address))
                .setAs(65002)
                .setId(address(address));
    }

    private List<CollectionSetWithAgent> collect(final long timestamp, final Transport.Message.Builder message) {
        final TelemetryMessageLogEntry entry = mock(TelemetryMessageLogEntry.class);
        when(entry.getByteArray()).thenReturn(message.build().toByteArray());
        when(entry.getTimestamp()).thenReturn(timestamp);

        final TelemetryMessageLog log = mock(TelemetryMessageLog.class);
        when(log.getLocation()).thenReturn("Default");
        when(log.getSourceAddress()).thenReturn(SOURCE);

        return this.adapter.handleCollectionMessage(entry, log).collect(Collectors.toList());
    }

    /**
     * @return the numeric attributes of each resource, by instance
     */
    private Map<String, Map<String, Double>> receive(final long timestamp, final Transport.Message.Builder message) {
        final List<CollectionSetWithAgent> collectionSets = this.collect(timestamp, message);

        final Map<String, Map<String, Double>> values = new HashMap<>();
        for (final CollectionSetWithAgent collectionSet : collectionSets) {
            collectionSet.getCollectionSet().visit(new AbstractCollectionSetVisitor() {
                private String instance;

                @Override
                public void visitResource(final CollectionResource resource) {
                    this.instance = resource.getInstance();
                }

                @Override
                public void visitAttribute(final CollectionAttribute attribute) {
                    if (attribute.getNumericValue() != null) {
                        values.computeIfAbsent(this.instance, k -> new HashMap<>()).put(attribute.getName(), attribute.getNumericValue().doubleValue());
                    }
                }
            });
        }
        return values;
    }

    private static Transport.Message.Builder routes(final String peer, final int announced, final int withdrawn) {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        final Transport.RouteMonitoringPacket.Builder routeMonitoring = message.getRouteMonitoringBuilder().setPeer(peer(peer));
        final Transport.RouteMonitoringPacket.PathAttribute.MultiprotocolReachableNrli.Builder reach = routeMonitoring.addAttributesBuilder().getMpReachNrliBuilder();
        for (int i = 0; i < announced; i++) {
            reach.addAdvertised(Transport.RouteMonitoringPacket.Route.newBuilder().setPrefix(address("2001:db8:" + i + "::")).setLength(48));
        }
        for (int i = 0; i < withdrawn; i++) {
            routeMonitoring.addWithdraws(Transport.RouteMonitoringPacket.Route.newBuilder().setPrefix(address("10." + i + ".0.0")).setLength(16));
        }
        return message;
    }

    @Test
    public void routeChangesAreReportedAsRatesForAllPeersOfARouter() {
        assertThat(receive(0, routes("192.0.2.2", 30, 0)).entrySet(), hasSize(0));
        assertThat(receive(30_000, routes("192.0.2.3", 0, 0)).entrySet(), hasSize(0));

        // A minute after the first message the rates of both peers are due, also of the quiet one
        final Map<String, Map<String, Double>> values = receive(60_000, routes("192.0.2.2", 30, 6));
        assertThat(values.get("192.0.2.2").get("route_announce"), is(closeTo(1.0, 0.001)));
        assertThat(values.get("192.0.2.2").get("route_withdraw"), is(closeTo(0.1, 0.001)));
        assertThat(values.get("192.0.2.3").get("route_announce"), is(closeTo(0.0, 0.001)));

        // The next interval starts from zero
        assertThat(receive(120_000, routes("192.0.2.3", 0, 0)).get("192.0.2.2").get("route_announce"), is(closeTo(0.0, 0.001)));
    }

    @Test
    public void onlyReportedStatisticsAreStored() {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        final Transport.StatisticsReportPacket.Builder statistics = message.getStatisticsReportBuilder().setPeer(peer("192.0.2.2"));
        statistics.getAdjRibInBuilder().setValue(1_000_000);
        statistics.putPerAfiAdjRibIn("1:1", Transport.StatisticsReportPacket.Gauge.newBuilder().setValue(900_000).build());
        statistics.putPerAfiLocalRib("2:1", Transport.StatisticsReportPacket.Gauge.newBuilder().setValue(200_000).build());

        final Map<String, Double> values = receive(0, message).get("192.0.2.2");
        assertThat(values.get("adj_rib_in"), is(1_000_000.0));
        assertThat(values.get("adj_r_in_1_1"), is(900_000.0));
        assertThat(values.get("loc_r_2_1"), is(200_000.0));
        assertThat(values, not(hasKey("rejected")));
        assertThat(values, not(hasKey("adj_rib_out")));
    }

    @Test
    public void statisticsAreStoredAtTheTimeTheRouterGives() {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        message.getStatisticsReportBuilder()
                .setPeer(peer("192.0.2.2").setTimestamp(com.google.protobuf.Timestamp.newBuilder().setSeconds(1_700_000_000L)))
                .getAdjRibInBuilder().setValue(5);

        assertThat(collect(60_000, message).get(0).getCollectionSet().getCollectionTimestamp().getTime(), is(1_700_000_000_000L));
    }

    @Test
    public void statisticsWithoutATimeAreStoredWhenReceived() {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        message.getStatisticsReportBuilder().setPeer(peer("192.0.2.2")).getAdjRibInBuilder().setValue(5);

        assertThat(collect(60_000, message).get(0).getCollectionSet().getCollectionTimestamp().getTime(), is(60_000L));
    }

    @Test
    public void peersInDifferentVrfsAreDifferentResources() {
        final Transport.Message.Builder message = Transport.Message.newBuilder();
        message.getStatisticsReportBuilder()
                .setPeer(peer("192.0.2.2").setType(Transport.Peer.Type.RD_INSTANCE).setDistinguisher(0x0000FDE800000001L))
                .getAdjRibInBuilder().setValue(5);

        assertThat(receive(0, message), hasKey("192.0.2.2_65000_1"));
    }
}
