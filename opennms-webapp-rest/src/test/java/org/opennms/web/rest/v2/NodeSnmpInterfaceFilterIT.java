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
import static org.junit.Assert.assertNotEquals;

import java.util.ArrayList;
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
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.OnmsSnmpInterface;
import org.opennms.netmgt.model.PrimaryType;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FIQL filters on v2 {@code /nodes/{nodeCriteria}/snmpinterfaces}. Node 1 carries the populator's ifIndex
 * 1 to 4, which have 192.168.1.1 to 192.168.1.3 and {@code fe80::aaaa:bbbb:cccc:dddd%5}. Added here are a second
 * address on ifIndex 1, an address with no SNMP interface, and an ifIndex 5 with no address. Node 2 gets
 * copies of ifIndex 1 and 192.168.1.1, which no filter on node 1 may reach.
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
public class NodeSnmpInterfaceFilterIT extends AbstractSpringJerseyRestTestCase {

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private TransactionTemplate m_transactionTemplate;

    private int m_node1;
    private int m_node2;

    public NodeSnmpInterfaceFilterIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_node1 = m_databasePopulator.getNode1().getId();
        m_node2 = m_databasePopulator.getNode2().getId();
        m_transactionTemplate.execute(status -> {
            final OnmsNode node1 = m_databasePopulator.getNodeDao().get(m_node1);
            addIpInterface(node1, "192.168.1.11", node1.getSnmpInterfaceWithIfIndex(1));
            addIpInterface(node1, "192.168.1.99", null);
            addSnmpInterface(node1, 5).setPoll("P");
            final OnmsNode node2 = m_databasePopulator.getNodeDao().get(m_node2);
            addIpInterface(node2, "192.168.1.1", addSnmpInterface(node2, 1));
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
        setUser("admin", new String[] { "ROLE_ADMIN" });
    }

    private OnmsSnmpInterface addSnmpInterface(final OnmsNode node, final int ifIndex) {
        final OnmsSnmpInterface snmpInterface = new OnmsSnmpInterface(node, ifIndex);
        m_databasePopulator.getSnmpInterfaceDao().save(snmpInterface);
        return snmpInterface;
    }

    private void addIpInterface(final OnmsNode node, final String address, final OnmsSnmpInterface snmpInterface) {
        final OnmsIpInterface iface = new OnmsIpInterface(address, node);
        iface.setIsManaged("M");
        iface.setIsSnmpPrimary(PrimaryType.NOT_ELIGIBLE);
        iface.setSnmpInterface(snmpInterface);
        m_databasePopulator.getIpInterfaceDao().save(iface);
    }

    private String url(final int nodeId) {
        return "/nodes/" + nodeId + "/snmpinterfaces";
    }

    /** The ifIndexes the filter finds on node 1, having checked that /count agrees. */
    private Set<Integer> find(final String fiql) throws Exception {
        final JSONObject result = new JSONObject(sendRequest(GET, url(m_node1), parseParamData("_s=" + fiql), 200));
        final JSONArray interfaces = result.getJSONArray("snmpInterface");
        final Set<Integer> ifIndexes = new TreeSet<>();
        for (int i = 0; i < interfaces.length(); i++) {
            assertEquals(m_node1, interfaces.getJSONObject(i).getInt("nodeId"));
            ifIndexes.add(interfaces.getJSONObject(i).getInt("ifIndex"));
        }
        assertEquals("each interface is listed once", ifIndexes.size(), interfaces.length());
        assertEquals(ifIndexes.size(), result.getInt("totalCount"));
        assertEquals(String.valueOf(ifIndexes.size()), sendRequest(GET, url(m_node1) + "/count", parseParamData("_s=" + fiql), 200));
        return ifIndexes;
    }

    @Test
    public void testIpInterfaceAddress() throws Exception {
        assertEquals(Set.of(1), find("ipInterface.ipAddress==192.168.1.1"));
        // ifIndex 1 has two of these
        assertEquals(Set.of(1, 2, 3), find("ipInterface.ipAddress==192.168.1.*"));
        assertEquals(Set.of(4), find("ipInterface.ipAddress==fe80::aaaa:bbbb:cccc:dddd"));
        sendRequest(GET, url(m_node1), parseParamData("_s=ipInterface.ipAddress==localhost"), 400);
        sendRequest(DELETE, url(m_node1), parseParamData("_s=ipInterface.ipAddress!=localhost"), 400);
        final var unmatchable = parseParamData("_s=ipInterface.ipAddress==localhost");
        assertEquals("Filtering by 'ipInterface.ipAddress' needs an IP address or a valid IPLIKE pattern.",
                sendRequest(GET, url(m_node1) + "/count", unmatchable, 400));
        sendRequest(PUT, url(m_node1), unmatchable, 400);
    }

    @Test
    public void testNotEqualsWithAnUnlinkedIpInterface() throws Exception {
        assertEquals(Set.of(2, 3, 4, 5), find("ipInterface.ipAddress!=192.168.1.1"));
        // This one finds 192.168.1.99, whose SNMP interface is null
        assertEquals(Set.of(4, 5), find("ipInterface.ipAddress!=192.168.1.*"));
    }

    @Test
    public void testAndAppliesToOneIpInterface() throws Exception {
        assertEquals(Set.of(1), find("ipInterface.ipAddress==192.168.1.1;ipInterface.snmpPrimary==P"));
        sendRequest(GET, url(m_node1), parseParamData("_s=ipInterface.ipAddress==192.168.1.11;ipInterface.snmpPrimary==P"), 204);
    }

    @Test
    public void testOrOfIpInterfaceTerms() throws Exception {
        assertEquals(Set.of(1, 2), find("ipInterface.ipAddress==192.168.1.11,ipInterface.snmpPrimary==S"));
        assertEquals(Set.of(1, 5), find("ipInterface.ipAddress==192.168.1.11,ifIndex==5"));
    }

    @Test
    public void testNullValue() throws Exception {
        m_transactionTemplate.execute(status -> {
            m_databasePopulator.getNodeDao().get(m_node1).getIpInterfaceByIpAddress("192.168.1.2").setIpHostName("router");
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
        // ifIndex 5 has no IP interface, so it has none without a host name either
        assertEquals(Set.of(1, 3, 4), find("ipInterface.ipHostName==%00"));
        assertEquals(Set.of(2), find("ipInterface.ipHostName!=%00"));
    }

    @Test
    public void testNotEqualsAndAnotherIpInterfaceTerm() throws Exception {
        // ifIndex 1 has an interface that is not primary, 192.168.1.11, but also has the excluded address
        assertEquals(Set.of(3, 4), find("ipInterface.ipAddress!=192.168.1.1;ipInterface.snmpPrimary==N"));
    }

    @Test
    public void testOrInsideAndAppliesToOneIpInterface() throws Exception {
        // ifIndex 1 has 192.168.1.1, which is primary, and another interface which is not
        assertEquals(Set.of(3), find("(ipInterface.ipAddress==192.168.1.1,ipInterface.ipAddress==192.168.1.3);ipInterface.snmpPrimary==N"));
    }

    @Test
    public void testParentNodeId() throws Exception {
        m_transactionTemplate.execute(status -> {
            m_databasePopulator.getNodeDao().get(m_node1).setParent(m_databasePopulator.getNodeDao().get(m_node2));
            m_databasePopulator.getNodeDao().flush();
            return null;
        });
        for (final String property : List.of("node.parent.id", "node.nodeParentId")) {
            assertEquals(Set.of(1, 2, 3, 4, 5), find(property + "==" + m_node2));
            assertEquals(Set.of(1, 2, 3, 4, 5), find(property + "!=" + m_node1));
            sendRequest(GET, url(m_node1), parseParamData("_s=" + property + "!=" + m_node2), 204);
            assertEquals("0", sendRequest(GET, url(m_node1) + "/count", parseParamData("_s=" + property + "!=" + m_node2), 200));
        }
    }

    @Test
    public void testIpInterfacesId() throws Exception {
        final int id = m_transactionTemplate.execute(status ->
                m_databasePopulator.getNodeDao().get(m_node1).getIpInterfaceByIpAddress("192.168.1.2").getId());
        assertEquals(Set.of(2), find("ipInterfaces.id==" + id));
    }

    @Test
    public void testOwnProperties() throws Exception {
        assertEquals(Set.of(2), find("ifIndex==2"));
        // A wildcard ignores case, as on /snmpinterfaces, and an exact match does not
        assertEquals(Set.of(1), find("ifName==ATM*"));
        sendRequest(GET, url(m_node1), parseParamData("_s=ifName==ATM0"), 204);
        assertEquals(Set.of(2), find("physAddr==C9D2DFC7CB68"));
        // The stored flags, which JSON has as pollFlag and collectFlag. They are not in the properties list.
        assertEquals(Set.of(5), find("poll==P"));
        assertEquals(Set.of(1, 2), find("collect==C"));
        sendRequest(GET, url(m_node1), parseParamData("_s=pollFlag==P"), 500);
        sendRequest(GET, url(m_node1), parseParamData("_s=collectFlag==C"), 500);
    }

    @Test
    public void testJoinedProperties() throws Exception {
        final Set<Integer> all = Set.of(1, 2, 3, 4, 5);
        assertEquals(all, find("node.label==node1"));
        assertEquals(all, find("location.locationName==Default"));
        assertEquals(all, find("assetRecord.building==HQ"));
        assertEquals(all, find("category.name==Routers"));
        sendRequest(GET, url(m_node1), parseParamData("_s=category.name!=Routers"), 204);
    }

    @Test
    public void testSort() throws Exception {
        for (final String property : List.of("ifIndex", "node.label", "assetRecord.building", "location.locationName")) {
            sendRequest(GET, url(m_node1), parseParamData("orderBy=" + property), 200);
        }
        final JSONArray descending = new JSONObject(sendRequest(GET, url(m_node1), parseParamData("orderBy=ifIndex&order=desc"), 200))
                .getJSONArray("snmpInterface");
        final List<Integer> ifIndexes = new ArrayList<>();
        for (int i = 0; i < descending.length(); i++) {
            ifIndexes.add(descending.getJSONObject(i).getInt("ifIndex"));
        }
        assertEquals(List.of(5, 4, 3, 2, 1), ifIndexes);
        // Filtered in subqueries and not joined, so there is nothing to sort by
        sendRequest(GET, url(m_node1), parseParamData("orderBy=ipInterface.ipAddress"), 500);
        sendRequest(GET, url(m_node1), parseParamData("orderBy=category.name"), 500);
    }

    @Test
    public void testBulkRequestsStayWithinTheNode() throws Exception {
        sendRequest(PUT, url(m_node1), parseParamData("_s=ipInterface.ipAddress==192.168.1.1&if-alias=changed"), 204);
        assertEquals(Set.of(1), find("ifAlias==changed"));

        sendRequest(DELETE, url(m_node1), parseParamData("_s=ifIndex==5"), 204);
        assertEquals(Set.of(1, 2, 3, 4), find("ifIndex=ge=0"));

        m_transactionTemplate.execute(status -> {
            final Set<OnmsSnmpInterface> node2 = m_databasePopulator.getNodeDao().get(m_node2).getSnmpInterfaces();
            assertEquals(1, node2.size());
            final OnmsSnmpInterface snmpInterface = node2.iterator().next();
            assertEquals(Integer.valueOf(1), snmpInterface.getIfIndex());
            assertNotEquals("changed", snmpInterface.getIfAlias());
            return null;
        });
    }
}
