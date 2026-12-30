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

import java.util.List;

import javax.sql.DataSource;
import javax.ws.rs.core.MediaType;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;

/**
 * The ifIndex values that v1 accepts for an SNMP interface. Not {@code @Transactional}: each request
 * commits, as in production, and the database shows what it stored.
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
public class NodeSnmpInterfaceIfIndexIT extends AbstractSpringJerseyRestTestCase {

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private DataSource m_dataSource;

    private int m_node1;

    public NodeSnmpInterfaceIfIndexIT() {
        super(CXF_REST_V1_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_node1 = m_databasePopulator.getNode1().getId();
    }

    @After
    public void resetDatabase() {
        m_databasePopulator.resetDatabase();
    }

    @Test
    public void testPostRefusesANegativeIfIndex() throws Exception {
        assertPostRefused("<snmpInterface ifIndex=\"-1\"/>", "SNMP Interface's ifIndex must be 0 or greater: -1");
        assertPostRefused("<snmpInterface ifIndex=\"-100\"/>", "SNMP Interface's ifIndex must be 0 or greater: -100");
    }

    @Test
    public void testPostRefusesAMissingIfIndex() throws Exception {
        assertPostRefused("<snmpInterface><ifName>eth9</ifName></snmpInterface>", "SNMP Interface's ifIndex cannot be null");
    }

    @Test
    public void testPostAcceptsZeroAndGreater() throws Exception {
        sendPost(snmpInterfaces(), "<snmpInterface ifIndex=\"0\"/>", 201);
        sendPost(snmpInterfaces(), "<snmpInterface ifIndex=\"77\"/>", 201);
        assertIfIndexes(0, 1, 2, 3, 4, 77);
    }

    @Test
    public void testPutRefusesANegativeIfIndex() throws Exception {
        final String message = "SNMP Interface's ifIndex must be 0 or greater: -5";
        assertPutRefused(snmpInterfaces() + "/2", "ifIndex=-5", message);
        assertPutRefused(ipInterface(), "ifIndex=-5", message);
        assertPutRefused(ipInterface(), "snmpInterface.ifIndex=-5", message);
    }

    @Test
    public void testRefusedPutChangesNothing() throws Exception {
        assertPutRefused(snmpInterfaces() + "/2", "ifAlias=changed&ifIndex=-5", "SNMP Interface's ifIndex must be 0 or greater: -5");
        assertEquals("if2 ifAlias value", new JdbcTemplate(m_dataSource).queryForObject(
                "SELECT snmpifalias FROM snmpinterface WHERE nodeid = ? AND snmpifindex = 2", String.class, m_node1));
    }

    @Test
    public void testPutAcceptsZeroAndGreater() throws Exception {
        sendPut(snmpInterfaces() + "/3", "ifIndex=33", 204);
        assertIfIndexes(1, 2, 4, 33);
        sendPut(ipInterface(), "ifIndex=0", 204);
        assertIfIndexes(0, 1, 4, 33);
    }

    @Test
    public void testReadAndDeleteAStoredNegativeIfIndex() throws Exception {
        // Capsd, removed in 16.0, stored -100 for an address that was not in the ifTable
        new JdbcTemplate(m_dataSource).update("INSERT INTO snmpinterface (id, nodeid, snmpifindex) VALUES (nextval('opennmsnxtid'), ?, -100)", m_node1);
        assertIfIndexes(-100, 1, 2, 3, 4);

        sendRequest(GET, snmpInterfaces() + "/-100", 200);
        sendRequest(DELETE, snmpInterfaces() + "/-100", 204);
        assertIfIndexes(1, 2, 3, 4);
    }

    private String snmpInterfaces() {
        return "/nodes/" + m_node1 + "/snmpinterfaces";
    }

    /** The interface of ifIndex 2. */
    private String ipInterface() {
        return "/nodes/" + m_node1 + "/ipinterfaces/192.168.1.2";
    }

    private void assertPostRefused(final String snmpInterface, final String message) throws Exception {
        assertEquals(message, sendData(POST, MediaType.APPLICATION_XML, snmpInterfaces(), snmpInterface, 400).getContentAsString());
        assertIfIndexes(1, 2, 3, 4);
    }

    private void assertPutRefused(final String url, final String params, final String message) throws Exception {
        assertEquals(message, sendData(PUT, MediaType.APPLICATION_FORM_URLENCODED, url, params, 400).getContentAsString());
        assertIfIndexes(1, 2, 3, 4);
    }

    private void assertIfIndexes(final Integer... ifIndexes) {
        assertEquals(List.of(ifIndexes), new JdbcTemplate(m_dataSource).queryForList(
                "SELECT snmpifindex FROM snmpinterface WHERE nodeid = ? ORDER BY snmpifindex", Integer.class, m_node1));
    }
}
