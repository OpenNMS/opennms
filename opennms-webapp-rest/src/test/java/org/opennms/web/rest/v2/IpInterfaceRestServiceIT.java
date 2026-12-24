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

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;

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
public class IpInterfaceRestServiceIT extends AbstractSpringJerseyRestTestCase {
    private static final Logger LOG = LoggerFactory.getLogger(IpInterfaceRestServiceIT.class);

    public IpInterfaceRestServiceIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
    }

    @Test
    // the pl/pgsql iplike is the one that rejects a bare IPv6 literal, so force
    // it: the exact-match assertions below would pass vacuously otherwise
    @JUnitTemporaryDatabase(plpgsqlIplike = true)
    public void testFiqlSearch() throws Exception {
        // Add a node with an IP interface
        createNode(201);
        createIpInterface();
        sendPost("/nodes/1/ipinterfaces", "<ipInterface isManaged=\"M\" snmpPrimary=\"N\">" +
                "<ipAddress>fe80::1</ipAddress>" +
                "<hostName>TestMachineV6</hostName>" +
                "<ipStatus>1</ipStatus>" +
                "</ipInterface>", 201);

        String url = "/ipinterfaces";

        LOG.warn(sendRequest(GET, url, parseParamData("_s=node.label==*1"), 200));
        assertEquals(2, new JSONObject(sendRequest(GET, url, parseParamData("_s=snmpPrimary==P,snmpPrimary==N"), 200)).getInt("count"));

        // literal addresses keep InetAddress equality: IPv6 must still match
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==10.10.10.10"), 200)).getInt("count"));
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==fe80::1"), 200)).getInt("count"));
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress!=10.10.10.10"), 200)).getInt("count"));
        sendRequest(GET, url, parseParamData("_s=ipAddress==10.10.10.11"), 204);

        // wildcards go through iplike, so a partial address can be searched
        // without a hostname
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==10.10.10.*"), 200)).getInt("count"));
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==10.10.*.*"), 200)).getInt("count"));
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==10.10.10.*,ipHostName==*nomatch*"), 200)).getInt("count"));
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress!=10.10.*.*"), 200)).getInt("count"));
        sendRequest(GET, url, parseParamData("_s=ipAddress==10.10.11.*"), 204);

        // the ordering operators compare the stored text of a literal
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress=ge=10.10.10.10;ipAddress=lt=11.0.0.0"), 200)).getInt("count"));
        sendRequest(GET, url, parseParamData("_s=ipAddress=gt=10.10.10.10;ipAddress=le=11.0.0.0"), 204);
    }

    /**
     * A literal address with a scope matches only that scope, and one without matches every scope; a
     * pattern still goes through IPLIKE.
     * The scope's '%' is FIQL-encoded (%25) and the query string encodes it again (%2525).
     */
    @Test
    @JUnitTemporaryDatabase(plpgsqlIplike = true)
    public void testFiqlSearchByScopedIpv6() throws Exception {
        // Not createNode(): its expected id counts the nodes of earlier tests, but each test has a fresh database.
        sendPost("/nodes", "<node type=\"A\" label=\"ScopedMachine\"><location>Default</location></node>", 201);
        for (final String scope : new String[] { "5", "6" }) {
            sendPost("/nodes/1/ipinterfaces", "<ipInterface isManaged=\"M\" snmpPrimary=\"N\">" +
                    "<ipAddress>fe80::aaaa:bbbb:cccc:dddd%" + scope + "</ipAddress>" +
                    "<ipStatus>1</ipStatus>" +
                    "</ipInterface>", 201);
        }
        final String url = "/ipinterfaces";

        final JSONObject scoped = new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==fe80::aaaa:bbbb:cccc:dddd%25255"), 200));
        assertEquals(1, scoped.getInt("count"));
        assertEquals("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5", scoped.getJSONArray("ipInterface").getJSONObject(0).getString("ipAddress"));
        sendRequest(GET, url, parseParamData("_s=ipAddress==fe80::aaaa:bbbb:cccc:dddd%25257"), 204);
        assertEquals(2, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==fe80::aaaa:bbbb:cccc:dddd"), 200)).getInt("count"));
        sendRequest(GET, url, parseParamData("_s=ipAddress!=fe80::aaaa:bbbb:cccc:dddd"), 204);
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress!=fe80::aaaa:bbbb:cccc:dddd%25255"), 200)).getInt("count"));

        assertEquals(2, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==fe80:*:*:*:*:*:*:dddd"), 200)).getInt("count"));
        assertEquals(1, new JSONObject(sendRequest(GET, url, parseParamData("_s=ipAddress==fe80:*:*:*:*:*:*:dddd%25256"), 200)).getInt("count"));
    }

    @Test
    @JUnitTemporaryDatabase
    public void testAllEndPoints() throws Exception {
        sendPost("/monitoringLocations", "<location location-name=\"location1\" monitoring-area=\"location1\" priority=\"1\"/>", 201);
        String node1 = "<node type=\"A\" label=\"TestMachine1\" foreignSource=\"JUnit\" foreignId=\"TestMachine1\">" +
                "<location>location1</location>" +
                "<labelSource>H</labelSource>" +
                "<sysContact>The Owner</sysContact>" +
                "<sysDescription>" +
                "Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0: Mon Jun  9 19:30:53 PDT 2008; root:xnu-1228.5.20~1/RELEASE_I386 i386" +
                "</sysDescription>" +
                "<sysLocation>DevJam</sysLocation>" +
                "<sysName>TestMachine1</sysName>" +
                "<sysObjectId>.1.3.6.1.4.1.8072.3.2.255</sysObjectId>" +
                "</node>";
        sendPost("/nodes", node1, 201);

        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces", 204));
        LOG.warn(sendRequest(GET, "/nodes/1/ipinterfaces/10.10.10.10", 404));
        LOG.warn(sendRequest(GET, "/ipinterfaces", 204));
        LOG.warn(sendRequest(GET, "/ipinterfaces/10.10.10.10", 404));

        String ipInterface1 = "<ipInterface snmpPrimary=\"P\">" +
                "<ipAddress>10.10.10.10</ipAddress>" +
                "<nodeId>1</nodeId>" +
                "<hostName>TestMachine1</hostName>" +
                "</ipInterface>";
        sendPost("/nodes/1/ipinterfaces", ipInterface1, 201);
        LOG.warn(sendRequest(GET, "/ipinterfaces", 200));
        LOG.warn(sendRequest(GET, "/ipinterfaces/10.10.10.10", 200)); // By IP Address

        // add another node in a different location with a duplicate IP
        sendPost("/monitoringLocations", "<location location-name=\"location2\" monitoring-area=\"location2\" priority=\"1\"/>", 201);
        String node2 = "<node type=\"A\" label=\"TestMachine2\" foreignSource=\"JUnit\" foreignId=\"TestMachine2\">" +
                "<location>location2</location>" +
                "<labelSource>H</labelSource>" +
                "<sysContact>The Owner</sysContact>" +
                "<sysDescription>" +
                "Darwin TestMachine 9.4.0 Darwin Kernel Version 9.4.0: Mon Jun  9 19:30:53 PDT 2008; root:xnu-1228.5.20~1/RELEASE_I386 i386" +
                "</sysDescription>" +
                "<sysLocation>DevJam</sysLocation>" +
                "<sysName>TestMachine1</sysName>" +
                "<sysObjectId>.1.3.6.1.4.1.8072.3.2.255</sysObjectId>" +
                "</node>";
        sendPost("/nodes", node2, 201);

        String ipInterface2 = "<ipInterface snmpPrimary=\"P\">" +
                "<ipAddress>10.10.10.10</ipAddress>" +
                "<nodeId>2</nodeId>" +
                "<hostName>TestMachine2</hostName>" +
                "</ipInterface>";
        sendPost("/nodes/2/ipinterfaces", ipInterface2, 201);
        LOG.warn(sendRequest(GET, "/ipinterfaces", 200));

        // By IP address should fail if more than one interface maches, use the query format instead
        LOG.warn(sendRequest(GET, "/ipinterfaces/10.10.10.10", 400));

        final String jsonResponse = sendRequest(GET, "/ipinterfaces", parseParamData("_s=ipAddress==10.10.10.10"), 200);
        final JSONObject response = new org.json.JSONObject(jsonResponse);
        assertEquals(2, response.getInt("count"));
    }
}