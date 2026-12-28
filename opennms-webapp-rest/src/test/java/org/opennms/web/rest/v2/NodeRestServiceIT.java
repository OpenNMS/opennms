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
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Date;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import javax.ws.rs.core.MediaType;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.dao.api.PathOutageDao;
import org.opennms.netmgt.model.NetworkBuilder;
import org.opennms.netmgt.model.OnmsAlarm;
import org.opennms.netmgt.model.OnmsEvent;
import org.opennms.netmgt.model.OnmsGeolocation;
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.OnmsPathOutage;
import org.opennms.netmgt.model.OnmsNode.NodeType;
import org.opennms.netmgt.model.OnmsNotification;
import org.opennms.netmgt.model.OnmsOutage;
import org.opennms.netmgt.model.OnmsSeverity;
import org.opennms.netmgt.model.OnmsUserNotification;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;

/**
 * TODO
 * 1. Need to figure it out how to create a Mock for EventProxy to validate events sent by RESTful service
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
public class NodeRestServiceIT extends AbstractSpringJerseyRestTestCase {
    private static final Logger LOG = LoggerFactory.getLogger(NodeRestServiceIT.class);

    @Autowired
    private NodeDao m_nodeDao;

    @Autowired
    private PathOutageDao m_pathOutageDao;

    @Autowired
    private TransactionTemplate m_transactionTemplate;

    public NodeRestServiceIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }
    @Autowired
    private DatabasePopulator m_databasePopulator;
    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
    }

    @Test
    @JUnitTemporaryDatabase
    public void testFiqlSearch() throws Exception {
        // Add 5 nodes
        for (int i = 0; i < 5; i++) {
            createNode(201);
        }

        String url = "/nodes";

        LOG.warn(sendRequest(GET, url, parseParamData("limit=2&offset=2&_s=node.label==*Test*"), 200));
        LOG.warn(sendRequest(GET, url, parseParamData("_s=node.label==*1"), 200));
        LOG.warn(sendRequest(GET, url, parseParamData("_s=node.label==*2"), 200));
        LOG.warn(sendRequest(GET, url, parseParamData("_s=assetRecord.id==2"), 200));
        LOG.warn(sendRequest(GET, url, parseParamData("_s=node.label==*2;assetRecord.id==2"), 200));
        LOG.warn(sendRequest(GET, url, parseParamData("_s=(node.label==*2;assetRecord.id==2),(node.label==*1)"), 200));
        LOG.warn(sendRequest(GET, url, parseParamData("_s=ipInterface.ipAddress==10.10.10.10"), 204));
        LOG.warn(sendRequest(GET, url, parseParamData("_s=ipInterface.snmpPrimary==P"), 204));
        LOG.warn(sendRequest(GET, url + "/1/ipinterfaces", Collections.emptyMap(), 204));
        LOG.warn(sendRequest(GET, url + "/1/ipinterfaces", parseParamData("_s=snmpPrimary==P"), 204));

        // Use "Hello, Handsome" as a value to test CXF 'search.decode.values' property which will
        // URL-decode FIQL search values
        LOG.warn(sendRequest(GET, url, parseParamData("_s=node.label==Hello%252C+Handsome"), 204));

        // Put all of the FIQL reserved characters into a string which should equal:
        // !$'()+,;=
        LOG.warn(sendRequest(GET, url, parseParamData("_s=node.label==%2521%2524%2527%2528%2529%252B%252C%253B%253D"), 204));
    }

    /**
     * A filter or sort on a credential would let a caller find its value one character at a time.
     */
    @Test
    @JUnitTemporaryDatabase
    public void testFiqlSearchRejectsAssetCredentials() throws Exception {
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.password==a*"), 400);
        sendRequest(GET, "/nodes/count", parseParamData("_s=assetRecord.password==a*"), 400);
        sendRequest(GET, "/nodes", parseParamData("_s=node.label==*;assetRecord.enable==a*"), 400);
        sendRequest(GET, "/nodes", parseParamData("_s=(node.label==x),(assetRecord.snmpcommunity==a*)"), 400);
        sendRequest(GET, "/nodes", parseParamData("orderBy=assetRecord.password"), 400);

        // Other asset fields can still be used. No node matches, so the status is 204.
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.id==1"), 204);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testAllEndPoints() throws Exception {
        String node = "<node type=\"A\" label=\"TestMachine1\" foreignSource=\"JUnit\" foreignId=\"TestMachine1\">" +
                "<location>Default</location>" +
                "<labelSource>H</labelSource>" +
                "<sysContact>The Owner</sysContact>" +
                "<sysDescription>" +
                "Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0: Mon Jun  9 19:30:53 PDT 2008; root:xnu-1228.5.20~1/RELEASE_I386 i386" +
                "</sysDescription>" +
                "<sysLocation>DevJam</sysLocation>" +
                "<sysName>TestMachine1</sysName>" +
                "<sysObjectId>.1.3.6.1.4.1.8072.3.2.255</sysObjectId>" +
                "</node>";
        sendPost("/nodes", node, 201);
        LOG.warn(sendRequest(GET, "/nodes", 200));
        LOG.warn(sendRequest(GET, "/nodes/1", 200)); // By ID
        LOG.warn(sendRequest(GET, "/nodes/JUnit:TestMachine1", 200)); // By foreignSource/foreignId combination

        String ipInterface = "<ipInterface snmpPrimary=\"P\">" +
                "<ipAddress>10.10.10.10</ipAddress>" +
                "<hostName>TestMachine</hostName>" +
                "</ipInterface>";
        sendPost("/nodes/1/ipinterfaces", ipInterface, 201);
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces", 200));
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10", 200)); // By IP Address

        String service = "<service status=\"A\">" +
                "<serviceType>" +
                "<name>ICMP</name>" +
                "</serviceType>" +
                "</service>";
        sendPost("/nodes/1/ipinterfaces/10.10.10.10/services", service, 201);
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10/services", 200));
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10/services/ICMP", 200)); // By Name

        String snmpInterface = "<snmpInterface ifIndex=\"6\">" +
                "<ifAdminStatus>1</ifAdminStatus>" +
                "<ifDescr>en1</ifDescr>" +
                "<ifName>en1</ifName>" +
                "<ifOperStatus>1</ifOperStatus>" +
                "<ifSpeed>10000000</ifSpeed>" +
                "<ifType>6</ifType>" +
                "<physAddr>001e5271136d</physAddr>" +
                "</snmpInterface>";
        sendPost("/nodes/1/snmpinterfaces", snmpInterface, 201);
        LOG.warn(sendRequest(GET, "/nodes/1/snmpinterfaces", 200));
        LOG.warn(sendRequest(GET, "/nodes/1/snmpinterfaces/6", 200)); // By ifIndex

        LOG.warn(sendRequest(GET, "/nodes/1/hardwareInventory", 404));
        byte[] encoded = Files.readAllBytes(Paths.get("src/test/resources/hardware-inventory.xml"));
        String entity = new String(encoded, StandardCharsets.UTF_8);
        sendPost("/nodes/1/hardwareInventory", entity, 204, null);
        String xml = sendRequest(GET, "/nodes/1/hardwareInventory", 200);
        assertTrue(xml, xml.contains("Cisco 7206VXR, 6-slot chassis"));

        String category = "<category name=\"Production\"/>";
        sendPost("/nodes/1/categories", category, 201);
        LOG.warn(sendRequest(GET, "/nodes/1/categories", 200));

        // UPDATE

        LOG.warn(sendRequest(PUT, "/nodes/1", parseParamData("sysLocation=USA"), 204));
        LOG.warn(sendRequest(PUT, "/nodes/1/ipinterfaces/10.10.10.10/services/ICMP", parseParamData("status=F"), 204));

        // DELETE

        LOG.warn(sendRequest(DELETE, "/nodes/1/snmpinterfaces/6", 204));
        LOG.warn(sendRequest(GET, "/nodes/1/snmpinterfaces/6", 404));
        LOG.warn(sendRequest(DELETE, "/nodes/1/ipinterfaces/10.10.10.10/services/ICMP", 204));
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10/services/ICMP", 404));
        LOG.warn(sendRequest(DELETE, "/nodes/1/ipinterfaces/10.10.10.10", 204));
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10", 404));
        LOG.warn(sendRequest(DELETE, "/nodes/1", 204));
        LOG.warn(sendRequest(GET, "/nodes/1", 404));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testAllEndPointsWithJSON() throws Exception {
        JSONObject node = new JSONObject();
        node.put("type", "A");
        node.put("label", "TestMachine1");
        node.put("foreignSource", "JUnit");
        node.put("foreignId", "TestMachine1");
        node.put("location", "Default");
        node.put("labelSource", "H");
        node.put("sysContact", "The Owner");
        node.put("sysDescription", "Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0: Mon Jun  9 19:30:53 PDT 2008; root:xnu-1228.5.20~1/RELEASE_I386 i386");
        node.put("sysLocation", "Earth");
        node.put("sysName", "TestMachine1");
        node.put("sysObjectId", ".1.3.6.1.4.1.8072.3.2.255");

        sendData(POST, MediaType.APPLICATION_JSON, "/nodes", node.toString(), 201);
        LOG.warn(sendRequest(GET, "/nodes", 200));
        LOG.warn(sendRequest(GET, "/nodes/1", 200)); // By ID
        LOG.warn(sendRequest(GET, "/nodes/JUnit:TestMachine1", 200)); // By foreignSource/foreignId combination

        JSONObject ipInterface = new JSONObject();
        ipInterface.put("snmpPrimary", "P");
        ipInterface.put("ipAddress", "10.10.10.10");
        ipInterface.put("hostName", "TestMachine");

        sendData(POST, MediaType.APPLICATION_JSON, "/nodes/1/ipinterfaces", ipInterface.toString(), 201);
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces", 200));
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10", 200)); // By IP Address

        JSONObject serviceType = new JSONObject();
        serviceType.put("name", "ICMP");
        JSONObject service = new JSONObject();
        service.put("status", "A");
        service.put("serviceType", serviceType);
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes/1/ipinterfaces/10.10.10.10/services", service.toString(), 201);
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10/services", 200));
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10/services/ICMP", 200)); // By Name

        JSONObject snmpInterface = new JSONObject();
        snmpInterface.put("ifIndex", 6);
        snmpInterface.put("ifAdminStatus", 1);
        snmpInterface.put("ifOperStatus", 1);
        snmpInterface.put("ifDescr", "en1");
        snmpInterface.put("ifName", "en1");
        snmpInterface.put("ifSpeed", 10000000);
        snmpInterface.put("ifType", 6);
        snmpInterface.put("physAddr", "001e5271136d");

        sendData(POST, MediaType.APPLICATION_JSON, "/nodes/1/snmpinterfaces", snmpInterface.toString(), 201);
        LOG.warn(sendRequest(GET, "/nodes/1/snmpinterfaces", 200));
        LOG.warn(sendRequest(GET, "/nodes/1/snmpinterfaces/6", 200)); // By ifIndex

        JSONObject category = new JSONObject();
        category.put("name", "Production");
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes/1/categories", category.toString(), 201);
        LOG.warn(sendRequest(GET, "/nodes/1/categories", 200));
    }

    /**
     * The v2 node update must ignore provisioning-ownership fields, however the request spells
     * them and whether or not they are reached through a nested path.
     */
    @Test
    @JUnitTemporaryDatabase
    public void updateNodeCannotReassignProtectedFields() throws Exception {
        final JSONObject node = new JSONObject();
        node.put("type", "A");
        node.put("label", "TestMachine1");
        node.put("foreignSource", "JUnit");
        node.put("foreignId", "TestMachine1");
        node.put("location", "Default");
        node.put("labelSource", "H");
        node.put("sysName", "TestMachine1");
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes", node.toString(), 201);

        // Separator keys are what reach a camelCase property (foreign_source -> foreignSource).
        sendPut("/nodes/1", "sys_contact=LegitContact&foreign_source=AttackerReq&foreign_id=999&Type=D"
                + "&asset_record.node.foreign_source=NestedReq", 204);

        final OnmsNode updated = m_nodeDao.get(1);
        assertEquals("foreignSource must not be reassignable", "JUnit", updated.getForeignSource());
        assertEquals("foreignId must not be reassignable", "TestMachine1", updated.getForeignId());
        assertEquals("type must not be reassignable", NodeType.ACTIVE, updated.getType());
        assertEquals("legitimate fields still update", "LegitContact", updated.getSysContact());
    }

    /**
     * The child endpoints bind to entities that hold a back-reference to their node, so none of
     * them may be used as a route to the node's protected properties.
     */
    @Test
    @JUnitTemporaryDatabase
    public void subResourceUpdatesCannotReachNodeForeignSource() throws Exception {
        final JSONObject node = new JSONObject();
        node.put("type", "A");
        node.put("label", "TestMachine1");
        node.put("foreignSource", "JUnit");
        node.put("foreignId", "TestMachine1");
        node.put("location", "Default");
        node.put("labelSource", "H");
        node.put("sysName", "TestMachine1");
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes", node.toString(), 201);

        final JSONObject ipInterface = new JSONObject();
        ipInterface.put("snmpPrimary", "P");
        ipInterface.put("ipAddress", "10.10.10.10");
        ipInterface.put("hostName", "TestMachine");
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes/1/ipinterfaces", ipInterface.toString(), 201);

        final JSONObject service = new JSONObject();
        service.put("status", "A");
        final JSONObject serviceType = new JSONObject();
        serviceType.put("name", "ICMP");
        service.put("serviceType", serviceType);
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes/1/ipinterfaces/10.10.10.10/services", service.toString(), 201);

        final JSONObject snmpInterface = new JSONObject();
        snmpInterface.put("ifIndex", 6);
        snmpInterface.put("ifDescr", "en1");
        snmpInterface.put("ifName", "en1");
        snmpInterface.put("ifType", 6);
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes/1/snmpinterfaces", snmpInterface.toString(), 201);

        final String attack = "node.foreign_source=AttackerReq&node.foreign_id=666";
        sendPut("/nodes/1/ipinterfaces/10.10.10.10", attack, 204);
        sendPut("/nodes/1/snmpinterfaces/6", attack, 204);
        // this one reports 304 Not Modified because the service status did not change
        sendPut("/nodes/1/ipinterfaces/10.10.10.10/services/ICMP", attack, 304);

        final OnmsNode updated = m_nodeDao.get(1);
        assertEquals("foreignSource must not be reachable from a child endpoint", "JUnit", updated.getForeignSource());
        assertEquals("foreignId must not be reachable from a child endpoint", "TestMachine1", updated.getForeignId());
    }

    @Test
    @JUnitTemporaryDatabase
    public void testSnmpInterfaceStringSearchIsCaseInsensitive() throws Exception {
        // DatabasePopulator seeds node1 with physAddr="34E45604BB69" and ifAlias="Initial ifAlias value".
        // Both must be findable via lowercase wildcard FIQL (ilike, not like).
        m_databasePopulator.populateDatabase();

        // MAC stored uppercase, search lowercase — without ilike this returns 204 (no match)
        sendRequest(GET, "/nodes", parseParamData("_s=snmpInterface.physAddr==*34e456*"), 200);

        // Exact-case MAC search still works
        sendRequest(GET, "/nodes", parseParamData("_s=snmpInterface.physAddr==*34E456*"), 200);

        // ifAlias stored mixed-case, search all-lowercase
        sendRequest(GET, "/nodes", parseParamData("_s=snmpInterface.ifAlias==*ifalias*"), 200);

        // Negative: unknown MAC returns no results
        sendRequest(GET, "/nodes", parseParamData("_s=snmpInterface.physAddr==*000000000000*"), 204);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testAssetStringSearchIsCaseInsensitive() throws Exception {
        m_databasePopulator.populateDatabase();
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_nodeDao.get(m_databasePopulator.getNode1().getId());
            node.getAssetRecord().setVendor("Dell Inc.");
            final OnmsGeolocation geolocation = new OnmsGeolocation();
            geolocation.setCity("Raleigh");
            node.getAssetRecord().setGeolocation(geolocation);
            m_nodeDao.saveOrUpdate(node);
            m_nodeDao.flush();
            return null;
        });

        // wildcard matches ignore letter case, including the geolocation columns
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.vendor==*dell*"), 200);
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.geolocation.city==*LEIGH"), 200);
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.vendor!=*dell*;node.label==node1"), 204);

        // a value without a wildcard is still an exact match
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.vendor==Dell+Inc."), 200);
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.vendor==dell+inc."), 204);
        sendRequest(GET, "/nodes", parseParamData("_s=assetRecord.vendor==*cisco*"), 204);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testIplikeSearch() throws Exception {
        // Create a node with a known IP address via the REST API
        String node = "<node type=\"A\" label=\"IplikeTestNode\" foreignSource=\"JUnit\" foreignId=\"IplikeTestNode\">" +
                "<location>Default</location>" +
                "<labelSource>H</labelSource>" +
                "</node>";
        sendPost("/nodes", node, 201);

        String ipInterface = "<ipInterface snmpPrimary=\"P\">" +
                "<ipAddress>192.168.1.100</ipAddress>" +
                "<hostName>iplike-host</hostName>" +
                "</ipInterface>";
        sendPost("/nodes/1/ipinterfaces", ipInterface, 201);

        String url = "/nodes";

        // Exact IP match via iplike
        sendRequest(GET, url, parseParamData("_s=iplike==192.168.1.100"), 200);

        // Wildcard subnet match (* in URL becomes % by FIQL; the behavior reverses it)
        sendRequest(GET, url, parseParamData("_s=iplike==192.168.1.*"), 200);

        // Wrong subnet — no match, expect 204 No Content
        sendRequest(GET, url, parseParamData("_s=iplike==10.0.0.*"), 204);

        // NOT_EQUALS: the node is NOT in the 10.x range, so it appears in results
        sendRequest(GET, url, parseParamData("_s=iplike!=10.0.0.*"), 200);

        // --- IPv6 iplike coverage ---
        // Add a second node with an IPv6 address
        String node2 = "<node type=\"A\" label=\"IplikeTestNodeV6\" foreignSource=\"JUnit\" foreignId=\"IplikeTestNodeV6\">" +
                "<location>Default</location>" +
                "<labelSource>H</labelSource>" +
                "</node>";
        sendPost("/nodes", node2, 201);

        String ipv6Interface = "<ipInterface snmpPrimary=\"P\">" +
                "<ipAddress>2001:db8::1</ipAddress>" +
                "<hostName>iplike-v6-host</hostName>" +
                "</ipInterface>";
        // The second node gets id=2 in a fresh @JUnitTemporaryDatabase
        sendPost("/nodes/2/ipinterfaces", ipv6Interface, 201);

        // IPv6 wildcard pattern matches the 2001:db8:: range
        sendRequest(GET, url, parseParamData("_s=iplike==2001:db8:*:*:*:*:*:*"), 200);

        // Wrong IPv6 prefix — no match
        sendRequest(GET, url, parseParamData("_s=iplike==fe80:*:*:*:*:*:*:*"), 204);
    }

    /** ipInterface.ipAddress on nodes: a literal with a scope matches only that scope, one without matches every scope. */
    @Test
    @JUnitTemporaryDatabase
    public void testNodesFilteredByIpv6InterfaceAddress() throws Exception {
        final String[] addresses = { "fe80::1%5", "fe80::1%6", "2001:db8::1" };
        for (int i = 0; i < addresses.length; i++) {
            sendPost("/nodes", "<node type=\"A\" label=\"ScopedNode" + i + "\" foreignSource=\"JUnit\" foreignId=\"ScopedNode" + i + "\">" +
                    "<location>Default</location><labelSource>H</labelSource></node>", 201);
            sendPost("/nodes/" + (i + 1) + "/ipinterfaces", "<ipInterface snmpPrimary=\"P\"><ipAddress>" + addresses[i] + "</ipAddress></ipInterface>", 201);
        }

        assertEquals(Set.of("ScopedNode0"), nodeLabels("_s=ipInterface.ipAddress==fe80::1%25255"));
        assertEquals(Set.of("ScopedNode0", "ScopedNode1"), nodeLabels("_s=ipInterface.ipAddress==fe80::1"));
        assertEquals(Set.of("ScopedNode2"), nodeLabels("_s=ipInterface.ipAddress==2001:db8::1"));
        assertEquals(Set.of("ScopedNode1", "ScopedNode2"), nodeLabels("_s=ipInterface.ipAddress!=fe80::1%25255"));
        assertEquals(Set.of("ScopedNode2"), nodeLabels("_s=ipInterface.ipAddress!=fe80::1"));
    }

    /**
     * Patterns on ipInterface.ipAddress, and the scopes of the iplike filter. A node is listed and counted
     * once, however many of its interfaces match, and a host name is never resolved.
     */
    @Test
    @JUnitTemporaryDatabase
    public void testNodesFilteredByInterfaceAddressPattern() throws Exception {
        final String[][] addresses = { { "fe80::1%5", "fe80::1%6", "10.0.0.1", "10.0.0.2" }, { "10.0.1.1", "127.0.0.1" } };
        for (int i = 0; i < addresses.length; i++) {
            sendPost("/nodes", "<node type=\"A\" label=\"PatternNode" + i + "\" foreignSource=\"JUnit\" foreignId=\"PatternNode" + i + "\">" +
                    "<location>Default</location><labelSource>H</labelSource></node>", 201);
            for (final String address : addresses[i]) {
                sendPost("/nodes/" + (i + 1) + "/ipinterfaces", "<ipInterface snmpPrimary=\"N\"><ipAddress>" + address + "</ipAddress></ipInterface>", 201);
            }
        }

        for (final String property : new String[] { "ipInterface.ipAddress", "iplike" }) {
            assertEquals(Set.of("PatternNode0"), nodeLabels("_s=" + property + "==10.0.0.*"));
            assertEquals(Set.of("PatternNode0"), nodeLabels("_s=" + property + "==10.0.0.1-2"));
            assertEquals(Set.of("PatternNode0", "PatternNode1"), nodeLabels("_s=" + property + "==10.0.*.*"));
            assertEquals(Set.of("PatternNode1"), nodeLabels("_s=" + property + "!=10.0.0.*"));
            assertEquals(Set.of("PatternNode0"), nodeLabels("_s=" + property + "==fe80::1"));
            assertEquals(Set.of("PatternNode0"), nodeLabels("_s=" + property + "==fe80::1%25256"));
            assertEquals(Set.of("PatternNode0"), nodeLabels("_s=" + property + "==fe80:*:*:*:*:*:*:1%25256"));
            sendRequest(GET, "/nodes", parseParamData("_s=" + property + "==fe80:*:*:*:*:*:*:1%25257"), 204);
            sendRequest(GET, "/nodes", parseParamData("_s=" + property + "==localhost"), 400);
        }
    }

    /** Terms on ipInterface properties joined with AND apply to one interface, and the node is listed once. */
    @Test
    @JUnitTemporaryDatabase
    public void testInterfaceTermsApplyToTheSameInterface() throws Exception {
        createNodeWithInterfaces(1, "2001:db8::1", "hosta", "2001:db8::2", "hostb", "10.0.0.1", "hostc");
        createNodeWithInterfaces(2, "10.0.0.2", "hosta");

        for (final String address : new String[] { "2001:db8::1", "2001:db8:0:0:0:0:0:0-1" }) {
            assertEquals(Set.of("Node1"), nodeLabels("_s=ipInterface.ipAddress==" + address + ";ipInterface.ipHostName==hosta"));
            assertNoNodes("_s=ipInterface.ipAddress==" + address + ";ipInterface.ipHostName==hostb");
        }
        assertEquals(Set.of("Node1"), nodeLabels("_s=ipInterface.ipAddress==10.0.0.1;ipInterface.ipHostName==hostc"));
        assertNoNodes("_s=ipInterface.ipAddress==10.0.0.1;ipInterface.ipHostName==hosta");
        assertEquals(Set.of("Node1"), nodeLabels("_s=node.type==A;(ipInterface.ipAddress==10.0.0.1;ipInterface.snmpPrimary==N)"));
        assertNoNodes("_s=ipInterface.ipAddress==10.0.0.1;ipInterface.snmpPrimary==P");

        // An OR of interface terms still applies to the interface that the other terms name
        final String either = "(ipInterface.ipAddress==2001:db8::1,ipInterface.ipAddress==2001:db8::2)";
        assertEquals(Set.of("Node1"), nodeLabels("_s=" + either));
        assertEquals(Set.of("Node1"), nodeLabels("_s=" + either + ";ipInterface.ipHostName==hostb"));
        assertNoNodes("_s=" + either + ";ipInterface.ipHostName==hostc");
        assertEquals(Set.of("Node1", "Node2"), nodeLabels("_s=ipInterface.ipAddress==2001:db8::1,ipInterface.ipAddress==10.0.0.2"));
        assertEquals(Set.of("Node1", "Node2"), nodeLabels("_s=label==Node2,ipInterface.ipAddress==2001:db8::1"));

        // != excludes a node with any such interface
        assertEquals(Set.of("Node2"), nodeLabels("_s=ipInterface.ipHostName!=hostb"));
        assertEquals(Set.of("Node2"), nodeLabels("_s=ipInterface.ipAddress==10.0.0.*;ipInterface.ipHostName!=hostb"));
        assertNoNodes("_s=ipInterface.ipAddress==10.0.0.1;ipInterface.ipHostName!=hosta");

        assertEquals(Set.of("Node1", "Node2"), nodeLabels("_s=ipInterface.ipHostName==host*"));
        // Sorting on another joined table still works
        assertEquals(Set.of("Node1"), nodeLabels("_s=ipInterface.ipAddress==2001:db8::1&orderBy=assetRecord.building&order=asc"));
        assertEquals(Set.of("Node1"), nodeLabels("_s=ipInterface.ipAddress==2001:db8:*:*:*:*:*:*&orderBy=location.locationName"));
    }

    /** Every != term on the same property counts, for a bulk DELETE too: a lost one would delete too much. */
    @Test
    @JUnitTemporaryDatabase
    public void testSeveralNotEqualsTermsOnTheSameProperty() throws Exception {
        createNodeWithInterfaces(1, "10.0.0.1", "hosta");
        createNodeWithInterfaces(2, "10.0.0.2", "hostb");
        createNodeWithInterfaces(3, "10.0.0.3", "hostc");
        createNodeWithInterfaces(4, "10.0.0.4", "hostd");

        for (final String query : new String[] {
                "ipInterface.ipAddress!=10.0.0.1;ipInterface.ipAddress!=10.0.0.2",
                "ipInterface.ipAddress!=10.0.0.0-1;ipInterface.ipAddress!=10.0.0.2",
                "ipInterface.ipHostName!=hosta;ipInterface.ipHostName!=hostb",
                "iplike!=10.0.0.1;iplike!=10.0.0.2" }) {
            assertEquals(Set.of("Node3", "Node4"), nodeLabels("_s=" + query));
            assertEquals(Set.of("Node3"), nodeLabels("_s=" + query + ";ipInterface.ipAddress==10.0.0.1-3"));
            assertEquals(Set.of("Node1", "Node3", "Node4"), nodeLabels("_s=label==Node1,(" + query + ")"));
        }

        sendRequest(DELETE, "/nodes", parseParamData("_s=ipInterface.ipAddress!=10.0.0.1;ipInterface.ipAddress!=10.0.0.2;ipInterface.ipAddress!=10.0.0.3"), 204);
        assertEquals(Set.of("Node1", "Node2", "Node3"), nodeLabels("limit=0"));
    }

    /** The ordering operators on ipInterface.ipAddress compare a literal with each address, as text. */
    @Test
    @JUnitTemporaryDatabase
    public void testNodesFilteredByInterfaceAddressOrder() throws Exception {
        createNodeWithInterfaces(1, "10.0.0.1", "hosta");
        createNodeWithInterfaces(2, "10.0.0.2", "hosta", "10.0.0.3", "hostb");
        createNodeWithInterfaces(3, "2001:db8::1", "hosta");
        createNodeWithInterfaces(4, "2001:db8::2", "hosta");

        final String ipv4 = "ipInterface.ipAddress=lt=11.0.0.0;ipInterface.ipAddress";
        assertEquals(Set.of("Node2"), nodeLabels("_s=" + ipv4 + "=gt=10.0.0.1"));
        assertEquals(Set.of("Node1", "Node2"), nodeLabels("_s=" + ipv4 + "=ge=10.0.0.1"));
        assertEquals(Set.of("Node1"), nodeLabels("_s=ipInterface.ipAddress=lt=10.0.0.2"));
        assertEquals(Set.of("Node1", "Node2"), nodeLabels("_s=ipInterface.ipAddress=le=10.0.0.2"));
        assertEquals(Set.of("Node4"), nodeLabels("_s=ipInterface.ipAddress=gt=2001:db8::1"));
        assertEquals(Set.of("Node3", "Node4"), nodeLabels("_s=ipInterface.ipAddress=ge=2001:db8::1"));
        // Both bounds are on the same interface
        assertNoNodes("_s=ipInterface.ipAddress=gt=10.0.0.2;ipInterface.ipAddress=lt=10.0.0.3");
        sendRequest(GET, "/nodes", parseParamData("_s=ipInterface.ipAddress=gt=10.0.0.*"), 400);
    }

    /** A value that can match no address is refused, for bulk writes too: != with it would match every node. */
    @Test
    @JUnitTemporaryDatabase
    public void testImpossibleAddressIsRefused() throws Exception {
        createNodeWithInterfaces(1, "10.0.0.1", "hosta");

        for (final String property : new String[] { "ipInterface.ipAddress", "ipInterface.netMask", "iplike" }) {
            for (final String value : new String[] { "10.0.0.300", "core-router", "10.0.*", "fe80::*", "fe80::1%2525eth0" }) {
                for (final String operator : new String[] { "==", "!=" }) {
                    final String query = "_s=label==Node1;" + property + operator + value;
                    sendRequest(GET, "/nodes", parseParamData(query), 400);
                    sendRequest(DELETE, "/nodes", parseParamData(query), 400);
                }
            }
        }
        assertEquals(Set.of("Node1"), nodeLabels("_s=ipInterface.ipAddress!=10.0.0.2"));
    }

    /** Creates a node labelled Node{id}, which must be the id it gets, with pairs of address and host name. */
    private void createNodeWithInterfaces(final int id, final String... addressesAndHosts) throws Exception {
        sendPost("/nodes", "<node type=\"A\" label=\"Node" + id + "\" foreignSource=\"JUnit\" foreignId=\"Node" + id + "\">" +
                "<location>Default</location><labelSource>H</labelSource></node>", 201);
        for (int i = 0; i < addressesAndHosts.length; i += 2) {
            sendPost("/nodes/" + id + "/ipinterfaces", "<ipInterface snmpPrimary=\"N\"><ipAddress>" + addressesAndHosts[i] + "</ipAddress>" +
                    "<hostName>" + addressesAndHosts[i + 1] + "</hostName></ipInterface>", 201);
        }
    }

    private void assertNoNodes(final String query) throws Exception {
        sendRequest(GET, "/nodes", parseParamData(query), 204);
    }

    private Set<String> nodeLabels(final String query) throws Exception {
        final JSONObject page = new JSONObject(sendRequest(GET, "/nodes", parseParamData(query), 200));
        final JSONArray nodes = page.getJSONArray("node");
        final Set<String> labels = new TreeSet<>();
        for (int i = 0; i < nodes.length(); i++) {
            labels.add(nodes.getJSONObject(i).getString("label"));
        }
        assertEquals("each node is listed once: " + query, labels.size(), nodes.length());
        assertEquals("each node is counted once: " + query, labels.size(), page.getInt("totalCount"));
        return labels;
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodesWithDownAggregateStatusSearch() throws Exception {
        // DatabasePopulator seeds node1 with an unresolved (open) outage on its active SNMP service,
        // so node1 has a "down" aggregate status; the other nodes do not.
        m_databasePopulator.populateDatabase();

        String url = "/nodes";

        // Down-only: at least node1 matches
        sendRequest(GET, url, parseParamData("_s=nodesWithDownAggregateStatus==true"), 200);

        // Precise: node1 IS down, node2 is NOT
        sendRequest(GET, url, parseParamData("_s=nodesWithDownAggregateStatus==true;node.label==node1"), 200);
        sendRequest(GET, url, parseParamData("_s=nodesWithDownAggregateStatus==true;node.label==node2"), 204);

        // Excluding down nodes: node1 drops out, node2 remains
        sendRequest(GET, url, parseParamData("_s=nodesWithDownAggregateStatus==false;node.label==node1"), 204);
        sendRequest(GET, url, parseParamData("_s=nodesWithDownAggregateStatus==false;node.label==node2"), 200);

        // NOT_EQUALS true is equivalent to ==false (exclude down nodes)
        sendRequest(GET, url, parseParamData("_s=nodesWithDownAggregateStatus!=true;node.label==node1"), 204);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodesWithOutagesSearch() throws Exception {
        // DatabasePopulator seeds node1's SNMP service with a resolved outage, an unresolved outage
        // with null perspective and null suppressTime (a current outage), and a resolved + unresolved
        // perspective outage pair (excluded by "perspective is null"). Only the unresolved,
        // non-perspective outage should make node1 match nodesWithOutages.
        m_databasePopulator.populateDatabase();

        String url = "/nodes";

        // Has-outages: at least node1 matches
        sendRequest(GET, url, parseParamData("_s=nodesWithOutages==true"), 200);

        // Precise: node1 HAS a current outage, node2 does NOT
        sendRequest(GET, url, parseParamData("_s=nodesWithOutages==true;node.label==node1"), 200);
        sendRequest(GET, url, parseParamData("_s=nodesWithOutages==true;node.label==node2"), 204);

        // Excluding nodes with outages: node1 drops out, node2 remains
        sendRequest(GET, url, parseParamData("_s=nodesWithOutages==false;node.label==node1"), 204);
        sendRequest(GET, url, parseParamData("_s=nodesWithOutages==false;node.label==node2"), 200);

        // NOT_EQUALS true is equivalent to ==false (exclude nodes with outages)
        sendRequest(GET, url, parseParamData("_s=nodesWithOutages!=true;node.label==node1"), 204);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodesWithOutagesSearchExcludesPerspectiveOnlyOutages() throws Exception {
        // DatabasePopulator seeds node1 with an unresolved non-perspective outage AND an
        // unresolved perspective outage (see DatabasePopulator ~L401-451). Resolve the
        // non-perspective outage here so only the perspective-unresolved one remains open.
        // NodeRestService#currentOutagesSubquery's "perspective is null" clause must still
        // exclude node1 -- without that clause, node1 would wrongly match via the surviving
        // perspective outage.
        m_databasePopulator.populateDatabase();

        m_databasePopulator.getTransactionTemplate().execute(status -> {
            final OnmsOutage nonPerspectiveOutage = m_databasePopulator.getOutageDao().currentOutages().stream()
                    .filter(o -> "node1".equals(o.getNodeLabel()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("expected node1 to have a current non-perspective outage"));
            nonPerspectiveOutage.setIfRegainedService(new Date(1436881648292L));
            m_databasePopulator.getOutageDao().update(nonPerspectiveOutage);
            m_databasePopulator.getOutageDao().flush();
            return null;
        });

        sendRequest(GET, "/nodes", parseParamData("_s=nodesWithOutages==true;node.label==node1"), 204);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodesWithOutagesSearchResolvedSuppressedOutageDoesNotCount() throws Exception {
        // Kills the legacy mis-parenthesized "perspective is null and ifregainedservice is null
        // or suppresstime < now()" shape: a RESOLVED outage with a PAST suppressTime satisfies
        // the dangling "or suppresstime < now()" disjunct regardless of ifregainedservice, so the
        // legacy shape would wrongly match node2. The corrected SQL parenthesizes the
        // suppresstime OR so it is ANDed with (not OR'd around) ifregainedservice is null, so a
        // resolved outage must never count as current, no matter its suppressTime.
        m_databasePopulator.populateDatabase();

        final Date lostService = new Date(1436881548292L);
        final Date regainedService = new Date(1436881648292L);
        final Date pastSuppressTime = new Date(1436881448292L);

        m_databasePopulator.getTransactionTemplate().execute(status -> {
            final OnmsMonitoredService svc = m_databasePopulator.getMonitoredServiceDao()
                    .get(m_databasePopulator.getNode2().getId(), InetAddressUtils.addr("192.168.2.1"), "SNMP");
            final OnmsOutage resolvedSuppressed = new OnmsOutage(lostService, regainedService, svc);
            resolvedSuppressed.setSuppressTime(pastSuppressTime);
            m_databasePopulator.getOutageDao().save(resolvedSuppressed);
            m_databasePopulator.getOutageDao().flush();
            return null;
        });

        sendRequest(GET, "/nodes", parseParamData("_s=nodesWithOutages==true;node.label==node2"), 204);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodesWithOutagesSearchExpiredSuppressionStillCounts() throws Exception {
        // Locks the OR inside the parens: an UNRESOLVED, non-perspective outage whose
        // suppressTime is in the PAST must still count as a current outage. A naive
        // "suppresstime is null"-only version of the clause would wrongly exclude it.
        m_databasePopulator.populateDatabase();

        final Date lostService = new Date(1436881548292L);
        final Date pastSuppressTime = new Date(1436881448292L);

        m_databasePopulator.getTransactionTemplate().execute(status -> {
            final OnmsMonitoredService svc = m_databasePopulator.getMonitoredServiceDao()
                    .get(m_databasePopulator.getNode2().getId(), InetAddressUtils.addr("192.168.2.1"), "SNMP");
            final OnmsOutage unresolvedExpiredSuppression = new OnmsOutage(lostService, svc);
            unresolvedExpiredSuppression.setSuppressTime(pastSuppressTime);
            m_databasePopulator.getOutageDao().save(unresolvedExpiredSuppression);
            m_databasePopulator.getOutageDao().flush();
            return null;
        });

        sendRequest(GET, "/nodes", parseParamData("_s=nodesWithOutages==true;node.label==node2"), 200);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testComposedFiqlWireShapes() throws Exception {
        // Locks in the composed FIQL wire shapes the Vue node-list page emits: a grouped/parenthesized
        // clause intersected (';') with the mandatory node.type!=D guard (see
        // buildNodeStructureQuery in useNodeQuery.ts, which always wraps its assembled query in
        // parens before appending the guard). A server-side FIQL parser regression in any of these
        // shapes would otherwise only surface client-side as an empty/"No interfaces" result.
        m_databasePopulator.populateDatabase();

        String url = "/nodes";

        // Grouped label OR (mirrors buildCategoryQuery/buildServiceQuery-style multi-item groups)
        // intersected with the node.type!=D guard.
        sendRequest(GET, url, parseParamData("_s=((node.label==node1,node.label==node2));node.type!=D"), 200);

        // Grouped nodesWithOutages filter (mirrors buildNodeStructureQuery always wrapping the
        // assembled query, even a single term, in its own parens) intersected with the guard.
        sendRequest(GET, url, parseParamData("_s=(nodesWithOutages==true);node.type!=D"), 200);

        // Grouped searchTerm-as-IP union (label OR ipInterface.ipAddress) intersected with the
        // guard -- mirrors buildNodeStructureQuery's searchTerm-looks-like-an-IP union branch.
        // node1 is seeded with ipAddress 192.168.1.1 (see DatabasePopulator#buildNode1).
        sendRequest(GET, url, parseParamData("_s=(label==*node*,ipInterface.ipAddress==192.168.1.1);node.type!=D"), 200);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodeTypeSearch() throws Exception {
        // DatabasePopulator's nodes are all type "A" (active), which suffices to exercise both
        // branches of the node.type filter. This locks in the FIQL "type" filtering used by the
        // Vue node-list page.
        m_databasePopulator.populateDatabase();

        String url = "/nodes";

        // Active nodes: the populator's nodes match
        sendRequest(GET, url, parseParamData("_s=node.type==A"), 200);

        // Deleted nodes: none of the populator's nodes are type D
        sendRequest(GET, url, parseParamData("_s=node.type==D"), 204);

        // NOT_EQUALS: excluding deleted nodes still returns the active ones
        sendRequest(GET, url, parseParamData("_s=node.type!=D"), 200);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodesWithAssetsSearch() throws Exception {
        // DatabasePopulator seeds alternate-node1 with asset info (assetNumber, plus building "HQ"
        // carried over by NetworkBuilder). A bare node created via REST has no asset fields set
        // (its asset 'category' defaults to "Unspecified", which is intentionally NOT in the query).
        m_databasePopulator.populateDatabase();

        String bareNode = "<node type=\"A\" label=\"AssetEmptyNode\" foreignSource=\"JUnit\" foreignId=\"AssetEmptyNode\">" +
                "<location>Default</location>" +
                "<labelSource>H</labelSource>" +
                "</node>";
        sendPost("/nodes", bareNode, 201);

        String url = "/nodes";

        // Has-asset-info: alternate-node1 matches, the bare node does not
        sendRequest(GET, url, parseParamData("_s=nodesWithAssets==true;node.label==alternate-node1"), 200);
        sendRequest(GET, url, parseParamData("_s=nodesWithAssets==true;node.label==AssetEmptyNode"), 204);

        // Inverse: alternate-node1 drops out, the bare node remains
        sendRequest(GET, url, parseParamData("_s=nodesWithAssets==false;node.label==alternate-node1"), 204);
        sendRequest(GET, url, parseParamData("_s=nodesWithAssets==false;node.label==AssetEmptyNode"), 200);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testAssetFilterValueWithFiqlCharacters() throws Exception {
        // A node whose asset 'building' contains FIQL-structural characters (comma + semicolon).
        // The Vue UI double-encodes such values (',' -> %252C, ';' -> %253B); the servlet container
        // and CXF (search.decode.values=true) then decode them back to the exact literal before the
        // value reaches the criteria, so an exact match must still work.
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode("AssetCommaNode").setForeignSource("JUnit").setForeignId("AssetComma").setType(OnmsNode.NodeType.ACTIVE);
        builder.setBuilding("A,B;C");
        final OnmsNode node = builder.getCurrentNode();
        // Commit the fixture so the separate-session REST reads below can see it
        // (a bare test-instance save is rejected in read-only FlushMode.MANUAL under Hibernate 5).
        m_databasePopulator.getTransactionTemplate().execute(status -> {
            m_databasePopulator.getNodeDao().save(node);
            m_databasePopulator.getNodeDao().flush();
            return null;
        });

        String url = "/nodes";

        // Exact match via the double-encoded value the UI emits
        sendRequest(GET, url, parseParamData("_s=assetRecord.building==A%252CB%253BC"), 200);

        // A different (also double-encoded) value must not match
        sendRequest(GET, url, parseParamData("_s=assetRecord.building==A%252CX"), 204);
    }

    /**
     * NMS-18294: the Vue node list sends wildcard ("contains") searches with ',' and ';' in the
     * value. It double-encodes the value and keeps '*' raw, for example
     * label==*ABC%2520Systems.%252C%2520Inc.*. The value must match as a literal, and the
     * characters must not act as FIQL OR / AND.
     */
    @Test
    @JUnitTemporaryDatabase
    public void testWildcardSearchValueWithFiqlCharacters() throws Exception {
        saveNode("ABC Systems., Inc.", "abc-inc", "Cisco IOS Software, C2960 (rev;2)");
        saveNode("ABC Systems", "abc-decoy", "Cisco IOS Software");
        saveNode("Inc. Holdings", "inc-decoy", "C2960 switch");
        saveNode("Alpha;Beta", "semi", null);
        saveNode("Alpha", "semi-decoy", null);

        final String url = "/nodes";

        // Comma in a label 'contains' search: only the exact literal matches, not
        // "ABC Systems" OR "Inc."
        String json = sendRequest(GET, url, parseParamData("_s=(label==*ABC%2520Systems.%252C%2520Inc.*);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"ABC Systems., Inc.\""));
        assertFalse(json, json.contains("\"label\":\"ABC Systems\""));
        assertFalse(json, json.contains("\"label\":\"Inc. Holdings\""));

        // Semicolon in a label 'contains' search: not "Alpha" AND "Beta"
        json = sendRequest(GET, url, parseParamData("_s=(label==*Alpha%253BBeta*);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"Alpha;Beta\""));
        assertFalse(json, json.contains("\"label\":\"Alpha\""));

        // Comma, semicolon and parentheses in a sysDescription 'contains' search
        json = sendRequest(GET, url, parseParamData("_s=(node.sysDescription==*Software%252C%2520C2960%2520%2528rev%253B2%2529*);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"ABC Systems., Inc.\""));
        assertFalse(json, json.contains("\"label\":\"ABC Systems\""));
        assertFalse(json, json.contains("\"label\":\"Inc. Holdings\""));

        // A raw '*' between encoded segments is still a wildcard
        json = sendRequest(GET, url, parseParamData("_s=(node.sysDescription==*IOS*C2960%2520%2528rev*);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"ABC Systems., Inc.\""));

        // The value is a literal: a comma value that is in no label matches nothing
        sendRequest(GET, url, parseParamData("_s=(label==*ABC%2520Systems%252C%2520Holdings*);node.type!=D"), 204);

        // Exact match (Criteria eq, no wildcard): a comma in foreignId is a literal, not
        // foreignId 'a' OR foreignId 'b'
        saveNode("Comma FID", "a,b", null);
        saveNode("FID A", "a", null);
        saveNode("FID B", "b", null);
        json = sendRequest(GET, url, parseParamData("_s=(node.foreignId==a%252Cb);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"Comma FID\""));
        assertFalse(json, json.contains("\"label\":\"FID A\""));
        assertFalse(json, json.contains("\"label\":\"FID B\""));
    }

    /**
     * The snmpInterface.* string searches use an "ilike ?" SQL subquery. A double-encoded ',' must
     * arrive as a literal. Without a '*', '%' and '_' must also be literals: CXF escapes them
     * only for a wildcard value, so NodeRestService escapes them for an exact value.
     */
    @Test
    @JUnitTemporaryDatabase
    public void testSnmpInterfaceSearchValueWithFiqlAndLikeCharacters() throws Exception {
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode("SnmpMatchNode").setForeignSource("JUnit").setForeignId("snmp-match").setType(OnmsNode.NodeType.ACTIVE);
        builder.addSnmpInterface(1).setIfName("Gi0_1").setIfAlias("uplink,core").setIfDescr("50%").setCollectionEnabled(true);
        commitNode(builder.getCurrentNode());
        builder.addNode("SnmpDecoyNode").setForeignSource("JUnit").setForeignId("snmp-decoy").setType(OnmsNode.NodeType.ACTIVE);
        builder.addSnmpInterface(1).setIfName("Gi0X1").setIfAlias("uplink").setIfDescr("50 percent").setCollectionEnabled(true);
        commitNode(builder.getCurrentNode());

        final String url = "/nodes";

        // Wildcard with a comma: not ifAlias *uplink* OR core*
        String json = sendRequest(GET, url, parseParamData("_s=(snmpInterface.ifAlias==*uplink%252Ccore*);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"SnmpMatchNode\""));
        assertFalse(json, json.contains("\"label\":\"SnmpDecoyNode\""));

        // Exact with '_': must not match any one character ("Gi0X1")
        json = sendRequest(GET, url, parseParamData("_s=(snmpInterface.ifName==Gi0_1);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"SnmpMatchNode\""));
        assertFalse(json, json.contains("\"label\":\"SnmpDecoyNode\""));

        // Exact matching stays case-insensitive
        json = sendRequest(GET, url, parseParamData("_s=(snmpInterface.ifName==gi0_1);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"SnmpMatchNode\""));

        // Exact with '%': must not match any text ("50 percent")
        json = sendRequest(GET, url, parseParamData("_s=(snmpInterface.ifDescr==50%2525);node.type!=D"), 200);
        assertTrue(json, json.contains("\"label\":\"SnmpMatchNode\""));
        assertFalse(json, json.contains("\"label\":\"SnmpDecoyNode\""));
    }

    private void saveNode(final String label, final String foreignId, final String sysDescription) {
        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode(label).setForeignSource("JUnit").setForeignId(foreignId).setType(OnmsNode.NodeType.ACTIVE);
        final OnmsNode node = builder.getCurrentNode();
        node.setSysDescription(sysDescription);
        commitNode(node);
    }

    private void commitNode(final OnmsNode node) {
        // Commit the fixture so the separate-session REST reads can see it (see
        // testAssetFilterValueWithFiqlCharacters).
        m_databasePopulator.getTransactionTemplate().execute(status -> {
            m_databasePopulator.getNodeDao().save(node);
            m_databasePopulator.getNodeDao().flush();
            return null;
        });
    }

    @Test
    public void testMaclikeSearch() throws Exception {
        // Create a node with a known SNMP interface MAC (physical) address via the REST API
        String node = "<node type=\"A\" label=\"MaclikeTestNode\" foreignSource=\"JUnit\" foreignId=\"MaclikeTestNode\">" +
                "<location>Default</location>" +
                "<labelSource>H</labelSource>" +
                "</node>";
        sendPost("/nodes", node, 201);

        // physAddr is stored stripped of separators and (typically) upper-cased
        String snmpInterface = "<snmpInterface ifIndex=\"1\">" +
                "<ifType>6</ifType>" +
                "<physAddr>AABBCCDDEEFF</physAddr>" +
                "</snmpInterface>";
        sendPost("/nodes/1/snmpinterfaces", snmpInterface, 201);

        String url = "/nodes";

        // Exact MAC match via maclike (case-insensitive)
        sendRequest(GET, url, parseParamData("_s=maclike==aabbccddeeff"), 200);

        // Separators in the search term are stripped before matching
        sendRequest(GET, url, parseParamData("_s=maclike==AA:BB:CC:DD:EE:FF"), 200);
        sendRequest(GET, url, parseParamData("_s=maclike==aa-bb-cc-dd-ee-ff"), 200);

        // Partial (manufacturer prefix) match
        sendRequest(GET, url, parseParamData("_s=maclike==aabbcc"), 200);

        // Non-matching MAC — no match, expect 204 No Content
        sendRequest(GET, url, parseParamData("_s=maclike==112233445566"), 204);

        // NOT_EQUALS: the node does NOT have this MAC, so it appears in results
        sendRequest(GET, url, parseParamData("_s=maclike!=112233445566"), 200);

        // As in the legacy search, '%' and '_' are SQL LIKE wildcards (double-encoded '%')
        sendRequest(GET, url, parseParamData("_s=maclike==aabb%2525eeff"), 200);
        sendRequest(GET, url, parseParamData("_s=maclike==aabb_cddeeff"), 200);
        sendRequest(GET, url, parseParamData("_s=maclike==aabb%2525eeee"), 204);
    }

    @Test
    public void createNodeWithParent() throws Exception{

        final NetworkBuilder builder = new NetworkBuilder();
        builder.addNode("Parent").setForeignSource("JUnit").setForeignId("Parent").setType(OnmsNode.NodeType.ACTIVE);
        final OnmsNode parent = builder.getCurrentNode();

        // Commit the fixture so the separate-session REST reads below can see the nodes.
        final OnmsNode child = m_databasePopulator.getTransactionTemplate().execute(status -> {
            m_databasePopulator.getNodeDao().save(parent);

            builder.addNode("Child").setForeignSource("Junit").setForeignId("Child").setType(OnmsNode.NodeType.ACTIVE)
                    .setParent(parent).setNodeParentId(parent.getId());
            final OnmsNode newChild = builder.getCurrentNode();
            m_databasePopulator.getNodeDao().save(newChild);
            m_databasePopulator.getNodeDao().flush();
            return newChild;
        });

        Assert.assertNotNull(child.getId());
        Assert.assertNotNull(parent.getId());
        sendRequest(GET, "/nodes/"+parent.getId(), 200);
        final String response = sendRequest(GET, "/nodes/"+child.getId(), 200);

        final JSONObject object = new JSONObject(response);
        Assert.assertEquals(Optional.ofNullable(parent.getId()), Optional.of(object.getInt("nodeParentID")));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testCriticalPath() throws Exception {
        final JSONObject node = new JSONObject();
        node.put("type", "A");
        node.put("label", "TestMachine1");
        node.put("foreignSource", "JUnit");
        node.put("foreignId", "TestMachine1");
        node.put("location", "Default");
        node.put("labelSource", "H");
        sendData(POST, MediaType.APPLICATION_JSON, "/nodes", node.toString(), 201);

        // No pathoutage row of its own: nothing to report, whatever the default critical path is.
        sendRequest(GET, "/nodes/1/criticalPath", 204);

        m_transactionTemplate.execute(status -> {
            m_pathOutageDao.save(new OnmsPathOutage(m_nodeDao.get(1), InetAddressUtils.addr("10.0.0.3"), "ICMP"));
            m_pathOutageDao.flush();
            return null;
        });

        final JSONObject byId = new JSONObject(sendRequest(GET, "/nodes/1/criticalPath", 200));
        assertEquals("10.0.0.3", byId.getString("criticalPathIp"));
        assertEquals("ICMP", byId.getString("criticalPathServiceName"));

        // Addressed by foreignSource:foreignId, like the node's other resources.
        final JSONObject byForeignId = new JSONObject(sendRequest(GET, "/nodes/JUnit:TestMachine1/criticalPath", 200));
        assertEquals("10.0.0.3", byForeignId.getString("criticalPathIp"));

        sendRequest(GET, "/nodes/999999/criticalPath", 404);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testAlarmStatus() throws Exception {
        m_databasePopulator.populateDatabase();
        final int nodeId = m_databasePopulator.getNode1().getId();
        final String url = "/nodes/" + nodeId + "/alarmStatus";

        // The populator's only alarm on node1 is Normal, which is not a problem.
        JSONObject status = new JSONObject(sendRequest(GET, url, 200));
        assertEquals("NORMAL", status.getString("severity"));
        assertEquals(0, status.getLong("unacknowledgedCount"));
        assertUnacknowledgedBySeverity(status, 0, 0, 0, 0);
        // Only the unacknowledged figures: the down and acknowledged counts are not part of it.
        for (final String removed : new String[] { "nodeDown", "interfacesDown", "servicesDown", "acknowledgedCount" }) {
            assertFalse(removed, status.has(removed));
        }

        m_transactionTemplate.execute(s -> {
            saveAlarm("uei.opennms.org/nodes/nodeLostService", OnmsSeverity.MAJOR, false);
            saveAlarm("uei.opennms.org/nodes/nodeLostService", OnmsSeverity.MINOR, false);
            // Acknowledged: not counted, and does not raise the severity.
            saveAlarm("uei.opennms.org/nodes/interfaceDown", OnmsSeverity.CRITICAL, true);
            // Cleared: not a problem.
            saveAlarm("uei.opennms.org/nodes/nodeDown", OnmsSeverity.CLEARED, false);
            return null;
        });

        status = new JSONObject(sendRequest(GET, url, 200));
        assertEquals("MAJOR", status.getString("severity"));
        assertEquals(2, status.getLong("unacknowledgedCount"));
        // The acknowledged critical and the cleared alarm are not in it.
        assertUnacknowledgedBySeverity(status, 0, 1, 1, 0);

        m_transactionTemplate.execute(s -> {
            saveAlarm("uei.opennms.org/nodes/nodeDown", OnmsSeverity.MAJOR, false);
            return null;
        });
        status = new JSONObject(sendRequest(GET, url, 200));
        assertEquals(3, status.getLong("unacknowledgedCount"));
        assertUnacknowledgedBySeverity(status, 0, 2, 1, 0);

        m_transactionTemplate.execute(s -> {
            saveAlarm("uei.opennms.org/test/warning", OnmsSeverity.WARNING, false);
            saveAlarm("uei.opennms.org/test/critical", OnmsSeverity.CRITICAL, false);
            return null;
        });
        final String body = sendRequest(GET, url, 200);
        status = new JSONObject(body);
        assertEquals("CRITICAL", status.getString("severity"));
        assertEquals(5, status.getLong("unacknowledgedCount"));
        assertUnacknowledgedBySeverity(status, 1, 2, 1, 1);
        // Highest first. JSONObject does not keep the order, so look at the body itself.
        assertTrue(body.indexOf("\"CRITICAL\"") < body.indexOf("\"MAJOR\"")
                && body.indexOf("\"MAJOR\"") < body.indexOf("\"MINOR\"")
                && body.indexOf("\"MINOR\"") < body.indexOf("\"WARNING\""));

        // Another node's alarms are not counted.
        final JSONObject node2 = new JSONObject(sendRequest(GET, "/nodes/" + m_databasePopulator.getNode2().getId() + "/alarmStatus", 200));
        assertEquals(0, node2.getLong("unacknowledgedCount"));

        sendRequest(GET, "/nodes/999999/alarmStatus", 404);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNotificationStatus() throws Exception {
        m_databasePopulator.populateDatabase();
        final OnmsNode node1 = m_databasePopulator.getNode1();
        final String url = "/nodes/" + node1.getId() + "/notificationStatus";

        // The populator's one notification is on node1, outstanding, and sent to TestUser and TestUser2.
        JSONObject status = new JSONObject(sendRequest(GET, url, 200));
        assertEquals("admin", status.getString("user"));
        assertEquals(0, status.getLong("yourOutstanding"));
        assertEquals(1, status.getLong("allOutstanding"));
        assertEquals(1, status.getLong("total"));

        m_transactionTemplate.execute(s -> {
            // Sent to the caller by two methods: one notification.
            saveNotification(node1, false, "admin", "admin");
            saveNotification(node1, false, "TestUser");
            // Acknowledged: in the total only.
            saveNotification(node1, true, "admin");
            // Another node's.
            saveNotification(m_databasePopulator.getNode2(), false, "admin");
            return null;
        });

        status = new JSONObject(sendRequest(GET, url, 200));
        assertEquals(1, status.getLong("yourOutstanding"));
        assertEquals(3, status.getLong("allOutstanding"));
        assertEquals(4, status.getLong("total"));

        sendRequest(GET, "/nodes/999999/notificationStatus", 404);
    }

    private void saveNotification(final OnmsNode node, final boolean acknowledged, final String... users) {
        final OnmsEvent event = m_databasePopulator.buildEvent(m_databasePopulator.getDistPollerDao().whoami());
        m_databasePopulator.getEventDao().save(event);

        final OnmsNotification notification = new OnmsNotification();
        notification.setEvent(event);
        notification.setNode(node);
        notification.setTextMsg("Test notification");
        notification.setPageTime(new Date());
        if (acknowledged) {
            notification.setAnsweredBy("admin");
            notification.setRespondTime(new Date());
        }
        m_databasePopulator.getNotificationDao().save(notification);

        // One row per user and method, as notifd writes them.
        for (int i = 0; i < users.length; i++) {
            final OnmsUserNotification delivery = new OnmsUserNotification();
            delivery.setUserId(users[i]);
            delivery.setMedia("media" + i);
            delivery.setNotification(notification);
            m_databasePopulator.getUserNotificationDao().save(delivery);
        }
        m_databasePopulator.getNotificationDao().flush();
        m_databasePopulator.getUserNotificationDao().flush();
    }

    private static void assertUnacknowledgedBySeverity(final JSONObject status, final long critical, final long major,
                                                       final long minor, final long warning) {
        final JSONObject bySeverity = status.getJSONObject("unacknowledgedBySeverity");
        assertEquals(4, bySeverity.length());
        assertEquals(critical, bySeverity.getLong("CRITICAL"));
        assertEquals(major, bySeverity.getLong("MAJOR"));
        assertEquals(minor, bySeverity.getLong("MINOR"));
        assertEquals(warning, bySeverity.getLong("WARNING"));
    }

    private void saveAlarm(final String uei, final OnmsSeverity severity, final boolean acknowledged) {
        final OnmsEvent event = m_databasePopulator.buildEvent(m_databasePopulator.getDistPollerDao().whoami());
        event.setEventUei(uei);
        m_databasePopulator.getEventDao().save(event);

        final OnmsAlarm alarm = new OnmsAlarm();
        alarm.setDistPoller(event.getDistPoller());
        alarm.setUei(uei);
        alarm.setAlarmType(OnmsAlarm.PROBLEM_TYPE);
        alarm.setNode(m_databasePopulator.getNode1());
        alarm.setCounter(1);
        alarm.setSeverity(severity);
        alarm.setFirstEventTime(event.getEventTime());
        alarm.setLastEvent(event);
        if (acknowledged) {
            alarm.setAlarmAckTime(new Date());
            alarm.setAlarmAckUser("admin");
        }
        m_databasePopulator.getAlarmDao().save(alarm);
        m_databasePopulator.getAlarmDao().flush();
    }
}
