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
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpNlriState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPathAttributes;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibOperation;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibStore;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterKey;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpSummary;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouterState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRouteState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpRibQuery;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpPeerState;
import org.opennms.netmgt.telemetry.protocols.bmp.persistence.api.BmpChurn;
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
        return new BmpRibOperation.RouteAnnounced(NOW, peer, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_UNICAST, 0, InetAddressUtils.addr(prefix), length, 0, null, attributes);
    }

    private static BmpRibOperation withdraw(final BmpPeerKey peer, final String prefix, final int length) {
        return new BmpRibOperation.RouteWithdrawn(NOW, peer, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_UNICAST, 0, InetAddressUtils.addr(prefix), length, 0);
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
    public void peerIsUpAgainWhenItsRoutesArriveAfterTheSessionWasLost() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)));
        apply(new BmpRibOperation.RouterDisconnected(NOW, ROUTER, "Connection closed"));
        assertThat(this.jdbc.queryForObject("SELECT up FROM bmp_peers", Boolean.class), is(false));

        // No Peer Up message: a router does not send one for its own table on every connection
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)));
        assertThat(this.jdbc.queryForObject("SELECT up FROM bmp_peers", Boolean.class), is(true));
        assertThat(this.jdbc.queryForObject("SELECT down_reason FROM bmp_peers", String.class), is((String) null));
    }

    @Test
    public void listenerRestartDisconnectsItsRouters() {
        apply(new BmpRibOperation.RouterConnected(NOW, ROUTER, "system", "router1", null),
                announce(PEER, "10.1.0.0", 16, attributes(65002)));

        this.store.disconnectRouters("other-system", Collections.emptySet(), null, "Listener started", true);
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_routes", Integer.class), is(1));

        this.store.disconnectRouters("system", Collections.emptySet(), null, "Listener started", true);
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

    @Autowired
    private BmpRibQuery query;

    private static BmpRibQuery.RouteFilter filter(final String prefix, final BmpRibQuery.Match match) {
        final BmpRibQuery.RouteFilter filter = new BmpRibQuery.RouteFilter();
        filter.prefix = prefix;
        filter.match = match;
        return filter;
    }

    private static List<String> prefixes(final List<BmpRouteState> routes) {
        final List<String> prefixes = new ArrayList<>();
        routes.forEach(route -> prefixes.add(route.prefix));
        return prefixes;
    }

    @Test
    public void routersAndPeersAreReadWithTheirNodes() {
        this.jdbc.update("INSERT INTO node (nodeid, nodecreatetime, nodelabel, location) VALUES (101, now(), 'router-node', 'Default'), (102, now(), 'peer-node', 'Default')");
        this.jdbc.update("INSERT INTO ipinterface (id, nodeid, ipaddr) VALUES (1001, 102, '192.0.2.2')");
        this.jdbc.update("INSERT INTO bmp_asn_info (id, asn, as_name, last_updated) VALUES (1, 65002, 'EXAMPLE-AS', now())");

        apply(new BmpRibOperation.RouterConnected(NOW, ROUTER, "system", "router1", "description"),
                new BmpRibOperation.RouterIdentified(NOW, ROUTER, "system", InetAddressUtils.addr("10.0.0.1"), 101),
                new BmpRibOperation.PeerUp(NOW, PEER, "peer.example.org", "", InetAddressUtils.addr("192.0.2.1"), 179, 40000, 65001L, InetAddressUtils.addr("10.0.0.1"), 180, 90, "caps", "caps"),
                announce(PEER, "10.1.0.0", 16, attributes(65002)),
                announce(PEER, "10.2.0.0", 16, attributes(65002)));

        final BmpRouterState router = this.query.findRouters(101, 10, 0).get(0);
        assertThat(router.name, is("router1"));
        assertThat(router.nodeLabel, is("router-node"));
        assertThat(router.sourceAddress, is("192.0.2.1"));
        assertThat(router.connected, is(true));
        assertThat(router.peers, is(1));
        assertThat(router.peersUp, is(1));
        assertThat(this.query.getRouter(router.id).bgpId, is("10.0.0.1"));
        assertThat(this.query.findRouters(999, 10, 0).size(), is(0));

        final BmpPeerState listed = this.query.findPeers(router.id, null, 65002L, true, 10, 0).get(0);
        assertThat(listed.address, is("192.0.2.2"));
        assertThat(listed.asName, is("EXAMPLE-AS"));
        assertThat(listed.type, is("global"));
        assertThat(listed.peerNodeLabel, is("peer-node"));
        assertThat(listed.routerName, is("router1"));

        final BmpPeerState peer = this.query.getPeer(listed.id);
        assertThat(peer.routes.get("adj-rib-in-pre-policy"), is(2L));
        assertThat(peer.localAsn, is(65001L));

        final BmpSummary summary = this.query.getSummary();
        assertThat(summary.routersConnected, is(1));
        assertThat(summary.peersUp, is(1));
    }

    @Test
    public void routesAreFoundByPrefixOriginAndPath() {
        apply(announce(PEER, "10.0.0.0", 8, attributes(65002, 65010)),
                announce(PEER, "10.1.0.0", 16, attributes(65002, 65011)),
                announce(PEER, "10.1.2.0", 24, attributes(65002, 65011)),
                announce(PEER, "192.168.0.0", 16, attributes(65002, 65012)),
                announce(PEER, "2001:db8::", 32, attributes(65002, 65013)));

        // What a router would forward by, most specific first
        assertThat(prefixes(this.query.findRoutes(filter("10.1.2.3", BmpRibQuery.Match.COVERING))), contains("10.1.2.0/24", "10.1.0.0/16", "10.0.0.0/8"));
        assertThat(prefixes(this.query.findRoutes(filter("10.1.0.0/16", BmpRibQuery.Match.COVERING))), contains("10.1.0.0/16", "10.0.0.0/8"));
        assertThat(prefixes(this.query.findRoutes(filter("10.1.0.0/16", BmpRibQuery.Match.EXACT))), contains("10.1.0.0/16"));
        assertThat(prefixes(this.query.findRoutes(filter("10.0.0.0/8", BmpRibQuery.Match.MORE_SPECIFIC))), contains("10.0.0.0/8", "10.1.0.0/16", "10.1.2.0/24"));
        assertThat(prefixes(this.query.findRoutes(filter("2001:db8:1::1", BmpRibQuery.Match.COVERING))), contains("2001:db8::/32"));

        final BmpRibQuery.RouteFilter byOrigin = new BmpRibQuery.RouteFilter();
        byOrigin.originAs = 65011L;
        assertThat(prefixes(this.query.findRoutes(byOrigin)), contains("10.1.0.0/16", "10.1.2.0/24"));

        final BmpRibQuery.RouteFilter byPath = new BmpRibQuery.RouteFilter();
        byPath.pathAs = 65002L;
        byPath.limit = 2;
        byPath.offset = 1;
        assertThat(prefixes(this.query.findRoutes(byPath)), contains("10.1.0.0/16", "10.1.2.0/24"));

        final BmpRouteState route = this.query.findRoutes(filter("192.168.0.0/16", BmpRibQuery.Match.EXACT)).get(0);
        assertThat(route.asPath, is("[65002, 65012]"));
        assertThat(route.originAs, is(65012L));
        assertThat(route.nextHop, is("192.0.2.2"));
        assertThat(route.rib, is("adj-rib-in-pre-policy"));
        assertThat(route.peerAddress, is("192.0.2.2"));
        assertThat(route.localPref, is(100L));
    }

    @Test(expected = IllegalArgumentException.class)
    public void aPrefixThatIsNoneIsRejected() {
        this.query.findRoutes(filter("not-a-prefix", BmpRibQuery.Match.COVERING));
    }

    @Test
    public void originValidation() {
        this.jdbc.update("INSERT INTO bmp_rpki_info (id, prefix, prefix_len, prefix_len_max, origin_as, last_updated) VALUES (1, '10.1.0.0', 16, 20, 65011, now())");

        apply(announce(PEER, "10.1.0.0", 16, attributes(65002, 65011)),
                announce(PEER, "10.1.16.0", 20, attributes(65002, 65011)),
                announce(PEER, "10.1.2.0", 24, attributes(65002, 65011)),
                announce(PEER, "10.1.32.0", 20, attributes(65002, 65099)),
                announce(PEER, "10.9.0.0", 16, attributes(65002, 65011)));

        final List<BmpRouteState> routes = this.query.findRoutes(filter(null, BmpRibQuery.Match.COVERING));
        final List<String> states = new ArrayList<>();
        routes.forEach(route -> states.add(route.prefix + " " + route.rpki));
        assertThat(states, contains("10.1.0.0/16 valid",
                // Longer than the ROA allows
                "10.1.2.0/24 invalid",
                "10.1.16.0/20 valid",
                // Another origin than the ROA names
                "10.1.32.0/20 invalid",
                "10.9.0.0/16 not-found"));
    }

    @Test
    public void ipv6OriginValidationAndPeerNode() {
        this.jdbc.update("INSERT INTO bmp_rpki_info (id, prefix, prefix_len, prefix_len_max, origin_as, last_updated) VALUES (2, '2001:db8::', 32, 48, 65013, now())");
        this.jdbc.update("INSERT INTO node (nodeid, nodecreatetime, nodelabel, location) VALUES (201, now(), 'v6-peer-node', 'Default')");
        // The spelling OpenNMS stores an IPv6 interface address in
        this.jdbc.update("INSERT INTO ipinterface (id, nodeid, ipaddr) VALUES (2001, 201, '2001:0db8:0000:0000:0000:0000:0000:0002')");

        final BmpPeerKey v6Peer = new BmpPeerKey(ROUTER, BmpPeerKey.TYPE_GLOBAL, 0, InetAddressUtils.addr("2001:db8::2"), 65002, InetAddressUtils.addr("192.0.2.2"));
        apply(announce(v6Peer, "2001:db8:1::", 48, attributes(65002, 65013)),
                announce(v6Peer, "2001:db8:1:1::", 64, attributes(65002, 65013)),
                announce(v6Peer, "2001:db9::", 32, attributes(65002, 65013)));

        final List<String> states = new ArrayList<>();
        this.query.findRoutes(filter(null, BmpRibQuery.Match.COVERING)).forEach(route -> states.add(route.prefix + " " + route.rpki));
        assertThat(states, contains("2001:db8:1::/48 valid", "2001:db8:1:1::/64 invalid", "2001:db9::/32 not-found"));

        assertThat(prefixes(this.query.findRoutes(filter("2001:db8:1:1::99", BmpRibQuery.Match.COVERING))), contains("2001:db8:1:1::/64", "2001:db8:1::/48"));
        assertThat(prefixes(this.query.findRoutes(filter("2001:db8::/32", BmpRibQuery.Match.MORE_SPECIFIC))), contains("2001:db8:1::/48", "2001:db8:1:1::/64"));

        final BmpPeerState peer = this.query.findPeers(null, null, null, null, 10, 0).get(0);
        assertThat(peer.address, is("2001:db8::2"));
        assertThat(peer.peerNodeLabel, is("v6-peer-node"));
    }

    @Test
    public void historyAndChurn() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002, 65011)),
                withdraw(PEER, "10.1.0.0", 16),
                announce(PEER, "10.1.0.0", 16, attributes(65002, 65011)),
                announce(PEER, "10.2.0.0", 16, attributes(65002, 65012)));

        final List<BmpRouteState> history = this.query.findRouteHistory(filter("10.1.0.0/16", BmpRibQuery.Match.EXACT));
        assertThat(history.size(), is(3));
        assertThat(history.stream().filter(change -> change.withdrawn).count(), is(1L));

        final List<BmpChurn> byPrefix = this.query.findChurn(BmpRibQuery.ChurnBy.PREFIX, NOW.toEpochMilli() - 1000, 10);
        assertThat(byPrefix.get(0).key, is("10.1.0.0/16"));
        assertThat(byPrefix.get(0).changes, is(3L));
        assertThat(byPrefix.get(0).withdrawals, is(1L));

        assertThat(this.query.findChurn(BmpRibQuery.ChurnBy.ORIGIN_AS, NOW.toEpochMilli() - 1000, 10).get(0).key, is("65011"));
        assertThat(this.query.findChurn(BmpRibQuery.ChurnBy.PEER, NOW.toEpochMilli() - 1000, 10).get(0).changes, is(4L));
        assertThat(this.query.findChurn(BmpRibQuery.ChurnBy.PREFIX, NOW.toEpochMilli() + 1000, 10).size(), is(0));
    }

    @Test
    public void routeHistoryPartitions() {
        this.jdbc.execute("CREATE TABLE bmp_route_history_p20200101 PARTITION OF bmp_route_history FOR VALUES FROM ('2020-01-01 00:00:00+00') TO ('2020-01-02 00:00:00+00')");

        this.store.maintainRouteHistory(Duration.ofDays(7), true);
        final String partitions = "SELECT count(*) FROM pg_inherits i JOIN pg_class p ON p.oid = i.inhparent WHERE p.relname = 'bmp_route_history'";
        // Default, today and the two days ahead
        assertThat(this.jdbc.queryForObject(partitions, Integer.class), is(4));

        this.store.maintainRouteHistory(Duration.ofDays(7), true);
        assertThat(this.jdbc.queryForObject(partitions, Integer.class), greaterThanOrEqualTo(4));
    }

    private static Map<String, Object> fields(final Object... keysAndValues) {
        final Map<String, Object> fields = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            fields.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return fields;
    }

    private static BmpRibOperation entry(final String family, final int key, final Map<String, Object> fields) {
        return new BmpRibOperation.NlriAnnounced(NOW, PEER, BmpRibOperation.RIB_ADJ_IN_POST_POLICY, family, new byte[]{(byte) key}, 0, fields, attributes(65002));
    }

    private List<BmpNlriState> entries(final String family, final String... match) {
        final BmpRibQuery.NlriFilter filter = new BmpRibQuery.NlriFilter();
        filter.family = family;
        for (int i = 0; i < match.length; i += 2) {
            filter.match.put(match[i], match[i + 1]);
        }
        return this.query.findNlri(filter);
    }

    @Test
    public void entriesOfOtherAddressFamilies() {
        apply(entry("evpn", 1, fields("type", 2, "mac", "00:1b:21:3c:4d:5e", "ip", "10.1.1.5", "vni", 10100, "esi", null)),
                entry("evpn", 2, fields("type", 5, "prefix", "10.9.8.0/24", "l3vni", 5000)),
                entry("ls-node", 1, fields("igpRouterId", "0000.0000.0001", "name", "pe\"1\"")));

        assertThat(this.query.countNlri(), is(fields("evpn", 2L, "ls-node", 1L)));

        final List<BmpNlriState> evpn = entries("evpn");
        assertThat(evpn, hasSize(2));
        assertThat(evpn.get(0).data, is(fields("ip", "10.1.1.5", "mac", "00:1b:21:3c:4d:5e", "type", 2L, "vni", 10100L)));
        assertThat(evpn.get(0).rib, is("adj-rib-in-post-policy"));
        assertThat(evpn.get(0).peerAddress, is("192.0.2.2"));
        assertThat(evpn.get(0).localPref, is(100L));

        // Found by the value of a field, whether it is stored as a number or as a string
        assertThat(entries("evpn", "mac", "00:1b:21:3c:4d:5e"), hasSize(1));
        assertThat(entries("evpn", "vni", "10100"), hasSize(1));
        assertThat(entries("evpn", "vni", "10100", "type", "5"), hasSize(0));
        assertThat(entries(null, "name", "pe\"1\"").get(0).family, is("ls-node"));

        // Announced again, the entry is replaced
        apply(entry("evpn", 1, fields("type", 2, "mac", "00:1b:21:3c:4d:5e", "vni", 10200)));
        assertThat(entries("evpn", "vni", "10100"), hasSize(0));
        assertThat(entries("evpn", "vni", "10200"), hasSize(1));

        apply(new BmpRibOperation.NlriWithdrawn(NOW, PEER, BmpRibOperation.RIB_ADJ_IN_POST_POLICY, "evpn", new byte[]{1}, 0));
        assertThat(entries("evpn"), hasSize(1));

        // The end of the peer session ends what its RIBs held, of every family
        apply(new BmpRibOperation.PeerDown(NOW, PEER, "gone"));
        assertThat(this.query.countNlri().isEmpty(), is(true));
    }

    @Test
    public void entriesFindTheNodeTheyAreAbout() {
        this.jdbc.update("INSERT INTO node (nodeid, nodecreatetime, nodelabel, location) VALUES (201, now(), 'pe1', 'Default'), (202, now(), 'pe2', 'Default'), (203, now(), 'elsewhere', 'Default')");
        this.jdbc.update("INSERT INTO ipinterface (id, nodeid, ipaddr) VALUES (2001, 201, '10.0.0.1'), (2002, 202, '2001:0db8:0000:0000:0000:0000:0000:0002'), (2003, 203, '10.0.0.3')");

        apply(entry("ls-node", 1, fields("igpRouterId", "0000.0000.0001", "routerId", "10.0.0.1")),
                entry("ls-node", 2, fields("igpRouterId", "0000.0000.0002", "routerIdV6", "2001:db8::2")),
                // An OSPF router is identified by an address, a network by two
                entry("ls-node", 3, fields("igpRouterId", "10.0.0.3")),
                entry("ls-node", 4, fields("igpRouterId", "10.0.0.3:10.1.2.2")),
                entry("ls-node", 5, fields("igpRouterId", "0000.0000.0005", "routerId", "10.0.0.99")));

        final BmpRibQuery.NlriFilter filter = new BmpRibQuery.NlriFilter();
        filter.family = "ls-node";
        filter.nodeAddressFields = Arrays.asList("routerId", "routerIdV6", "igpRouterId");
        final List<BmpNlriState> nodes = this.query.findNlri(filter);

        assertThat(nodes.stream().map(n -> n.entryNodeLabel).collect(java.util.stream.Collectors.toList()),
                contains("pe1", "pe2", "elsewhere", null, null));
        assertThat(nodes.get(0).entryNodeId, is(201));

        // Not looked for unless asked
        assertThat(entries("ls-node").get(0).entryNodeId, is(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    public void prefixesThatDifferInTheirHostBitsOnlyAreOneRoute() {
        apply(announce(PEER, "10.1.0.9", 16, attributes(65002)),
                announce(PEER, "10.1.0.0", 16, attributes(65002, 65005)));

        assertThat(routes(), contains("10.1.0.0/16"));
        assertThat(this.jdbc.queryForObject("SELECT origin_as FROM bmp_routes", Long.class), is(65005L));
    }

    @Test
    public void ipv6PrefixOfMappedIpv4Addresses() throws Exception {
        // Java knows the address ::ffff:10.0.0.0 as the IPv4 address 10.0.0.0
        final java.net.InetAddress mapped = java.net.InetAddress.getByAddress(new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff, 10, 0, 0, 0});
        apply(new BmpRibOperation.RouteAnnounced(NOW, PEER, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_UNICAST, 0, mapped, 104, 0, null, attributes(65002)));

        assertThat(this.jdbc.queryForObject("SELECT family(prefix) || '/' || masklen(prefix) FROM bmp_routes", String.class), is("6/104"));

        apply(new BmpRibOperation.RouteWithdrawn(NOW, PEER, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_UNICAST, 0, mapped, 104, 0));
        assertThat(routes(), is(Collections.emptyList()));
    }

    @Test
    public void withdrawalIsRecordedWithWhatWasWithdrawn() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002, 65003)));
        apply(withdraw(PEER, "10.1.0.0", 16));

        assertThat(this.jdbc.queryForObject("SELECT origin_as FROM bmp_route_history WHERE withdrawn", Long.class), is(65003L));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_route_history WHERE withdrawn AND attributes IS NOT NULL", Integer.class), is(1));

        final BmpChurn churn = this.query.findChurn(BmpRibQuery.ChurnBy.ORIGIN_AS, 0, 10).get(0);
        assertThat(churn.key, is("65003"));
        assertThat(churn.changes, is(2L));
        assertThat(churn.withdrawals, is(1L));
    }

    @Test
    public void fieldsThatOnlyLookLikeAddressesFindNoNode() {
        apply(entry("evpn", 1, fields("mac", "00:1b:21:3c:4d:5e", "name", "1:2:3:4:5:6:7:8:9", "other", "::1::2")));

        final BmpRibQuery.NlriFilter filter = new BmpRibQuery.NlriFilter();
        filter.family = "evpn";
        filter.nodeAddressFields = Arrays.asList("mac", "name", "other");
        assertThat(this.query.findNlri(filter).get(0).entryNodeId, is(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    public void firstReportOfTheEndOfASessionSaysWhy() {
        apply(new BmpRibOperation.RouterConnected(NOW, ROUTER, "system", "router1", null),
                new BmpRibOperation.RouterDisconnected(NOW, ROUTER, "Terminated by the router: out of resources"),
                new BmpRibOperation.RouterDisconnected(NOW.plusSeconds(1), ROUTER, "Connection closed"));

        assertThat(this.jdbc.queryForObject("SELECT term_reason FROM bmp_routers", String.class), is("Terminated by the router: out of resources"));
    }

    private int count(final String table) {
        return this.jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    @Test
    public void aPrefixInTwoAddressFamiliesIsTwoRoutes() {
        final java.net.InetAddress prefix = InetAddressUtils.addr("10.0.0.1");
        apply(new BmpRibOperation.RouteAnnounced(NOW, PEER, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_UNICAST, 0, prefix, 32, 0, null, attributes(65002)),
                new BmpRibOperation.RouteAnnounced(NOW, PEER, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_LABELED_UNICAST, 0, prefix, 32, 0, "16001", attributes(65002)));
        assertThat(count("bmp_routes"), is(2));

        apply(new BmpRibOperation.RouteWithdrawn(NOW, PEER, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY, BmpRibOperation.SAFI_LABELED_UNICAST, 0, prefix, 32, 0));
        assertThat(this.jdbc.queryForList("SELECT safi FROM bmp_routes", Integer.class), contains(1));

        final BmpRibQuery.RouteFilter filter = new BmpRibQuery.RouteFilter();
        filter.prefix = "10.0.0.1/32";
        assertThat(this.query.findRoutes(filter).get(0).safi, is("unicast"));
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM bmp_route_history WHERE safi = 4", Integer.class), is(2));
    }

    @Test
    public void nulCharactersOfARouterAreLeftOut() {
        // Some routers pad their strings, and PostgreSQL stores no NUL
        apply(new BmpRibOperation.RouterConnected(NOW, ROUTER, "system", "router1\0\0", "An\0 OS"),
                new BmpRibOperation.PeerUp(NOW, PEER, "peer\0", "table\0", null, null, null, null, null, null, null, "cap\0", null),
                new BmpRibOperation.PeerDown(NOW, PEER, "gone\0"),
                new BmpRibOperation.RouterDisconnected(NOW, ROUTER, "closed\0"));

        assertThat(this.jdbc.queryForObject("SELECT name || '|' || description || '|' || term_reason FROM bmp_routers", String.class), is("router1|An OS|closed"));
        assertThat(this.jdbc.queryForObject("SELECT hostname || '|' || table_name || '|' || capabilities_sent || '|' || down_reason FROM bmp_peers", String.class), is("peer|table|cap|gone"));
    }

    @Test
    public void laterSessionOfARouterReplacesTheEarlierOne() {
        apply(new BmpRibOperation.RouterSession(NOW, ROUTER, 1000), announce(PEER, "10.1.0.0", 16, attributes(65002)));
        assertThat(this.jdbc.queryForObject("SELECT connected FROM bmp_routers", Boolean.class), is(true));

        // The router connected again: what the session before it left is void
        apply(new BmpRibOperation.RouterSession(NOW.plusSeconds(1), ROUTER, 2000));
        assertThat(routes(), is(Collections.emptyList()));
        assertThat(count("bmp_peers WHERE up"), is(0));

        apply(new BmpRibOperation.RouterSession(NOW.plusSeconds(1), ROUTER, 2000), announce(PEER, "10.2.0.0", 16, attributes(65002)));

        // What is left of the earlier session arrives late, its end included
        apply(new BmpRibOperation.RouterSession(NOW.plusSeconds(2), ROUTER, 1000),
                announce(PEER, "10.9.0.0", 16, attributes(65002)),
                new BmpRibOperation.RouterDisconnected(NOW.plusSeconds(2), ROUTER, "Connection closed"));
        assertThat(routes(), contains("10.2.0.0/16"));
        assertThat(this.jdbc.queryForObject("SELECT connected FROM bmp_routers", Boolean.class), is(true));

        // The end of the current session
        apply(new BmpRibOperation.RouterSession(NOW.plusSeconds(3), ROUTER, 2000),
                new BmpRibOperation.RouterDisconnected(NOW.plusSeconds(3), ROUTER, "Connection closed"));
        assertThat(routes(), is(Collections.emptyList()));
        assertThat(this.jdbc.queryForObject("SELECT connected FROM bmp_routers", Boolean.class), is(false));

        // A session that seems older, as the clock of the system that took it is behind, is not shut out
        apply(new BmpRibOperation.RouterSession(NOW.plusSeconds(4), ROUTER, 1500), announce(PEER, "10.3.0.0", 16, attributes(65002)));
        assertThat(routes(), contains("10.3.0.0/16"));
        assertThat(this.jdbc.queryForObject("SELECT session FROM bmp_routers WHERE connected", Long.class), is(1500L));
    }

    @Test
    public void reportOfConnectedRoutersDisconnectsThoseThatLeftBeforeIt() {
        apply(new BmpRibOperation.RouterConnected(NOW, ROUTER, "system", "router1", null),
                announce(PEER, "10.1.0.0", 16, attributes(65002)));

        // Listed as connected
        assertThat(this.store.disconnectRouters("system", Collections.singleton(ROUTER.sourceAddress), NOW.plusSeconds(10), "Connection closed", true), is(0));
        // Connected after the report was made
        assertThat(this.store.disconnectRouters("system", Collections.emptySet(), NOW.minusSeconds(10), "Connection closed", true), is(0));
        assertThat(routes(), contains("10.1.0.0/16"));

        assertThat(this.store.disconnectRouters("system", Collections.emptySet(), NOW.plusSeconds(10), "Connection closed", true), is(1));
        assertThat(routes(), is(Collections.emptyList()));
        assertThat(this.jdbc.queryForObject("SELECT term_reason FROM bmp_routers WHERE NOT connected", String.class), is("Connection closed"));
    }

    @Test
    public void routesForgottenWithTheirPeerOrRouterAreWithdrawnInTheHistory() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)));
        apply(new BmpRibOperation.PeerDown(NOW.plusSeconds(1), PEER, "Closed by the peer"));
        assertThat(this.jdbc.queryForObject("SELECT origin_as FROM bmp_route_history WHERE withdrawn", Long.class), is(65002L));

        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)));
        apply(new BmpRibOperation.RouterDisconnected(NOW.plusSeconds(2), ROUTER, "Connection closed"));
        assertThat(count("bmp_route_history WHERE withdrawn"), is(2));

        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)));
        apply(new BmpRibOperation.PeerUp(NOW.plusSeconds(3), PEER, null, "", null, null, null, null, null, null, null, null, null));
        assertThat(count("bmp_route_history WHERE withdrawn"), is(3));

        // Not without history
        this.store.apply(Arrays.asList(announce(PEER, "10.1.0.0", 16, attributes(65002)), new BmpRibOperation.PeerDown(NOW.plusSeconds(4), PEER, "Closed by the peer")), false);
        assertThat(count("bmp_route_history WHERE withdrawn"), is(3));
    }

    @Test
    public void attributesOfAWithdrawalAreKeptForTheHistory() {
        apply(announce(PEER, "10.1.0.0", 16, attributes(65002)), announce(PEER, "10.2.0.0", 16, attributes(65003)));
        // Routes that stood for a long time
        this.jdbc.update("UPDATE bmp_path_attributes SET last_seen = now() - interval '30 days'");

        apply(withdraw(PEER, "10.1.0.0", 16));
        apply(new BmpRibOperation.PeerDown(NOW, PEER, "Closed by the peer"));

        assertThat(this.store.removeUnusedPathAttributes(Duration.ofDays(8)), is(0));
        assertThat(count("bmp_route_history h JOIN bmp_path_attributes a ON a.hash = h.attributes WHERE h.withdrawn"), is(2));
    }

    @Test
    public void historyWrittenBeforeItsPartitionExistsIsMovedThere() {
        final Instant today = Instant.now();
        this.store.apply(Collections.singletonList(new BmpRibOperation.RouteAnnounced(today, PEER, BmpRibOperation.RIB_ADJ_IN_PRE_POLICY,
                BmpRibOperation.SAFI_UNICAST, 0, InetAddressUtils.addr("10.1.0.0"), 16, 0, null, attributes(65002))), true);
        assertThat(count("bmp_route_history_default"), is(1));

        this.store.maintainRouteHistory(Duration.ofDays(7), true);
        assertThat(count("bmp_route_history_default"), is(0));
        assertThat(count("bmp_route_history"), is(1));
    }

    @Test
    public void historyIsRemovedButNotPreparedForWhenItIsOff() {
        this.jdbc.execute("CREATE TABLE bmp_route_history_p20200101 PARTITION OF bmp_route_history FOR VALUES FROM ('2020-01-01 00:00:00+00') TO ('2020-01-02 00:00:00+00')");

        this.store.maintainRouteHistory(Duration.ofDays(7), false);
        // The default partition only
        assertThat(count("pg_inherits i JOIN pg_class p ON p.oid = i.inhparent WHERE p.relname = 'bmp_route_history'"), is(1));
    }
}
