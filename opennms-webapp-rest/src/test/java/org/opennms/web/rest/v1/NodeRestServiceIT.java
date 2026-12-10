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
package org.opennms.web.rest.v1;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.opennms.core.test.xml.XmlTest.assertXpathMatches;

import java.io.FileInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.servlet.ServletContext;
import javax.servlet.http.HttpServletResponse;
import javax.ws.rs.core.MediaType;
import javax.xml.bind.JAXBContext;
import javax.xml.bind.Unmarshaller;

import org.apache.commons.io.IOUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.core.xml.JaxbUtils;
import org.opennms.netmgt.dao.api.AssetRecordDao;
import org.opennms.netmgt.dao.api.NodeDao;
import org.opennms.netmgt.dao.mock.MockEventIpcManager;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.model.OnmsAssetRecord;
import org.opennms.netmgt.model.OnmsCategory;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.OnmsNodeList;
import org.opennms.netmgt.model.events.EventBuilder;
import org.opennms.netmgt.xml.event.Event;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.skyscreamer.jsonassert.Customization;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.skyscreamer.jsonassert.comparator.CustomComparator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;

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
        "file:src/main/webapp/WEB-INF/applicationContext-cxf-common.xml",
        "classpath:/applicationContext-rest-test.xml"
})
@JUnitConfigurationEnvironment(systemProperties = "org.opennms.timeseries.strategy=integration")
@JUnitTemporaryDatabase
public class NodeRestServiceIT extends AbstractSpringJerseyRestTestCase {
    private static final Logger LOG = LoggerFactory.getLogger(NodeRestServiceIT.class);

    private static int m_nodeCounter = 0;

    @Autowired
    private ServletContext m_context;

    @Autowired
    private MockEventIpcManager m_mockEventIpcManager;

    @Autowired
    private NodeDao m_nodeDao;

    @Autowired
    private AssetRecordDao m_assetRecordDao;

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_nodeCounter = 0;
    }
    
    @Test
    @JUnitTemporaryDatabase
    public void testNode() throws Exception {
        // Testing POST
        createNode();
        String url = "/nodes";

        // Testing GET Collection
        String xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0"));
        OnmsNodeList list = JaxbUtils.unmarshal(OnmsNodeList.class, xml);
        assertEquals(1, list.size());
        assertEquals(xml, "TestMachine0", list.get(0).getLabel());

        // Testing orderBy
        xml = sendRequest(GET, url, parseParamData("orderBy=sysObjectId"), 200);
        list = JaxbUtils.unmarshal(OnmsNodeList.class, xml);
        assertEquals(1, list.size());
        assertEquals("TestMachine0", list.get(0).getLabel());

        // Add 4 more nodes
        for (m_nodeCounter = 1; m_nodeCounter < 5; m_nodeCounter++) {
            createNode();
        }

        // Testing limit/offset
        xml = sendRequest(GET, url, parseParamData("limit=3&offset=0&orderBy=label"), 200);
        list = JaxbUtils.unmarshal(OnmsNodeList.class, xml);
        assertEquals(3, list.size());
        assertEquals(Integer.valueOf(3), list.getCount());
        assertEquals(Integer.valueOf(5), list.getTotalCount());
        assertEquals("TestMachine0", list.get(0).getLabel());
        assertEquals("TestMachine1", list.get(1).getLabel());
        assertEquals("TestMachine2", list.get(2).getLabel());

        // This filter should match
        xml = sendRequest(GET, url, parseParamData("comparator=like&label=%25Test%25"), 200);
        LOG.info(xml);
        list = JaxbUtils.unmarshal(OnmsNodeList.class, xml);
        assertEquals(Integer.valueOf(5), list.getCount());
        assertEquals(Integer.valueOf(5), list.getTotalCount());

        // This filter should fail (return 0 results)
        xml = sendRequest(GET, url, parseParamData("comparator=like&label=%25DOES_NOT_MATCH%25"), 200);
        LOG.info(xml);
        list = JaxbUtils.unmarshal(OnmsNodeList.class, xml);
        assertEquals(null, list.getCount());
        assertEquals(Integer.valueOf(0), list.getTotalCount());

        // Testing PUT
        url += "/1";
        sendPut(url, "sysContact=OpenNMS&assetRecord.manufacturer=Apple&assetRecord.operatingSystem=MacOSX Leopard", 204);

        // Testing GET Single Object
        xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("<sysContact>OpenNMS</sysContact>"));
        assertTrue(xml.contains("<operatingSystem>MacOSX Leopard</operatingSystem>"));

        // Testing individual node rescan
        String rescanUrl = url + "/rescan";
        m_mockEventIpcManager.getEventAnticipator().reset();
        m_mockEventIpcManager.getEventAnticipator().anticipateEvent(new EventBuilder(EventConstants.RELOAD_IMPORT_UEI, "Test")
                .setNodeid(1)
                .getEvent());

        xml = sendRequest(PUT, rescanUrl, 204); // All PUT requests return 204 on success

        m_mockEventIpcManager.getEventAnticipator().waitForAnticipated(10000);
        m_mockEventIpcManager.getEventAnticipator().verifyAnticipated();

        assertNotNull(xml); 

        // Testing DELETE
        m_mockEventIpcManager.getEventAnticipator().reset();
        m_mockEventIpcManager.getEventAnticipator().anticipateEvent(new EventBuilder(EventConstants.DELETE_NODE_EVENT_UEI, "Test")
                                                                            .setNodeid(1)
                                                                            .getEvent());

        sendRequest(DELETE, url, 202);

        m_mockEventIpcManager.getEventAnticipator().waitForAnticipated(10000);
        m_mockEventIpcManager.getEventAnticipator().verifyAnticipated();
    }

    
    @Test
    @JUnitTemporaryDatabase
    public void canGetNodesWithFilterRule() throws Exception {
        // Create a node which doesn't have any categories assigned
        createNode();
        // The FilterDao requires requires the node to have at least one IP interface
        createIpInterface();
        String url = "/nodes";

        // Retrieve all nodes with the 'Routers' category, there should be none
        String xml = sendRequest(GET, url, parseParamData("filterRule=catincRouters"), 200);
        OnmsNodeList list = JaxbUtils.unmarshal(OnmsNodeList.class, xml);
        assertEquals(0, list.size());
        assertEquals(Integer.valueOf(0), list.getTotalCount());

        // Assign the category to the node
        sendRequest(POST, "/nodes/1/categories/Routers", 201);
        xml = sendRequest(GET, "/nodes/1/categories", 200);
        assertTrue(xml.contains("name=\"Routers\""));

        // Now apply try searching with the filter again, we should get a match
        xml = sendRequest(GET, url, parseParamData("filterRule=catincRouters"), 200);
        list = JaxbUtils.unmarshal(OnmsNodeList.class, xml);
        assertEquals(xml, 1, list.size());
        assertEquals(xml, Integer.valueOf(1), list.getTotalCount());
        assertEquals(xml, "TestMachine0", list.get(0).getLabel());
    }

    @Test
    @JUnitTemporaryDatabase
    public void testPutCoordinates() throws Exception {
        createNode();
        String url = "/nodes/1/assetRecord";
        sendPut(url, "longitude=-1.2345&latitude=6.7890", 204);

        String xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("<longitude>-1.2345"));
        assertTrue(xml.contains("<latitude>6.789"));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testPutEmail() throws Exception {
        createNode();
        String url = "/nodes/1/assetRecord";
        sendPut(url, "email=ops%40example.com%3Bnoc%40example.org", 204);

        String xml = sendRequest(GET, url, 200);
        assertTrue(xml, xml.contains("<email>ops@example.com;noc@example.org</email>"));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodeJson() throws Exception {
        createSnmpInterface();

        final MockHttpServletRequest req = createRequest(m_context, GET, "/nodes");
        req.addHeader("Accept", MediaType.APPLICATION_JSON);
        req.addParameter("limit", "0");
        String json = sendRequest(req, 200);
        JSONObject jo = new JSONObject(json);
        final JSONArray ja = jo.getJSONArray("node");
        assertEquals(1, ja.length());
        jo = ja.getJSONObject(0);
        assertEquals("A", jo.getString("type"));
        assertEquals("TestMachine0", jo.getString("label"));
        assertEquals("Default", jo.getString("location"));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testAnotherNodeJson() throws Exception {
        createSnmpInterface();

        final MockHttpServletRequest req = createRequest(m_context, GET, "/nodes");
        req.addHeader("Accept", MediaType.APPLICATION_JSON);
        req.addParameter("limit", "0");
        String json = sendRequest(req, 200);
        String expectedJson = IOUtils.toString(new FileInputStream("src/test/resources/v1/nodes.json"));
        JSONAssert.assertEquals(expectedJson, json,
            new CustomComparator(JSONCompareMode.STRICT,
                // we need to exclude lastModifiedDate since it was just updated in the PUT method:
                new Customization("node[0].assetRecord.lastModifiedDate", (o1, o2) -> true)));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testPutNode() throws Exception {
        JAXBContext context = JAXBContext.newInstance(OnmsNodeList.class);
        Unmarshaller unmarshaller = context.createUnmarshaller();

        // Testing POST
        createNode();
        String url = "/nodes";

        // Testing GET Collection
        String xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0"));
        OnmsNodeList list = (OnmsNodeList)unmarshaller.unmarshal(new StringReader(xml));
        assertEquals(1, list.size());
        assertEquals("TestMachine0", list.get(0).getLabel());

        // Testing PUT
        url += "/1";
        sendPut(url, "sysContact=OpenNMS&assetRecord.manufacturer=Apple&assetRecord.operatingSystem=MacOSX Leopard", 204);

        // Testing GET Single Object to make sure that the parameters changed
        xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("<sysContact>OpenNMS</sysContact>"));        
        assertTrue(xml.contains("<operatingSystem>MacOSX Leopard</operatingSystem>"));        

        // Testing DELETE
        m_mockEventIpcManager.getEventAnticipator().reset();
        m_mockEventIpcManager.getEventAnticipator().anticipateEvent(new EventBuilder(EventConstants.DELETE_NODE_EVENT_UEI, "Test")
                                                                            .setNodeid(1)
                                                                            .getEvent());

        sendRequest(DELETE, url, 202);

        m_mockEventIpcManager.getEventAnticipator().waitForAnticipated(10000);
        m_mockEventIpcManager.getEventAnticipator().verifyAnticipated();
    }

    /**
     * updateNode must ignore provisioning-ownership fields while still applying ordinary ones.
     */
    @Test
    @JUnitTemporaryDatabase
    public void updateNodeCannotReassignForeignSource() throws Exception {
        createNode();
        setUser("lowpriv", new String[]{ "ROLE_REST" });
        sendPut("/nodes/1", "sysContact=LegitContact&foreignSource=AttackerReq&foreignId=999"
                + "&assetRecord.node.foreignSource=NestedReq", 204);
        final OnmsNode updated = m_nodeDao.get(1);
        assertNull("foreignSource must not be reassignable via updateNode", updated.getForeignSource());
        assertEquals("legitimate fields still update", "LegitContact", updated.getSysContact());
    }

    /**
     * The v1 sub-resources bind the raw request key, so a camelCase nested path reaches the
     * node. None of them may be a route to its protected properties or primary key.
     */
    @Test
    @JUnitTemporaryDatabase
    public void v1SubResourceUpdatesCannotReachNode() throws Exception {
        createSnmpInterface(); // node 1 + ipInterface 10.10.10.10 + snmpInterface 6
        final String service = "<service status=\"A\"><serviceType><name>ICMP</name></serviceType></service>";
        sendPost("/nodes/1/ipinterfaces/10.10.10.10/services", service, 201,
                "/nodes/1/ipinterfaces/10.10.10.10/services/ICMP");
        setUser("lowpriv", new String[]{ "ROLE_REST" });

        // each request carries one legitimate field, so a 204 shows the update ran and only the
        // protected properties were dropped
        final String attack = "&node.foreignSource=AttackerReq&node.id=999";
        sendPut("/nodes/1/ipinterfaces/10.10.10.10", "isManaged=U" + attack, 204);
        sendPut("/nodes/1/ipinterfaces/10.10.10.10/services/ICMP", "status=F" + attack, 204);
        sendPut("/nodes/1/snmpinterfaces/6", "ifAlias=legit" + attack, 204);

        final OnmsNode node = m_nodeDao.get(1);
        assertNotNull("the node must still exist under its original id", node);
        assertNull("foreignSource must not be reachable from a v1 sub-resource", node.getForeignSource());
        assertEquals("the node's primary key must not be overwritten", Integer.valueOf(1), node.getId());
    }

    /**
     * The asset record holds a back-reference to its node, so the asset endpoint must not be a
     * route to the node's protected properties.
     */
    @Test
    @JUnitTemporaryDatabase
    public void updateAssetRecordCannotReachNodeForeignSource() throws Exception {
        createNode();
        setUser("lowpriv", new String[]{ "ROLE_REST" });
        sendPut("/nodes/1/assetRecord", "description=LegitAsset&node.foreignSource=AttackerReq"
                + "&node.foreign_source=AttackerReq2", 204);
        assertTrue(sendRequest(GET, "/nodes/1/assetRecord", 200).contains("LegitAsset"));
        assertNull("node.foreignSource must not be settable via the asset endpoint",
                m_nodeDao.get(1).getForeignSource());
    }

    @Test
    @JUnitTemporaryDatabase
    public void testPutNodeAsset() throws Exception {
        createNode();
        sendPut("/nodes/1/assetRecord", "description=Right here, Right now", 204);
        String xml = sendRequest(GET, "/nodes/1/assetRecord", 200);
	    assertTrue(xml.contains("<description>Right here, Right now</description>"));
	    assertTrue(xml.matches(".*<id>\\d+</id>.*"));
    }

    /**
     * Asset credentials are write-only: they can be set over REST but never appear in responses.
     */
    @Test
    @JUnitTemporaryDatabase
    public void assetCredentialsAreWriteOnly() throws Exception {
        createNode();
        sendPut("/nodes/1/assetRecord", "password=secretPass&enable=secretEnable&snmpcommunity=secretComm", 204);

        final OnmsAssetRecord stored = m_assetRecordDao.findByNodeId(1);
        assertEquals("secretPass", stored.getPassword());
        assertEquals("secretEnable", stored.getEnable());
        assertEquals("secretComm", stored.getSnmpcommunity());

        assertCredentialsNotInResponses();

        // The asset editor sends an empty value to clear a write-only field.
        sendPut("/nodes/1/assetRecord", "password=", 204);
        assertEquals("", m_assetRecordDao.findByNodeId(1).getPassword());
        assertEquals("secretEnable", m_assetRecordDao.findByNodeId(1).getEnable());
    }

    /**
     * XML node input still binds asset credentials, although responses do not show them.
     */
    @Test
    @JUnitTemporaryDatabase
    public void assetCredentialsBindFromXml() throws Exception {
        final String node = "<node type=\"A\" label=\"TestMachine0\">"
                + "<location>Default</location>"
                + "<assetRecord><description>xmlAsset</description><password>secretPass</password>"
                + "<enable>secretEnable</enable><snmpcommunity>secretComm</snmpcommunity></assetRecord>"
                + "</node>";
        sendPost("/nodes", node, 201, "/nodes/1");

        final OnmsAssetRecord stored = m_assetRecordDao.findByNodeId(1);
        assertEquals("xmlAsset", stored.getDescription());
        assertEquals("secretPass", stored.getPassword());
        assertEquals("secretEnable", stored.getEnable());
        assertEquals("secretComm", stored.getSnmpcommunity());

        assertCredentialsNotInResponses();
    }

    private void assertCredentialsNotInResponses() throws Exception {
        for (final String url : new String[] { "/nodes/1/assetRecord", "/nodes/1", "/nodes" }) {
            final String xml = sendRequest(GET, url, 200);
            assertFalse(url + " leaks an asset credential in XML", xml.matches("(?s).*secret(Pass|Enable|Comm).*"));

            final MockHttpServletRequest req = createRequest(m_context, GET, url);
            req.addHeader("Accept", MediaType.APPLICATION_JSON);
            final String json = sendRequest(req, 200);
            assertFalse(url + " leaks an asset credential in JSON", json.matches("(?s).*secret(Pass|Enable|Comm).*"));
        }
    }

    /**
     * A filter or sort on a credential would let a caller find its value one character at a time.
     */
    @Test
    @JUnitTemporaryDatabase
    public void assetCredentialsCannotBeFilteredOrSorted() throws Exception {
        createNode();
        sendPut("/nodes/1/assetRecord", "password=secretPass", 204);

        sendRequest(GET, "/nodes", parseParamData("assetRecord.password=secretPass"), 400);
        sendRequest(GET, "/nodes", parseParamData("comparator=like&assetRecord.password=s%25"), 400);
        sendRequest(GET, "/nodes", parseParamData("assetRecord.enable=notnull"), 400);
        sendRequest(GET, "/nodes", parseParamData("orderBy=assetRecord.snmpcommunity"), 400);

        // Other asset fields can still be used.
        sendRequest(GET, "/nodes", parseParamData("assetRecord.description=null"), 200);
    }

    /**
     * Raw SQL in the 'query' parameter can read any column, so only an administrator can use it.
     */
    @Test
    @JUnitTemporaryDatabase
    public void rawSqlQueryRequiresAdmin() throws Exception {
        createNode();
        System.setProperty("org.opennms.web.rest.enableQuery", "true");
        try {
            setUser("lowpriv", new String[]{ "ROLE_REST" });
            sendRequest(GET, "/nodes", parseParamData(
                    "query={alias}.nodeid in (select nodeid from assets where password like 's%25')"), 403);

            setUser("admin", new String[]{ "ROLE_ADMIN" });
            sendRequest(GET, "/nodes", parseParamData("query={alias}.nodeid > 0"), 200);
        } finally {
            System.clearProperty("org.opennms.web.rest.enableQuery");
        }
    }

    @Test
    @JUnitTemporaryDatabase
    public void testLimits() throws Exception {
        JAXBContext context = JAXBContext.newInstance(OnmsNodeList.class);
        Unmarshaller unmarshaller = context.createUnmarshaller();

        // Testing POST
        for (m_nodeCounter = 0; m_nodeCounter < 20; m_nodeCounter++) {
            createNode();
        }
        String url = "/nodes";
        // Testing GET Collection
        Map<String,String> parameters = new HashMap<String,String>();
        parameters.put("limit", "10");
        parameters.put("orderBy", "id");
        String xml = sendRequest(GET, url, parameters, 200);
        assertTrue(xml, xml.contains("Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0"));
        Pattern p = Pattern.compile("<node [^>]*\\s*id=", Pattern.CASE_INSENSITIVE | Pattern.DOTALL | Pattern.MULTILINE);
        Matcher m = p.matcher(xml);
        int count = 0;
        while (m.find()) {
            count++;
        }
        assertEquals("should get 10 nodes back", 10, count);

        // Validate object by unmarshalling
        OnmsNodeList list = (OnmsNodeList)unmarshaller.unmarshal(new StringReader(xml));
        assertEquals(Integer.valueOf(10), list.getCount());
        assertEquals(10, list.size());
        assertEquals(Integer.valueOf(20), list.getTotalCount());
        int i = 0;
        Set<OnmsNode> sortedNodes = new TreeSet<OnmsNode>(new Comparator<OnmsNode>() {
            @Override
            public int compare(OnmsNode o1, OnmsNode o2) {
                if (o1 == null && o2 == null) {
                    return 0;
                } else if (o1 == null) {
                    return 1;
                } else if (o2 == null) {
                    return -1;
                } else {
                    if (o1.getId() == null) {
                        throw new IllegalStateException("Null ID on node: " + o1.toString());
                    }
                    return o1.getId().compareTo(o2.getId());
                }
            }
        });
        // Sort the nodes by ID
        sortedNodes.addAll(list.getObjects());
        for (OnmsNode node : sortedNodes) {
            assertEquals(node.toString(), "TestMachine" + i++, node.getLabel());
        }
    }

    @Test
    @JUnitTemporaryDatabase
    public void testIpInterface() throws Exception {
        createIpInterface();
        String url = "/nodes/1/ipinterfaces";
        String xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("<ipAddress>10.10.10.10</ipAddress>"));
        url += "/10.10.10.10";
        sendPut(url, "isManaged=U", 204);
        xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("isManaged=\"U\""));

        m_mockEventIpcManager.getEventAnticipator().reset();
        m_mockEventIpcManager.getEventAnticipator().anticipateEvent(new EventBuilder(EventConstants.DELETE_INTERFACE_EVENT_UEI, "Test")
                                                                            .setNodeid(1)
                                                                            .setInterface(InetAddressUtils.addr("10.10.10.10"))
                                                                            .getEvent());

        sendRequest(DELETE, url, 202);

        m_mockEventIpcManager.getEventAnticipator().waitForAnticipated(10000);
        m_mockEventIpcManager.getEventAnticipator().verifyAnticipated();
    }
    
    @Test
    @JUnitTemporaryDatabase
    public void testIpInterfaceJson() throws Exception {
        createIpInterface();
        String url = "/nodes/1/ipinterfaces";

        final MockHttpServletRequest req = createRequest(m_context, GET, url);
        req.addHeader("Accept", MediaType.APPLICATION_JSON);
        req.addParameter("limit", "0");
        final String json = sendRequest(req, 200);
        assertNotNull(json);
        assertFalse(json.contains("The Owner"));
        JSONObject jo = new JSONObject(json);
        JSONArray ja = jo.getJSONArray("ipInterface");
        assertEquals(1, ja.length());
        jo = ja.getJSONObject(0);
        assertTrue(jo.isNull("ifIndex"));
        assertEquals("10.10.10.10", jo.getString("ipAddress"));
        assertEquals(1, jo.getInt("nodeId"));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testIpInterfaceLimit() throws Exception{
        createTwoIpInterface();
        final String url = "/nodes/1/ipinterfaces";
        String xml = sendRequest(GET, url, parseParamData("limit=1"), 200);
        assertTrue(xml.contains("count=\"1\""));
        
        sendPut(url + "/10.10.10.10", "isManaged=U", 204);
        xml = sendRequest(GET, url + "/10.10.10.10", 200);
        assertTrue(xml.contains("isManaged=\"U\""));

        m_mockEventIpcManager.getEventAnticipator().reset();
        m_mockEventIpcManager.getEventAnticipator().anticipateEvent(new EventBuilder(EventConstants.DELETE_INTERFACE_EVENT_UEI, "Test")
                                                                            .setNodeid(1)
                                                                            .setInterface(InetAddressUtils.addr("10.10.10.10"))
                                                                            .getEvent());

        sendRequest(DELETE, url + "/10.10.10.10", 202);

        m_mockEventIpcManager.getEventAnticipator().waitForAnticipated(10000);
        m_mockEventIpcManager.getEventAnticipator().verifyAnticipated();
    }
    
    @Test
    @JUnitTemporaryDatabase
    public void testIpInterfaceByIpAddress() throws Exception{
        createTwoIpInterface();
        String url = "/nodes/1/ipinterfaces";
        String xml = sendRequest(GET, url, parseParamData("ipAddress=11&comparator=contains"), 200);
        assertTrue(xml.contains("count=\"1\""));
        
    }
    
    @Test
    @JUnitTemporaryDatabase
    public void testIpInterfaceIpLikeFilter() throws Exception{
        createTwoIpInterface();
        String url = "/nodes/1/ipinterfaces";
        String xml = sendRequest(GET, url, parseParamData("ipAddr=*.*.*.11&comparator=iplike"), 200);
        assertTrue(xml.contains("count=\"1\""));

        // The iplike comparator accepts only a column name as the parameter name.
        sendRequest(GET, url, parseParamData("lower(ipAddr)=*.*.*.11&comparator=iplike"), 400);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testSnmpInterface() throws Exception {
        createSnmpInterface();
        String url = "/nodes/1/snmpinterfaces";
        String xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("ifIndex=\"6\""));
        url += "/6";
        sendPut(url, "ifName=eth0", 204);
        xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("<ifName>eth0</ifName>"));
        sendRequest(DELETE, url, 204);
        sendRequest(GET, url, 404);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testSnmpInterfaceJson() throws Exception {
        createSnmpInterface();
        String url = "/nodes/1/snmpinterfaces";

        final MockHttpServletRequest req = createRequest(m_context, GET, url);
        req.addHeader("Accept", MediaType.APPLICATION_JSON);
        req.addParameter("limit", "0");
        final String json = sendRequest(req, 200);
        assertNotNull(json);
        assertFalse(json.contains("The Owner"));

        JSONObject jo = new JSONObject(json);
        final JSONArray ja = jo.getJSONArray("snmpInterface");
        assertEquals(1, ja.length());
        jo = ja.getJSONObject(0);
        assertEquals(6, jo.getInt("ifIndex"));
        assertEquals(1, jo.getInt("ifOperStatus"));
        assertEquals("en1", jo.getString("ifDescr"));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testMonitoredService() throws Exception {
        createService();
        String url = "/nodes/1/ipinterfaces/10.10.10.10/services";
        String xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("<name>ICMP</name>"));
        url += "/ICMP";
        sendPut(url, "status=A", 204);
        xml = sendRequest(GET, url, 200);
        assertTrue(xml.contains("status=\"A\""));

        m_mockEventIpcManager.getEventAnticipator().reset();
        m_mockEventIpcManager.getEventAnticipator().anticipateEvent(new EventBuilder(EventConstants.DELETE_SERVICE_EVENT_UEI, "Test")
                                                                            .setNodeid(1)
                                                                            .setInterface(InetAddressUtils.addr("10.10.10.10"))
                                                                            .setService("ICMP")
                                                                            .getEvent());

        sendRequest(DELETE, url, 202);

        m_mockEventIpcManager.getEventAnticipator().waitForAnticipated(10000);
        m_mockEventIpcManager.getEventAnticipator().verifyAnticipated();
    }

    @Test
    @JUnitTemporaryDatabase
    public void testMonitoredServiceJson() throws Exception {
        createIpInterface();

        // CREATE
        String service = "{\n" +
                "  \"source\":\"P\",\n" +
                "  \"status\":\"N\",\n" +
                "  \"notify\":\"Y\",\n" +
                "  \"serviceType\": {\n" +
                "    \"name\":\"ICMP\"\n" +
                "  }\n" +
                "}";
        String url = "/nodes/1/ipinterfaces/10.10.10.10/services";
        MockHttpServletRequest req = createRequest(m_context, POST, url);
        req.addHeader("Accept", MediaType.APPLICATION_JSON);
        req.setContent(service.getBytes());
        req.setContentType(MediaType.APPLICATION_JSON);
        sendRequest(req, 201);


        // READ
        req = createRequest(m_context, GET, url);
        req.addHeader("Accept", MediaType.APPLICATION_JSON);
        req.addParameter("limit", "0");
        final String json = sendRequest(req, 200);
        assertNotNull(json);

        JSONObject jo = new JSONObject(json);
        final JSONArray ja = jo.getJSONArray("service");
        assertEquals(1, ja.length());
        jo = ja.getJSONObject(0);
        assertEquals("P", jo.getString("source"));
        assertEquals("N", jo.getString("status"));
        assertEquals("Y", jo.getString("notify"));
    }

    @Test
    @Transactional
    @JUnitTemporaryDatabase
    public void testCategory() throws Exception {
        createNode();

        String xml = sendRequest(GET, "/nodes/1/categories", 200);
        assertFalse(xml.contains("name=\"Routers\""));

        // add category to node 
        sendRequest(POST, "/nodes/1/categories/Routers", 201);
        xml = sendRequest(GET, "/nodes/1/categories", 200);
        assertTrue(xml.contains("name=\"Routers\""));
        
        // add category to node (again)
        sendRequest(POST, "/nodes/1/categories/Routers", 400); // should fail
        
        // change category description via PUT to categories path
        sendPut("/categories/Routers", "description=My Equipment", 204);
        xml = sendRequest(GET, "/nodes/1/categories/Routers", 200);
        assertTrue(xml.contains("<description>My Equipment</description>"));

        // Change category description via PUT to node path
        sendPut("/nodes/1/categories/Routers", "description=My Equipment UPDATED", 204);
        xml = sendRequest(GET, "/nodes/1/categories/Routers", 200);
        assertTrue(xml.contains("<description>My Equipment UPDATED</description>"));

        // cleanup up...
        sendRequest(DELETE, "/nodes/1/categories/Routers", 204);
        sendRequest(GET, "/nodes/1/categories/Routers", 404); // verify...
        
        // ... ensure that category is not deleted, only association is removed
        xml = sendRequest(GET, "/categories/Routers", 200);
        assertNotNull(xml);
        assertTrue(xml.contains("<description>My Equipment UPDATED</description>"));
        assertTrue(xml.contains("name=\"Routers\""));
        
        // try backwards compatibility
        sendPost("/nodes/1/categories/", JaxbUtils.marshal(new OnmsCategory("Routers")), 201, "/nodes/1/categories/Routers");
        xml = sendRequest(GET, "/nodes/1/categories/Routers", 200);
        assertTrue(xml.contains("<description>My Equipment UPDATED</description>"));
        
        // and clean up again
        sendRequest(DELETE, "/nodes/1/categories/Routers", 204);
    }

    /** The surveillance categories page edits membership through these routes; daemons rely on the event. */
    @Test
    @Transactional
    @JUnitTemporaryDatabase
    public void testCategoryMembershipChangesSendEvents() throws Exception {
        createNode();
        m_nodeCounter++;
        createNode();
        sendPost("/categories", JaxbUtils.marshal(new OnmsCategory("EventCat")), 201, "/categories/EventCat");

        expectMembershipEvents(1);
        sendRequest(PUT, "/categories/EventCat/nodes/1", 201);
        verifyMembershipEvents(EventConstants.PARM_CATEGORIES_ADDED);

        expectMembershipEvents(1);
        sendRequest(DELETE, "/categories/EventCat/nodes/1", 204);
        verifyMembershipEvents(EventConstants.PARM_CATEGORIES_DELETED);

        sendRequest(PUT, "/categories/EventCat/nodes/1", 201);
        sendRequest(PUT, "/categories/EventCat/nodes/2", 201);
        expectMembershipEvents(1, 2);
        sendRequest(DELETE, "/categories/EventCat", 204);
        verifyMembershipEvents(EventConstants.PARM_CATEGORIES_DELETED);
    }

    private void expectMembershipEvents(final int... nodeIds) {
        m_mockEventIpcManager.getEventAnticipator().reset();
        for (final int nodeId : nodeIds) {
            m_mockEventIpcManager.getEventAnticipator().anticipateEvent(new EventBuilder(EventConstants.NODE_CATEGORY_MEMBERSHIP_CHANGED_EVENT_UEI, "Test")
                    .setNodeid(nodeId)
                    .getEvent());
        }
    }

    private void verifyMembershipEvents(final String parm) {
        m_mockEventIpcManager.getEventAnticipator().waitForAnticipated(10000);
        m_mockEventIpcManager.getEventAnticipator().verifyAnticipated();
        for (final Event e : m_mockEventIpcManager.getEventAnticipator().getAnticipatedEventsReceived()) {
            assertEquals("EventCat", e.getParm(parm).getValue().getContent());
        }
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodeComboQuery() throws Exception {
        String url = "/nodes";
        MockHttpServletRequest request = createRequest(m_context, GET, url);
        request.addParameter("_dc", "1235761409572");
        request.addParameter("start", "0");
        request.addParameter("limit", "10");
        request.addParameter("query", "hell");
        sendRequest(request, 200);
    }

    @Test
    @JUnitTemporaryDatabase
    public void testIPhoneNodeSearch() throws Exception {
        createIpInterface();
        String url = "/nodes";
        String xml = sendRequest(GET, url, parseParamData("comparator=ilike&match=any&label=1%25&ipInterface.ipAddress=1%25&ipInterface.ipHostName=1%25"), 200);
        System.err.println("XXXX> " + xml);
        assertXpathMatches(xml, "//node[@type='A' and @id='1' and @label='TestMachine0']");
        assertTrue(xml, xml.contains("count=\"1\""));
        assertTrue(xml, xml.contains("totalCount=\"1\""));

        xml = sendRequest(GET, url, parseParamData("comparator=ilike&match=any&label=8%25&ipInterface.ipAddress=8%25&ipInterface.ipHostName=8%25"), 200);
        // Make sure that there were no matches
        assertTrue(xml, xml.contains("totalCount=\"0\""));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testNodeWithoutHardwareInventory() throws Exception {
        createIpInterface();
        sendRequest(GET, "/nodes/1/hardwareInventory", 404); // node doesn't have a root entity
    }

    @Test
    @JUnitTemporaryDatabase
    public void testHardwareInventory() throws Exception {
        // Try to fetch inventory on a non-existent node
        sendRequest(GET, "/nodes/1000000/hardwareInventory", 400);

        createIpInterface();
        byte[] encoded = Files.readAllBytes(Paths.get("src/test/resources/hardware-inventory.xml"));
        String entity = new String(encoded, StandardCharsets.UTF_8);
        sendPost("/nodes/1/hardwareInventory", entity, 204, null);
        String xml = sendRequest(GET, "/nodes/1/hardwareInventory", 200);
        assertTrue(xml, xml.contains("Cisco 7206VXR, 6-slot chassis"));

        xml = sendRequest(GET, "/nodes/1/hardwareInventory/42", 200);
        assertTrue(xml, xml.contains("Cisco 7200 AC Power Supply"));

        Map<String, String> params = new HashMap<String,String>();
        params.put("entPhysicalSerialNum", "123456789");
        params.put("ceExtProcessorRam", "256MB");
        sendRequest(PUT, "/nodes/1/hardwareInventory/9", params, 204);
        xml = sendRequest(GET, "/nodes/1/hardwareInventory/9", 200);
        assertTrue(xml, xml.contains("<entPhysicalSerialNum>123456789</entPhysicalSerialNum>"));
        assertTrue(xml, xml.contains("value=\"256MB\""));

        sendPost("/nodes/1/hardwareInventory/9", "<hwEntity entPhysicalIndex=\"200\"><entPhysicalName>Sample1</entPhysicalName></hwEntity>", 204, null);
        sendPost("/nodes/1/hardwareInventory/9", "<hwEntity entPhysicalIndex=\"17\"><entPhysicalName>Sample2</entPhysicalName></hwEntity>", 204, null);
        xml = sendRequest(GET, "/nodes/1/hardwareInventory/9", 200);
        assertTrue(xml, xml.contains("Sample1"));
        assertTrue(xml, xml.contains("Sample2"));

        sendRequest(DELETE, "/nodes/1/hardwareInventory/9", 204);
        sendRequest(GET, "/nodes/1/hardwareInventory/9", 404);
    }

    @Override
    protected void createNode() throws Exception {
        String node = "<node type=\"A\" label=\"TestMachine" + m_nodeCounter + "\">" +
        "<labelSource>H</labelSource>" +
        "<sysContact>The Owner</sysContact>" +
        "<sysDescription>" +
        "Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0: Mon Jun  9 19:30:53 PDT 2008; root:xnu-1228.5.20~1/RELEASE_I386 i386" +
        "</sysDescription>" +
        "<sysLocation>DevJam</sysLocation>" +
        "<sysName>TestMachine" + m_nodeCounter + "</sysName>" +
        "<sysObjectId>.1.3.6.1.4.1.8072.3.2.255</sysObjectId>" +
        // Add some constant values for these timestamps
        "<createTime>2011-09-24T07:12:46.421-04:00</createTime>" +
        "<lastCapsdPoll>2011-09-24T07:12:46.421-04:00</lastCapsdPoll>" +
        "</node>";

        HttpServletResponse response = sendPost("/nodes", node, 201, null);

        // Set the asset record's lastModifiedDate to a constant value as well
        String newNodeLocation = response.getHeader("Location");
        String nodeId = newNodeLocation.substring(newNodeLocation.lastIndexOf("/"));
        sendPut("/nodes" + nodeId + "/assetRecord", "lastModifiedDate=2011-09-24T07:12:46.421-04:00", 204);
    }

    @Override
    protected void createIpInterface() throws Exception {
        createNode();
        String ipInterface = "<ipInterface isManaged=\"M\" snmpPrimary=\"P\">" +
        "<ipAddress>10.10.10.10</ipAddress>" +
        "<hostName>TestMachine" + m_nodeCounter + "</hostName>" +
        "</ipInterface>";
        sendPost("/nodes/1/ipinterfaces", ipInterface, 201, "/nodes/1/ipinterfaces/10.10.10.10");
    }
    
    
    protected void createTwoIpInterface() throws Exception {
        createNode();
        String ipInterface = "<ipInterface isManaged=\"M\" snmpPrimary=\"P\">" +
        "<ipAddress>10.10.10.10</ipAddress>" +
        "<hostName>TestMachine" + m_nodeCounter + "</hostName>" +
        "</ipInterface>";
        sendPost("/nodes/1/ipinterfaces", ipInterface, 201, "/nodes/1/ipinterfaces/10.10.10.10");
        
        String ipInterface2 = "<ipInterface isManaged=\"M\" snmpPrimary=\"P\">" +
        "<ipAddress>10.10.10.11</ipAddress>" +
        "<hostName>TestMachine" + (m_nodeCounter + 1) + "</hostName>" +
        "</ipInterface>";
        sendPost("/nodes/1/ipinterfaces", ipInterface2, 201, "/nodes/1/ipinterfaces/10.10.10.11");
        
    }

}
