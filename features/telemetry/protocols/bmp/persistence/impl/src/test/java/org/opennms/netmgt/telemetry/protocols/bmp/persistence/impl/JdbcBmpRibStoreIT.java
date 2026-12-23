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
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;

import java.net.InetAddress;
import java.time.Duration;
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
public class JdbcBmpRibStoreIT {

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
        return new BmpRibOperation.RouteAnnounced(NOW, peer, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, 0, InetAddressUtils.addr(prefix), length, 0, null, attributes);
    }

    private static BmpRibOperation withdraw(final BmpPeerKey peer, final String prefix, final int length) {
        return new BmpRibOperation.RouteWithdrawn(NOW, peer, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, 0, InetAddressUtils.addr(prefix), length, 0);
    }

    private List<String> routes() {
        return this.jdbc.queryForList("SELECT prefix::text FROM bmp_routes ORDER BY prefix", String.class);
    }

    private void apply(final BmpRibOperation... operations) {
        this.store.apply(Arrays.asList(operations), true);
    }

    @Test
    public void announceUpdateAndWithdraw() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002, 65003)),
                announce(PEER, "2001:db8:1::", 48, attributes(65002, 65003)));
        assertThat(routes(), contains("10.1.0.0/16", "2001:db8:1::/48"));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_path_attributes", Integer.class), is(1));
        assertThat(this.jdbc.queryForObject("SELECT up FROM bmp_peers", Boolean.class), is(true));

        // The same route with other attributes replaces the row
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002, 65004)));
        assertThat(this.jdbc.queryForObject("SELECT origin_as FROM bmp_routes WHERE prefix = '10.1.0.0/16'", Long.class), is(65004L));
        assertThat(this.jdbc.queryForObject("SELECT a.as_path_asns[2] FROM bmp_routes r JOIN bmp_path_attributes a ON a.hash = r.attributes WHERE r.prefix = '10.1.0.0/16'", Long.class), is(65004L));

        apply(withdraw(PEER, "10.1.0.0", 16));
        assertThat(routes(), contains("2001:db8:1::/48"));

        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_route_history", Integer.class), is(4));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_route_history WHERE withdrawn", Integer.class), is(1));
    }

    @Test
    public void lastChangeOfARouteWinsWithinABatch() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)),
                withdraw(PEER, "10.1.0.0", 16),
                withdraw(PEER, "10.2.0.0", 16),
                announce(PEER, "10.2.0.0", 16, attributes(65002)),
                announce(PEER, "10.2.0.0", 16, attributes(65002, 65005)));

        assertThat(routes(), contains("10.2.0.0/16"));
        assertThat(this.jdbc.queryForObject("SELECT origin_as FROM bmp_routes", Long.class), is(65005L));
    }

    @Test
    public void bitsBeyondThePrefixLengthAreCleared() {
        apply(announce(PEER, "10.1.2.3", 16, attributes(65002)));
        assertThat(routes(), contains("10.1.0.0/16"));

        apply(withdraw(PEER, "10.1.9.9", 16));
        assertThat(routes(), is(Collections.emptyList()));
    }

    @Test
    public void lookupByContainedAddress() {
        apply(announce(PEER, "10.0.0.0", 8, attributes(65002)),
                announce(PEER, "10.1.0.0", 16, attributes(65002)),
                announce(PEER, "192.168.0.0", 16, attributes(65002)));

        assertThat(this.jdbc.queryForList("SELECT prefix::text FROM bmp_routes WHERE prefix = ANY (SELECT network(set_masklen('10.1.2.3'::inet, n)) FROM generate_series(0, 32) n) ORDER BY masklen(prefix) DESC", String.class),
                contains("10.1.0.0/16", "10.0.0.0/8"));

        // The more specifics of a prefix are a range
        assertThat(this.jdbc.queryForList("SELECT prefix::text FROM bmp_routes WHERE prefix >= '10.0.0.0/8'::cidr AND prefix <= set_masklen(broadcast('10.0.0.0/8'::cidr), 32) ORDER BY prefix", String.class),
                contains("10.0.0.0/8", "10.1.0.0/16"));
    }

    @Test
    public void peerAndRouterStateEndRoutes() {
        final BmpPeerKey other = new BmpPeerKey(ROUTER, BmpPeerKey.TYPE_GLOBAL, 0, InetAddressUtils.addr("192.0.2.3"), 65003, InetAddressUtils.addr("192.0.2.3"));
        apply(new BmpRibOperation.RouterConnected(NOW, ROUTER, "system", "router1", "description"),
                new BmpRibOperation.RouterIdentified(NOW, ROUTER, "system", InetAddressUtils.addr("10.0.0.1"), null),
                new BmpRibOperation.PeerUp(NOW, PEER, "peer.example.org", "", InetAddressUtils.addr("192.0.2.1"), 179, 40000, 65001L, InetAddressUtils.addr("10.0.0.1"), 180, 90, "caps", "caps"),
                announce(PEER, "10.1.0.0", 16, attributes(65002)),
                announce(other, "10.1.0.0", 16, attributes(65003)));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Integer.class), is(2));
        assertThat(this.jdbc.queryForObject("SELECT host(bgp_id) FROM bmp_routers WHERE connected", String.class), is("10.0.0.1"));

        // A new session of the peer starts from an empty table
        apply(new BmpRibOperation.PeerUp(NOW, PEER, null, "", null, null, null, null, null, null, null, null, null));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Integer.class), is(1));

        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)),
                new BmpRibOperation.PeerDown(NOW, PEER, "Closed by the peer"));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Integer.class), is(1));
        assertThat(this.jdbc.queryForObject("SELECT down_reason FROM bmp_peers WHERE NOT up", String.class), is("Closed by the peer"));

        apply(new BmpRibOperation.RouterDisconnected(NOW, ROUTER, "Connection closed"));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Integer.class), is(0));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_peers WHERE up", Integer.class), is(0));
        assertThat(this.jdbc.queryForObject("SELECT term_reason FROM bmp_routers WHERE NOT connected", String.class), is("Connection closed"));
    }

    @Test
    public void listenerRestartDisconnectsItsRouters() {
        apply(new BmpRibOperation.RouterConnected(NOW, ROUTER, "system", "router1", null),
                announce(PEER, "10.1.0.0", 16, attributes(65002)));

        this.store.disconnectRouters("other-system", "Listener started");
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Integer.class), is(1));

        this.store.disconnectRouters("system", "Listener started");
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Integer.class), is(0));
        assertThat(this.jdbc.queryForObject("SELECT connected FROM bmp_routers", Boolean.class), is(false));
    }

    @Test
    public void storeRecoversFromRowsRemovedBehindItsBack() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)));
        this.jdbc.update("DELETE FROM bmp_routers");

        apply(announce(PEER, "10.2.0.0", 16, attributes(65002)));
        assertThat(routes(), contains("10.2.0.0/16"));
    }

    @Test
    public void unusedPathAttributesAreRemoved() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)),
                announce(PEER, "10.2.0.0", 16, attributes(65002, 65003)));
        apply(withdraw(PEER, "10.2.0.0", 16));

        // Too young to be sure no transaction is about to refer to them
        assertThat(this.store.removeUnusedPathAttributes(Duration.ZERO), is(0));

        this.jdbc.update("UPDATE bmp_path_attributes SET last_seen = now() - interval '2 days'");
        assertThat(this.store.removeUnusedPathAttributes(Duration.ofDays(1)), is(1));
        assertThat(this.jdbc.queryForObject("SELECT origin_as FROM bmp_path_attributes", Long.class), is(65002L));
    }

    @Test
    public void routeHistoryPartitions() {
        this.jdbc.execute("CREATE TABLE bmp_route_history_p20200101 PARTITION OF bmp_route_history FOR VALUES FROM ('2020-01-01') TO ('2020-01-02')");

        this.store.maintainRouteHistory(Duration.ofDays(7));
        final String partitions = "SELECT count(*) FROM pg_inherits i JOIN pg_class p ON p.oid = i.inhparent WHERE p.relname = 'bmp_route_history'";
        // Default, today and the two days ahead
        assertThat(this.jdbc.queryForObject(partitions, Integer.class), is(4));

        this.store.maintainRouteHistory(Duration.ofDays(7));
        assertThat(this.jdbc.queryForObject(partitions, Integer.class), greaterThanOrEqualTo(4));
    }
}
