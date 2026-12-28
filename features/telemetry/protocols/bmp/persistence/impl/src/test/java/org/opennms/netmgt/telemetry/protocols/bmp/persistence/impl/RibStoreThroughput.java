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
package org.opennms.netmgt.telemetry.protocols.bmp.persistence.impl;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPathAttributes;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterKey;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

@RunWith(OpenNMSJUnit4ClassRunner.class)
@ContextConfiguration(locations = {
        "classpath:/META-INF/opennms/applicationContext-commonConfigs.xml",
        "classpath:/META-INF/opennms/applicationContext-minimal-conf.xml",
        "classpath:/META-INF/opennms/applicationContext-soa.xml",
        "classpath:/META-INF/opennms/applicationContext-dao.xml",
        "classpath:/META-INF/opennms/applicationContext-mockConfigManager.xml",
        "classpath*:/META-INF/opennms/component-dao.xml",
        "classpath:/META-INF/opennms/mockEventIpcManager.xml"})
@JUnitConfigurationEnvironment
@JUnitTemporaryDatabase(reuseDatabase = false, dirtiesContext = true)
/**
 * Measures how fast routes are written. Not part of the build, run it by name:
 * {@code -Dit.test=RibStoreThroughput -Dbmp.routes=1000000 -Dbmp.batch=1000 -Dbmp.history=false}
 */
public class RibStoreThroughput {

    private static final Instant NOW = Instant.parse("2026-12-23T12:00:00Z");

    private static final BmpRouterKey ROUTER = new BmpRouterKey("Default", InetAddressUtils.addr("192.0.2.1"));
    private static final BmpPeerKey PEER = new BmpPeerKey(ROUTER, BmpPeerKey.TYPE_GLOBAL, 0, InetAddressUtils.addr("192.0.2.2"), 65002, InetAddressUtils.addr("192.0.2.2"));

    @Autowired
    private DataSource dataSource;

    @Autowired
    private BmpRibStore store;

    private JdbcTemplate jdbc;

    @Before
    public void setUp() {
        this.jdbc = new JdbcTemplate(this.dataSource);
    }

    private static BmpPathAttributes attributes(final long... asPath) {
        final List<Long> asns = new ArrayList<>();
        for (final long as : asPath) {
            asns.add(as);
        }
        return new BmpPathAttributes(UUID.nameUUIDFromBytes(Arrays.toString(asPath).getBytes()), "igp", Arrays.toString(asPath), asns,
                asns.size(), asns.get(asns.size() - 1), InetAddressUtils.addr("192.0.2.2"), null, 100L, null,
                "65002:100", null, null, null, null, false);
    }

    private static BmpRibOperation announce(final BmpPeerKey peer, final String prefix, final int length, final BmpPathAttributes attributes) {
        return new BmpRibOperation.RouteAnnounced(NOW, peer, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_UNICAST, 0, InetAddressUtils.addr(prefix), length, 0, null, attributes);
    }

    private static BmpRibOperation withdraw(final BmpPeerKey peer, final String prefix, final int length) {
        return new BmpRibOperation.RouteWithdrawn(NOW, peer, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_UNICAST, 0, InetAddressUtils.addr(prefix), length, 0);
    }

    @Test
    public void measure() throws Exception {
        final int routes = Integer.parseInt(System.getProperty("bmp.routes", "100000"));
        final int batch = Integer.parseInt(System.getProperty("bmp.batch", "1000"));
        final int peers = Integer.parseInt(System.getProperty("bmp.peers", "1"));
        final int threads = Integer.parseInt(System.getProperty("bmp.threads", "1"));
        final boolean history = Boolean.parseBoolean(System.getProperty("bmp.history", "false"));

        // About 150k distinct attribute sets per million routes, as in a full Internet table
        final BmpPathAttributes[] attributes = new BmpPathAttributes[Math.max(1, routes * 15 / 100)];
        for (int i = 0; i < attributes.length; i++) {
            attributes[i] = attributes(65002, 3356, 64512 + (i % 60000), 4200000000L + i);
        }

        // Every peer is a session of its own router, as routers are what is written in parallel
        final BmpPeerKey[] peerKeys = new BmpPeerKey[peers];
        for (int p = 0; p < peers; p++) {
            final BmpRouterKey router = new BmpRouterKey("Default", InetAddressUtils.addr("192.0.2." + (p + 1)));
            peerKeys[p] = new BmpPeerKey(router, BmpPeerKey.TYPE_GLOBAL, 0, InetAddressUtils.addr("198.51.100." + (p + 1)), 65002, InetAddressUtils.addr("198.51.100." + (p + 1)));
        }

        System.out.printf("routes=%d peers=%d threads=%d batch=%d history=%s%n", routes, peers, threads, batch, history);
        run("initial tables", routes, peerKeys, threads, batch, history, (peer, i) -> announce(peer, prefix(i), 24, attributes[i % attributes.length]));
        run("update 10% of routes", routes / 10, peerKeys, threads, batch, history, (peer, i) -> announce(peer, prefix(i * 10), 24, attributes[(i + 1) % attributes.length]));
        run("withdraw 10% of routes", routes / 10, peerKeys, threads, batch, history, (peer, i) -> withdraw(peer, prefix(i * 10 + 5), 24));

        this.jdbc.execute("ANALYZE bmp_routes");
        final long lookupStart = System.nanoTime();
        int found = 0;
        for (int i = 0; i < 1000; i++) {
            found += this.jdbc.queryForList("SELECT r.peer_id FROM bmp_routes r WHERE r.prefix = ANY (SELECT network(set_masklen(?::inet, n)) FROM generate_series(0, 32) n)",
                    Long.class, prefix((i * 7919) % routes).replace(".0", ".9")).size();
        }
        System.out.printf("%-24s %8.2f ms per lookup, %d routes per lookup%n", "covering routes", (System.nanoTime() - lookupStart) / 1e6 / 1000, found / 1000);

        final long downStart = System.nanoTime();
        this.store.apply(Collections.singletonList(new BmpRibOperation.PeerDown(NOW, peerKeys[0], "measurement")), history);
        System.out.printf("%-24s %8.1f s for %d routes%n", "peer down", (System.nanoTime() - downStart) / 1e9, routes);

        System.out.println("table sizes: " + this.jdbc.queryForList(
                "SELECT relname, pg_size_pretty(pg_total_relation_size(oid)) AS size FROM pg_class WHERE relname IN ('bmp_routes', 'bmp_path_attributes', 'bmp_route_history_default')"));
    }

    private static String prefix(final int i) {
        // Distinct /24 prefixes
        return ((i >> 16) + 1) + "." + ((i >> 8) & 0xFF) + "." + (i & 0xFF) + ".0";
    }

    private void run(final String name, final int routes, final BmpPeerKey[] peers, final int threads, final int batch, final boolean history,
                     final java.util.function.BiFunction<BmpPeerKey, Integer, BmpRibOperation> operation) throws Exception {
        final long start = System.nanoTime();
        final java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(threads);
        final List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        for (final BmpPeerKey peer : peers) {
            futures.add(executor.submit(() -> {
                final List<BmpRibOperation> operations = new ArrayList<>(batch);
                for (int i = 0; i < routes; i++) {
                    operations.add(operation.apply(peer, i));
                    if (operations.size() == batch) {
                        this.store.apply(operations, history);
                        operations.clear();
                    }
                }
                this.store.apply(operations, history);
            }));
        }
        for (final java.util.concurrent.Future<?> future : futures) {
            future.get();
        }
        executor.shutdown();
        final double seconds = (System.nanoTime() - start) / 1e9;
        System.out.printf("%-24s %8.1f s %10.0f routes/s   bmp_routes: %s (%d rows)%n", name, seconds, (double) routes * peers.length / seconds,
                this.jdbc.queryForObject("SELECT pg_size_pretty(pg_total_relation_size('bmp_routes'))", String.class),
                this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Long.class));
    }
}
