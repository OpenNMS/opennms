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
import static org.junit.Assert.assertFalse;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * FIQL filters on v2 {@code /ipinterfaces} by the services of the interface. On node 1, 192.168.1.1 has ICMP
 * and SNMP, 192.168.1.2 has ICMP and HTTP, 192.168.1.3 has ICMP and, added here, 192.168.1.9 has no service.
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
public class IpInterfaceServiceTypeFilterIT extends AbstractSpringJerseyRestTestCase {

    private static final String URL = "/ipinterfaces";
    private static final String ICMP_SNMP = "192.168.1.1";
    private static final String ICMP_HTTP = "192.168.1.2";
    private static final String ICMP = "192.168.1.3";
    private static final String NO_SERVICE = "192.168.1.9";

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private JdbcTemplate m_jdbcTemplate;

    private int m_node1;

    public IpInterfaceServiceTypeFilterIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_node1 = m_databasePopulator.getNode1().getId();
        final OnmsIpInterface iface = new OnmsIpInterface(NO_SERVICE, m_databasePopulator.getNodeDao().get(m_node1));
        iface.setIsManaged("M");
        m_databasePopulator.getIpInterfaceDao().save(iface);
        m_databasePopulator.getIpInterfaceDao().flush();
    }

    /** The IPv4 addresses the filter finds on node 1, having checked that each is listed and counted once. */
    private Set<String> find(final String fiql) throws Exception {
        final String filter = "_s=node.id==" + m_node1 + ";ipAddress==192.168.1.*;(" + fiql + ")";
        final String count = sendRequest(GET, URL + "/count", parseParamData(filter), 200);
        final Set<String> addresses = new TreeSet<>();
        if (!"0".equals(count)) {
            final JSONObject result = new JSONObject(sendRequest(GET, URL, parseParamData(filter + "&limit=0&orderBy=node.label"), 200));
            final JSONArray interfaces = result.getJSONArray("ipInterface");
            for (int i = 0; i < interfaces.length(); i++) {
                addresses.add(interfaces.getJSONObject(i).getString("ipAddress"));
            }
            assertEquals("each interface is listed once", addresses.size(), interfaces.length());
            assertEquals(addresses.size(), result.getInt("totalCount"));
        }
        assertEquals(String.valueOf(addresses.size()), count);
        return addresses;
    }

    private int serviceId(final String name) {
        return m_jdbcTemplate.queryForObject("SELECT serviceid FROM service WHERE servicename = ?", Integer.class, name);
    }

    private void setStatus(final String address, final String service, final String status) {
        assertEquals(1, m_jdbcTemplate.update("UPDATE ifservices SET status = ? WHERE serviceid = ? AND ipinterfaceid ="
                + " (SELECT id FROM ipinterface WHERE nodeid = ? AND ipaddr = ?)", status, serviceId(service), m_node1, address));
    }

    @Test
    public void testName() throws Exception {
        assertEquals(Set.of(ICMP_SNMP, ICMP_HTTP, ICMP), find("serviceType.name==ICMP"));
        // Not the other interfaces of the node
        assertEquals(Set.of(ICMP_SNMP), find("serviceType.name==SNMP"));
        assertEquals(Set.of(), find("serviceType.name==snmp"));
    }

    // Also when it has another service, and an interface with no service is included.
    @Test
    public void testNotNameExcludesAnInterfaceThatHasTheService() throws Exception {
        assertEquals(Set.of(ICMP_HTTP, ICMP, NO_SERVICE), find("serviceType.name!=SNMP"));
        assertEquals(Set.of(NO_SERVICE), find("serviceType.name!=ICMP"));
    }

    @Test
    public void testNameWildcardIgnoresCase() throws Exception {
        assertEquals(Set.of(ICMP_SNMP, ICMP_HTTP, ICMP), find("serviceType.name==*mp"));
        assertEquals(Set.of(ICMP_HTTP), find("serviceType.name==ht*"));
        assertEquals(Set.of(ICMP_SNMP, ICMP, NO_SERVICE), find("serviceType.name!=ht*"));
    }

    @Test
    public void testId() throws Exception {
        assertEquals(Set.of(ICMP_SNMP), find("serviceType.id==" + serviceId("SNMP")));
        assertEquals(Set.of(ICMP_HTTP, ICMP, NO_SERVICE), find("serviceType.id!=" + serviceId("SNMP")));
        sendRequest(GET, URL, parseParamData("_s=serviceType.id==abc"), 400);
    }

    // Each term is about any service of the interface.
    @Test
    public void testCombinedTerms() throws Exception {
        assertEquals(Set.of(ICMP_SNMP), find("serviceType.name==ICMP;serviceType.name==SNMP"));
        assertEquals(Set.of(ICMP), find("serviceType.name==ICMP;serviceType.name!=SNMP;serviceType.name!=HTTP"));
        assertEquals(Set.of(ICMP_SNMP, ICMP_HTTP), find("serviceType.name==SNMP,serviceType.name==HTTP"));
    }

    @Test
    public void testDeletedServiceIsIgnored() throws Exception {
        setStatus(ICMP_SNMP, "SNMP", "D");

        assertEquals(Set.of(), find("serviceType.name==SNMP"));
        assertEquals(Set.of(ICMP_SNMP, ICMP_HTTP, ICMP, NO_SERVICE), find("serviceType.name!=SNMP"));
        assertEquals(Set.of(), find("serviceType.id==" + serviceId("SNMP")));
    }

    // As for a service that was added through the REST API without a status.
    @Test
    public void testServiceWithoutStatusIsFound() throws Exception {
        setStatus(ICMP_SNMP, "SNMP", null);

        assertEquals(Set.of(ICMP_SNMP), find("serviceType.name==SNMP"));
        assertEquals(Set.of(ICMP_HTTP, ICMP, NO_SERVICE), find("serviceType.name!=SNMP"));
    }

    @Test
    public void testPropertiesAreListedAsNotSortable() throws Exception {
        final JSONArray listed = new JSONObject(sendRequest(GET, URL + "/properties", parseParamData("limit=0"), 200)).getJSONArray("searchProperty");
        final Set<String> found = new TreeSet<>();
        for (int i = 0; i < listed.length(); i++) {
            final JSONObject property = listed.getJSONObject(i);
            if (property.getString("id").startsWith("serviceType.")) {
                found.add(property.getString("id"));
                assertFalse(property.getString("id"), property.getBoolean("orderBy"));
            }
        }
        assertEquals(Set.of("serviceType.id", "serviceType.name"), found);

        final JSONArray values = new JSONObject(sendRequest(GET, URL + "/properties/serviceType.name", 200)).getJSONArray("value");
        assertEquals(true, values.toList().containsAll(List.of("ICMP", "SNMP", "HTTP")));
    }
}
