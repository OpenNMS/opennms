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
package org.opennms.web.rest.v2;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.config.PollerConfig;
import org.opennms.netmgt.config.PollerConfigFactory;
import org.opennms.netmgt.config.poller.Package;
import org.opennms.netmgt.filter.FilterDaoFactory;
import org.opennms.netmgt.filter.api.FilterDao;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code GET /nodes/{nodeCriteria}/ipinterfaces/{ipAddress}/pollingPackages}. Most tests use a mock poller
 * config, since what they check is the resource: who may call it, which interface it resolves. The
 * {@code RealConfig} tests run a real poller config with a stub FilterDao, through Pollerd's package map and
 * the package ranges.
 */
@RunWith(OpenNMSJUnit4ClassRunner.class)
@WebAppConfiguration
@ContextConfiguration(locations={
        "classpath:/META-INF/opennms/applicationContext-soa.xml",
        "classpath:/META-INF/opennms/applicationContext-commonConfigs.xml",
        "classpath:/META-INF/opennms/applicationContext-minimal-conf.xml",
        "classpath:/META-INF/opennms/applicationContext-dao.xml",
        "classpath:/META-INF/opennms/applicationContext-mockConfigManager.xml",
        "classpath*:/META-INF/opennms/component-service.xml",
        "classpath*:/META-INF/opennms/component-dao.xml",
        "classpath:/META-INF/opennms/applicationContext-databasePopulator.xml",
        "classpath:/META-INF/opennms/mockEventIpcManager.xml",
        "file:src/main/webapp/WEB-INF/applicationContext-svclayer.xml",
        "file:src/main/webapp/WEB-INF/applicationContext-cxf-common.xml"
})
@JUnitConfigurationEnvironment(systemProperties = "org.opennms.timeseries.strategy=integration")
@JUnitTemporaryDatabase
@Transactional
public class NodeIpInterfacePollingPackagesIT extends AbstractSpringJerseyRestTestCase {

    private static final String IPV6_STORED = "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5";

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private TransactionTemplate m_transactionTemplate;

    private PollerConfig m_pollerConfig;
    private PollerConfig m_originalPollerConfig;
    private FilterDao m_filterDao;
    private int m_nodeId;

    public NodeIpInterfacePollingPackagesIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_nodeId = m_databasePopulator.getNode1().getId();

        final Package example1 = new Package("example1");
        m_pollerConfig = mock(PollerConfig.class);
        when(m_pollerConfig.getAllPackageMatches(anyString())).thenReturn(List.of());
        when(m_pollerConfig.getAllPackageMatches("192.168.1.1")).thenReturn(List.of("example1"));
        when(m_pollerConfig.getAllPackageMatches(InetAddressUtils.str(InetAddressUtils.addr(IPV6_STORED)))).thenReturn(List.of("example1"));
        when(m_pollerConfig.getPackage("example1")).thenReturn(example1);
        when(m_pollerConfig.isServiceInPackageAndEnabled(anyString(), any(Package.class))).thenReturn(false);
        when(m_pollerConfig.isServiceInPackageAndEnabled(eq("ICMP"), any(Package.class))).thenReturn(true);
        // The factory is a static singleton the next test's Spring context reads too (its
        // serviceMonitorRegistry bean comes from it), so the real one goes back after each test.
        m_originalPollerConfig = PollerConfigFactory.getInstance();
        PollerConfigFactory.setInstance(m_pollerConfig);

        setUser("admin", new String[] { "ROLE_ADMIN" });
    }

    @Override
    protected void afterServletDestroy() throws Exception {
        // Null when setup failed before the swap: then there is nothing to put back.
        if (m_originalPollerConfig != null) {
            PollerConfigFactory.setInstance(m_originalPollerConfig);
        }
        if (m_filterDao != null) {
            // Back to the lazily created JdbcFilterDao.
            FilterDaoFactory.setInstance(null);
        }
    }

    private String url(final Object node, final String ipAddress) {
        return "/nodes/" + node + "/ipinterfaces/" + ipAddress + "/pollingPackages";
    }

    private static void assertExample1WithIcmp(final String json) {
        final JSONArray packages = new JSONArray(json);
        assertEquals(1, packages.length());
        assertEquals("example1", packages.getJSONObject(0).getString("name"));
        assertEquals(List.of("ICMP"), packages.getJSONObject(0).getJSONArray("services").toList());
    }

    @Test
    public void testPollingPackagesForAdmin() throws Exception {
        // 192.168.1.1 has ICMP and SNMP; the mock enables only ICMP.
        assertExample1WithIcmp(sendRequest(GET, url(m_nodeId, "192.168.1.1"), 200));
    }

    @Test
    public void testPollingPackagesByForeignSourceAndId() throws Exception {
        // The populator's foreign source is "imported:", whose own colon makes "imported::1" ambiguous.
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_nodeId);
            node.setForeignSource("JUnit");
            m_databasePopulator.getNodeDao().update(node);
            m_databasePopulator.getNodeDao().flush();
            return null;
        });

        assertExample1WithIcmp(sendRequest(GET, url("JUnit:1", "192.168.1.1"), 200));
    }

    @Test
    public void testPollingPackagesIpv6() throws Exception {
        // Compressed, with the scope id's % encoded as %25 in the path segment.
        assertExample1WithIcmp(sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd%255"), 200));
    }

    // A wrong scope matches nothing. No scope matches the node's only interface with that address.
    @Test
    public void testPollingPackagesHonoursIpv6Scope() throws Exception {
        sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd%256"), 404);
        assertExample1WithIcmp(sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd"), 200));
    }

    @Test
    public void testPollingPackagesForbiddenForNonAdmin() throws Exception {
        setUser("user", new String[] { "ROLE_USER" });
        sendRequest(GET, url(m_nodeId, "192.168.1.1"), 403);
        // Checked before the lookup, so a non-admin cannot learn which nodes exist.
        sendRequest(GET, url(99999, "192.168.1.1"), 403);
    }

    @Test
    public void testPollingPackagesUnknownNode() throws Exception {
        sendRequest(GET, url(99999, "192.168.1.1"), 404);
    }

    @Test
    public void testPollingPackagesUnknownInterface() throws Exception {
        // node2's address: never another node's interface.
        sendRequest(GET, url(m_nodeId, "192.168.2.1"), 404);
        sendRequest(GET, url(m_nodeId, "10.99.99.99"), 404);
    }

    @Test
    public void testPollingPackagesMalformedAddress() throws Exception {
        sendRequest(GET, url(m_nodeId, "not-an-ip"), 400);
        // A scope name would resolve against the OpenNMS server's own NICs, not the device's: refused.
        sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd%25lo0"), 400);
    }

    // The address is checked before anything is looked up, as on every interface endpoint.
    @Test
    public void testPollingPackagesMalformedBeforeUnknownNode() throws Exception {
        sendRequest(GET, url(99999, "not-an-ip"), 400);
    }

    @Test
    public void testPollingPackagesEmptyWhenNotManaged() throws Exception {
        m_transactionTemplate.execute(status -> {
            final OnmsIpInterface iface = m_databasePopulator.getIpInterfaceDao().findByNodeIdAndIpAddress(m_nodeId, "192.168.1.2");
            iface.setIsManaged("U");
            m_databasePopulator.getIpInterfaceDao().update(iface);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });

        assertEquals("[]", sendRequest(GET, url(m_nodeId, "192.168.1.2"), 200).trim());
        // Pollerd skips an interface that isn't Managed, so the config isn't read (or rebuilt) at all.
        verifyNoInteractions(m_pollerConfig);
    }

    @Test
    public void testPollingPackagesLeavesOutDeletedServices() throws Exception {
        // As the JSP did: a service marked deleted ('D') is not listed under a package.
        m_transactionTemplate.execute(status -> {
            final OnmsIpInterface iface = m_databasePopulator.getIpInterfaceDao().findByNodeIdAndIpAddress(m_nodeId, "192.168.1.1");
            iface.getMonitoredServiceByServiceType("ICMP").setStatus("D");
            m_databasePopulator.getIpInterfaceDao().update(iface);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });

        final JSONArray packages = new JSONArray(sendRequest(GET, url(m_nodeId, "192.168.1.1"), 200));
        assertEquals(1, packages.length());
        assertEquals("example1", packages.getJSONObject(0).getString("name"));
        assertEquals(List.of(), packages.getJSONObject(0).getJSONArray("services").toList());
    }

    // ---- A real poller configuration, with a stub FilterDao: the path the mock above skips ----

    private static final String V6RANGE_RULE = "IPADDR != '0.0.0.1'";
    private static final String RULE = "IPADDR != '0.0.0.0'";

    private static final String REAL_CONFIG = "<poller-configuration threads=\"10\" serviceUnresponsiveEnabled=\"false\">\n"
            + "  <node-outage status=\"on\" pollAllIfNoCriticalServiceDefined=\"true\"/>\n"
            + realPackage("v6range", V6RANGE_RULE,
                    "<include-range begin=\"fe80:0000:0000:0000:0000:0000:0000:0000\" end=\"fe80:0000:0000:0000:ffff:ffff:ffff:ffff\"/>")
            + realPackage("v6excluded", RULE,
                    "<include-range begin=\"fe80:0000:0000:0000:0000:0000:0000:0000\" end=\"fe80:0000:0000:0000:ffff:ffff:ffff:ffff\"/>"
                    + "<exclude-range begin=\"fe80:0000:0000:0000:aaaa:0000:0000:0000\" end=\"fe80:0000:0000:0000:aaaa:ffff:ffff:ffff\"/>")
            + realPackage("all", RULE, "")
            + realPackage("v4only", RULE, "<specific>192.168.1.1</specific>")
            + "  <monitor service=\"ICMP\" class-name=\"org.opennms.netmgt.poller.monitors.IcmpMonitor\"/>\n"
            + "</poller-configuration>\n";

    private static String realPackage(final String name, final String rule, final String addresses) {
        return "  <package name=\"" + name + "\">\n"
                + "    <filter>" + rule.replace("'", "&apos;") + "</filter>\n"
                + "    " + addresses + "\n"
                + "    <rrd step=\"300\"><rra>RRA:AVERAGE:0.5:1:2016</rra></rrd>\n"
                + "    <service name=\"ICMP\" interval=\"300000\" status=\"on\"/>\n"
                + "    <downtime begin=\"0\" end=\"30000\"/>\n"
                + "  </package>\n";
    }

    /**
     * Replaces the mock with a real config. Every package's filter selects the two addresses, as the
     * database stores them, and the config builds Pollerd's package map from that when it is created.
     */
    private void useRealPollerConfig() {
        m_filterDao = mock(FilterDao.class);
        when(m_filterDao.getActiveIPAddressList(anyString()))
                .thenReturn(List.of(InetAddressUtils.addr("192.168.1.1"), InetAddressUtils.addr(IPV6_STORED)));
        FilterDaoFactory.setInstance(m_filterDao);
        PollerConfigFactory.setInstance(new PollerConfigFactory(-1L,
                new ByteArrayInputStream(REAL_CONFIG.getBytes(StandardCharsets.UTF_8))));
    }

    private static List<Object> namesOf(final String json) {
        final JSONArray packages = new JSONArray(json);
        final List<Object> names = new ArrayList<>();
        for (int i = 0; i < packages.length(); i++) {
            names.add(packages.getJSONObject(i).getString("name"));
            assertEquals(List.of("ICMP"), packages.getJSONObject(i).getJSONArray("services").toList());
        }
        return names;
    }

    @Test
    public void testPollingPackagesRealConfigScopedIpv6() throws Exception {
        useRealPollerConfig();
        assertEquals(List.of("all", "v6range"), namesOf(sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd%255"), 200)));
    }

    @Test
    public void testPollingPackagesRealConfigIpv4() throws Exception {
        useRealPollerConfig();
        assertEquals(List.of("all", "v4only"), namesOf(sendRequest(GET, url(m_nodeId, "192.168.1.1"), 200)));
    }

    // Pollerd's map compares addresses with InetAddress.equals, which ignores the IPv6 scope, so Pollerd
    // polls %6 in the packages its filters chose for %5. The page shows what Pollerd does.
    @Test
    public void testPollingPackagesRealConfigIgnoresScopeAsPollerdDoes() throws Exception {
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_nodeId);
            final OnmsIpInterface iface = new OnmsIpInterface(InetAddressUtils.addr("fe80::aaaa:bbbb:cccc:dddd%6"), node);
            iface.setIsManaged("M");
            new OnmsMonitoredService(iface, m_databasePopulator.getServiceTypeDao().findByName("ICMP"));
            m_databasePopulator.getIpInterfaceDao().save(iface);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
        useRealPollerConfig();
        assertEquals(List.of("all", "v6range"), namesOf(sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd%256"), 200)));
    }

    // The request reads the map Pollerd built: it runs no filter, and neither rebuilds the map nor
    // flushes the filter cache, as the legacy IP interface page did on every view.
    @Test
    public void testPollingPackagesRealConfigRunsNoFilter() throws Exception {
        useRealPollerConfig();
        clearInvocations(m_filterDao);
        sendRequest(GET, url(m_nodeId, "192.168.1.1"), 200);
        verifyNoInteractions(m_filterDao);
    }
}
