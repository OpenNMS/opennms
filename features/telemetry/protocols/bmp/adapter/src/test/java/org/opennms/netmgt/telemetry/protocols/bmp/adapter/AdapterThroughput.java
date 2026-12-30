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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.api.InterfaceToNodeCache;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLog;
import org.opennms.netmgt.telemetry.api.adapter.TelemetryMessageLogEntry;
import org.opennms.netmgt.telemetry.config.api.AdapterDefinition;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.opennms.netmgt.telemetry.protocols.bmp.transport.Transport;

import com.codahale.metrics.MetricRegistry;
import com.google.protobuf.ByteString;

/**
 * Measures how fast the persisting adapter turns transport messages into changes for the store,
 * without the store. Not part of the build, run it by name:
 * {@code -Dtest=AdapterThroughput -Dbmp.routes=1000000 -Dbmp.routesPerUpdate=5}
 */
public class AdapterThroughput {

    @Test
    public void measure() {
        final int routes = Integer.parseInt(System.getProperty("bmp.routes", "1000000"));
        final int routesPerUpdate = Integer.parseInt(System.getProperty("bmp.routesPerUpdate", "5"));

        final AtomicLong operations = new AtomicLong();
        final BmpRibStore store = new BmpRibStore() {
            @Override
            public void apply(final List<BmpRibOperation> ops, final boolean history) {
                operations.addAndGet(ops.size());
            }

            @Override
            public int disconnectRouters(final String systemId, final java.util.Collection<java.net.InetAddress> connected, final java.time.Instant before, final String reason, final boolean history) {
                return 0;
            }

            @Override
            public List<Long> findOriginAsnsWithoutInfo(final int limit) {
                return Collections.emptyList();
            }

            @Override
            public int removeUnusedPathAttributes(final Duration minimumAge) {
                return 0;
            }

            @Override
            public void maintainRouteHistory(final Duration retention, final boolean create) {
            }
        };

        final InterfaceToNodeCache interfaceToNodeCache = mock(InterfaceToNodeCache.class);
        when(interfaceToNodeCache.getFirstNodeId(anyString(), any())).thenReturn(Optional.of(1));
        final AdapterDefinition adapterDefinition = mock(AdapterDefinition.class);
        when(adapterDefinition.getFullName()).thenReturn("BMP.BMP-Persisting-Adapter");
        final BmpPersistingAdapter adapter = new BmpPersistingAdapter(adapterDefinition, new MetricRegistry(), store, new BmpRouterResolver(interfaceToNodeCache, null, null));

        // One log of a thousand messages, as the sink batches them, reused for the whole run
        final List<TelemetryMessageLogEntry> entries = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            final Transport.Message.Builder message = Transport.Message.newBuilder().setVersion(3);
            final Transport.RouteMonitoringPacket.Builder routeMonitoring = message.getRouteMonitoringBuilder();
            routeMonitoring.getPeerBuilder()
                    .setType(Transport.Peer.Type.GLOBAL_INSTANCE)
                    .setAddress(Transport.IpAddress.newBuilder().setV4(ByteString.copyFrom(InetAddressUtils.addr("192.0.2.2").getAddress())))
                    .setAs(65002)
                    .setId(Transport.IpAddress.newBuilder().setV4(ByteString.copyFrom(InetAddressUtils.addr("192.0.2.2").getAddress())))
                    .getPeerFlagsBuilder();
            routeMonitoring.addAttributesBuilder().setOrigin(Transport.RouteMonitoringPacket.PathAttribute.Origin.IGP);
            routeMonitoring.addAttributesBuilder().getAsPathBuilder().addSegmentsBuilder()
                    .setType(Transport.RouteMonitoringPacket.PathAttribute.AsPath.Segment.Type.AS_SEQUENCE)
                    .addPaths(65002).addPaths(3356).addPaths(64512).addPaths((int) 4200000001L + i);
            routeMonitoring.addAttributesBuilder().getNextHopBuilder()
                    .setAddress(Transport.IpAddress.newBuilder().setV4(ByteString.copyFrom(InetAddressUtils.addr("192.0.2.2").getAddress())));
            routeMonitoring.addAttributesBuilder().getCommunitiesBuilder().addCommunities(0xFDE80064).addCommunities(0xFDE800C8).addCommunities(0x0D1C0001);
            for (int r = 0; r < routesPerUpdate; r++) {
                final int n = i * routesPerUpdate + r;
                routeMonitoring.addReachablesBuilder()
                        .setPrefix(Transport.IpAddress.newBuilder().setV4(ByteString.copyFrom(new byte[]{(byte) (1 + (n >> 16)), (byte) (n >> 8), (byte) n, 0})))
                        .setLength(24);
            }
            final byte[] bytes = message.build().toByteArray();
            final TelemetryMessageLogEntry entry = new TelemetryMessageLogEntry() {
                @Override
                public long getTimestamp() {
                    return 1700000000000L;
                }

                @Override
                public byte[] getByteArray() {
                    return bytes;
                }
            };
            entries.add(entry);
        }
        // Not a mock: a mock records every call, which would be most of what is measured
        final TelemetryMessageLog log = new TelemetryMessageLog() {
            @Override
            public String getLocation() {
                return "Default";
            }

            @Override
            public String getSystemId() {
                return "minion-1";
            }

            @Override
            public String getSourceAddress() {
                return "192.0.2.1";
            }

            @Override
            public int getSourcePort() {
                return 40000;
            }

            @Override
            public List<? extends TelemetryMessageLogEntry> getMessageList() {
                return entries;
            }
        };

        final int logs = routes / routesPerUpdate / entries.size();
        final long start = System.nanoTime();
        for (int i = 0; i < logs; i++) {
            adapter.handleMessageLog(log);
        }
        final double seconds = (System.nanoTime() - start) / 1e9;
        adapter.destroy();

        System.out.printf("routes=%d routesPerUpdate=%d: %.1f s, %.0f messages/s, %.0f routes/s%n",
                operations.get(), routesPerUpdate, seconds, logs * (double) entries.size() / seconds, operations.get() / seconds);
    }
}
