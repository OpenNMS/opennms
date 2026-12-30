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
package org.opennms.netmgt.telemetry.protocols.bmp.parser;

import static org.opennms.netmgt.telemetry.protocols.bmp.parser.BmpPackets.*;

import java.net.InetSocketAddress;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;
import org.opennms.core.ipc.sink.api.AsyncDispatcher;
import org.opennms.netmgt.telemetry.api.receiver.TelemetryMessage;
import org.opennms.netmgt.telemetry.listeners.TcpParser;

import com.codahale.metrics.MetricRegistry;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.netty.buffer.ByteBuf;

/**
 * Measures how fast one BMP session is decoded and turned into transport messages. Not part of
 * the build, run it by name: {@code -Dtest=ParserThroughput -Dbmp.routes=1000000 -Dbmp.routesPerUpdate=5}
 */
public class ParserThroughput {

    @Test
    public void measure() throws Exception {
        final int routes = Integer.parseInt(System.getProperty("bmp.routes", "1000000"));
        final int routesPerUpdate = Integer.parseInt(System.getProperty("bmp.routesPerUpdate", "5"));

        final AtomicLong messages = new AtomicLong();
        final AtomicLong bytes = new AtomicLong();
        final AsyncDispatcher<TelemetryMessage> dispatcher = new AsyncDispatcher<TelemetryMessage>() {
            @Override
            public CompletableFuture<DispatchStatus> send(final TelemetryMessage message) {
                messages.incrementAndGet();
                bytes.addAndGet(message.getBuffer().remaining());
                return CompletableFuture.completedFuture(DispatchStatus.DISPATCHED);
            }

            @Override
            public int getQueueSize() {
                return 0;
            }

            @Override
            public void close() {
            }
        };

        final BmpParser parser = new BmpParser("BMP", dispatcher, new NoDns(), Bulkhead.ofDefaults("bmp"), new MetricRegistry());
        parser.setDnsLookupsEnabled(false);
        final TcpParser.Handler session = parser.accept(new InetSocketAddress("192.0.2.1", 40000), new InetSocketAddress("192.0.2.100", 5000));

        final ByteBuf peerHeader = peerHeader(PEER_GLOBAL, 0, 0, ip("192.0.2.2"), 65002, "192.0.2.2");
        // What a transit feed carries per route: origin, a path of four, next hop, MED and three communities
        final ByteBuf attributes = buf(attr(ATTR_ORIGIN, buf(0)),
                attr(ATTR_AS_PATH, buf(2, 4), u32(65002), u32(3356), u32(64512), u32(4200000001L)),
                attr(ATTR_NEXT_HOP, buf(ip("192.0.2.2"))),
                attr(4, u32(100)),
                attr(ATTR_COMMUNITY, u32(0xFDE80064L), u32(0xFDE800C8L), u32(0x0D1C0001L)));

        // Built up front, so that only the parser is measured
        final int updates = routes / routesPerUpdate;
        final ByteBuf[] input = new ByteBuf[1000];
        for (int i = 0; i < input.length; i++) {
            final ByteBuf nlri = buf();
            for (int r = 0; r < routesPerUpdate; r++) {
                final int n = i * routesPerUpdate + r;
                nlri.writeByte(24).writeByte(1 + (n >> 16)).writeByte((n >> 8) & 0xFF).writeByte(n & 0xFF);
            }
            input[i] = bmp(ROUTE_MONITORING, peerHeader, update(none(), attributes, nlri));
        }
        long inputBytes = 0;

        final long start = System.nanoTime();
        for (int i = 0; i < updates; i++) {
            final ByteBuf message = input[i % input.length].duplicate();
            inputBytes += message.readableBytes();
            session.parse(message);
        }
        final double seconds = (System.nanoTime() - start) / 1e9;

        System.out.printf("routes=%d routesPerUpdate=%d: %.1f s, %.0f messages/s, %.0f routes/s, %.1f MB/s in, %d bytes per transport message%n",
                (long) updates * routesPerUpdate, routesPerUpdate, seconds, updates / seconds, updates * (double) routesPerUpdate / seconds,
                inputBytes / seconds / 1e6, bytes.get() / Math.max(1, messages.get()));
    }

    private static class NoDns implements org.opennms.netmgt.dnsresolver.api.DnsResolver {
        @Override
        public CompletableFuture<java.util.Optional<java.net.InetAddress>> lookup(final String hostname) {
            return CompletableFuture.completedFuture(java.util.Optional.empty());
        }

        @Override
        public CompletableFuture<java.util.Optional<String>> reverseLookup(final java.net.InetAddress inetAddress) {
            return CompletableFuture.completedFuture(java.util.Optional.empty());
        }
    }
}
