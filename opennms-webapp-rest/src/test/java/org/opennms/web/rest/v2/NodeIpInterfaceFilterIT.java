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
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.PrimaryType;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FIQL filters on v2 {@code /nodes/{nodeCriteria}/ipinterfaces}. Node 1 carries the populator's
 * 192.168.1.1 to 192.168.1.3 and {@code fe80::aaaa:bbbb:cccc:dddd%5} and, added here, the same link-local
 * address on scope 6. Node 2 gets a copy of 192.168.1.1, which no filter on node 1 may reach.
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
public class NodeIpInterfaceFilterIT extends AbstractSpringJerseyRestTestCase {

    private static final String SCOPE5 = "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5";
    private static final String SCOPE6 = "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6";
    private static final Set<String> IPV4 = Set.of("192.168.1.1", "192.168.1.2", "192.168.1.3");
    private static final Set<String> ALL = Set.of("192.168.1.1", "192.168.1.2", "192.168.1.3", SCOPE5, SCOPE6);

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private TransactionTemplate m_transactionTemplate;

    private int m_node1;
    private int m_node2;

    public NodeIpInterfaceFilterIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_node1 = m_databasePopulator.getNode1().getId();
        m_node2 = m_databasePopulator.getNode2().getId();
        addInterface(m_node1, SCOPE6);
        addInterface(m_node2, "192.168.1.1");
        setUser("admin", new String[] { "ROLE_ADMIN" });
    }

    private void addInterface(final int nodeId, final String address) {
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(nodeId);
            final OnmsIpInterface iface = new OnmsIpInterface(address, node);
            iface.setIsManaged("M");
            iface.setIsSnmpPrimary(PrimaryType.NOT_ELIGIBLE);
            m_databasePopulator.getIpInterfaceDao().save(iface);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
    }

    private String url(final int nodeId) {
        return "/nodes/" + nodeId + "/ipinterfaces";
    }

    /** The addresses the filter finds on node 1, having checked that /count agrees. */
    private Set<String> find(final String fiql) throws Exception {
        final JSONObject result = new JSONObject(sendRequest(GET, url(m_node1), parseParamData("_s=" + fiql), 200));
        final JSONArray interfaces = result.getJSONArray("ipInterface");
        final Set<String> addresses = new TreeSet<>();
        for (int i = 0; i < interfaces.length(); i++) {
            assertEquals(m_node1, interfaces.getJSONObject(i).getInt("nodeId"));
            addresses.add(InetAddressUtils.normalize(interfaces.getJSONObject(i).getString("ipAddress")));
        }
        assertEquals("each interface is listed once", addresses.size(), interfaces.length());
        assertEquals(addresses.size(), result.getInt("totalCount"));
        assertEquals(String.valueOf(addresses.size()), sendRequest(GET, url(m_node1) + "/count", parseParamData("_s=" + fiql), 200));
        return addresses;
    }

    private Set<String> addressesOf(final int nodeId) {
        return m_transactionTemplate.execute(status -> {
            final Set<String> addresses = new TreeSet<>();
            m_databasePopulator.getNodeDao().get(nodeId).getIpInterfaces()
                    .forEach(i -> addresses.add(InetAddressUtils.str(i.getIpAddress())));
            return addresses;
        });
    }

    @Test
    public void testLiteralAddress() throws Exception {
        assertEquals(Set.of("192.168.1.1"), find("ipAddress==192.168.1.1"));
        assertEquals(Set.of("192.168.1.2", "192.168.1.3", SCOPE5, SCOPE6), find("ipAddress!=192.168.1.1"));
        // On node 2 only
        sendRequest(GET, url(m_node1), parseParamData("_s=ipAddress==192.168.2.1"), 204);
    }

    @Test
    public void testScopeNarrows() throws Exception {
        assertEquals(Set.of(SCOPE5, SCOPE6), find("ipAddress==fe80::aaaa:bbbb:cccc:dddd"));
        assertEquals(Set.of(SCOPE6), find("ipAddress==fe80::aaaa:bbbb:cccc:dddd%25256"));
    }

    @Test
    public void testPattern() throws Exception {
        assertEquals(IPV4, find("ipAddress==192.168.*.*"));
        assertEquals(Set.of("192.168.1.2", "192.168.1.3"), find("ipAddress==192.168.1.2-3"));
    }

    @Test
    public void testImpossibleAddressIsRefused() throws Exception {
        for (final String term : new String[] { "ipAddress==localhost", "ipAddress!=localhost", "ipAddress==10.0.0.300", "netMask!=10.0.*" }) {
            sendRequest(GET, url(m_node1), parseParamData("_s=" + term), 400);
            sendRequest(DELETE, url(m_node1), parseParamData("_s=" + term), 400);
        }
        assertEquals(ALL, addressesOf(m_node1));
    }

    @Test
    public void testJoinedProperties() throws Exception {
        final OnmsNode node1 = m_databasePopulator.getNode1();
        assertEquals(ALL, find("node.label==" + node1.getLabel()));
        assertEquals(ALL, find("location.locationName==Default"));
        assertEquals(ALL, find("category.name==Routers"));
        assertEquals(ALL, find("category.name!=NoSuchCategory"));
        sendRequest(GET, url(m_node1), parseParamData("_s=category.name!=Routers"), 204);
        sendRequest(GET, url(m_node1), parseParamData("_s=assetRecord.building==NoSuchBuilding"), 204);
        assertEquals(Set.of("192.168.1.1"), find("snmpInterface.ifIndex==1"));
        // A wildcard ignores case, and an exact match does not
        assertEquals(Set.of("192.168.1.1"), find("snmpInterface.ifName==ATM*"));
        findsNothing("snmpInterface.ifName==ATM0");
        assertEquals(Set.of("192.168.1.1"), find("serviceType.name==SNMP"));
    }

    @Test
    public void testAssetProperty() throws Exception {
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_node1);
            node.getAssetRecord().setBuilding("B1");
            m_databasePopulator.getNodeDao().saveOrUpdate(node);
            m_databasePopulator.getNodeDao().flush();
            return null;
        });
        assertEquals(ALL, find("assetRecord.building==B1"));
    }

    @Test
    public void testAssociationIds() throws Exception {
        final int onlyServiceOf3 = m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_node1);
            node.setParent(m_databasePopulator.getNodeDao().get(m_node2));
            m_databasePopulator.getNodeDao().flush();
            return node.getIpInterfaceByIpAddress("192.168.1.3").getMonitoredServices().iterator().next().getId();
        });
        for (final String property : new String[] { "node.parent.id", "node.nodeParentId" }) {
            assertEquals(ALL, find(property + "==" + m_node2));
            assertEquals(ALL, find(property + "!=" + m_node1));
            findsNothing(property + "==" + m_node1);
            findsNothing(property + "!=" + m_node2);
        }
        // The scope 6 address, added here, has no SNMP interface and no service
        assertEquals(Set.of("192.168.1.1", "192.168.1.2", "192.168.1.3", SCOPE5), find("snmpInterface.node.id==" + m_node1));
        assertEquals(Set.of(SCOPE6), find("snmpInterface.node.id!=" + m_node1));
        assertEquals(Set.of("192.168.1.3"), find("monitoredServices.id==" + onlyServiceOf3));
        assertEquals(Set.of("192.168.1.1", "192.168.1.2", SCOPE5, SCOPE6), find("monitoredServices.id!=" + onlyServiceOf3));
    }

    private void findsNothing(final String fiql) throws Exception {
        sendRequest(GET, url(m_node1), parseParamData("_s=" + fiql), 204);
        assertEquals("0", sendRequest(GET, url(m_node1) + "/count", parseParamData("_s=" + fiql), 200));
    }

    @Test
    public void testBulkUpdateAndDeleteStayWithinTheNodeAndTheFilter() throws Exception {
        final Set<String> node2 = addressesOf(m_node2);

        sendRequest(PUT, url(m_node1), parseParamData("_s=ipAddress==192.168.1.1&is_managed=U"), 204);
        assertEquals(Set.of("192.168.1.1"), find("isManaged==U"));

        sendRequest(DELETE, url(m_node1), parseParamData("_s=ipAddress==192.168.1.1"), 204);
        assertEquals(Set.of("192.168.1.2", "192.168.1.3", SCOPE5, SCOPE6), addressesOf(m_node1));

        // No scope means every scope, on this node
        sendRequest(DELETE, url(m_node1), parseParamData("_s=ipAddress==fe80::aaaa:bbbb:cccc:dddd"), 204);
        assertEquals(Set.of("192.168.1.2", "192.168.1.3"), addressesOf(m_node1));

        sendRequest(DELETE, url(m_node1), parseParamData("_s=ipAddress==192.168.2.1"), 404);
        assertEquals(node2, addressesOf(m_node2));
    }
}
