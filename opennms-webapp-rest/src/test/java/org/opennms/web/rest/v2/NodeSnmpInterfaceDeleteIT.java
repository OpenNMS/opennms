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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.hibernate.SessionFactory;
import org.json.JSONObject;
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
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Delete on v2 {@code /nodes/{nodeCriteria}/snmpinterfaces}. The database, not Hibernate, unlinks the IP
 * interfaces of a deleted SNMP interface. So this test is not {@code @Transactional}: each request gets its
 * own session and commits, as in production.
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
public class NodeSnmpInterfaceDeleteIT extends AbstractSpringJerseyRestTestCase {

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private SessionFactory m_sessionFactory;

    private int m_node1;

    public NodeSnmpInterfaceDeleteIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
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
    public void testDeleteKeepsTheIpInterfaces() throws Exception {
        assertLinked("192.168.1.1");
        sendRequest(DELETE, url(1), 204);
        assertDeleted(1, 2, "192.168.1.1");
    }

    @Test
    public void testBulkDeleteKeepsTheIpInterfaces() throws Exception {
        assertLinked("192.168.1.2");
        sendRequest(DELETE, "/nodes/" + m_node1 + "/snmpinterfaces", parseParamData("_s=ifIndex==2"), 204);
        assertDeleted(2, 1, "192.168.1.2");
    }

    @Test
    public void testDeleteUnknownIfIndex() throws Exception {
        sendRequest(DELETE, url(999), 404);
    }

    private String url(final int ifIndex) {
        return "/nodes/" + m_node1 + "/snmpinterfaces/" + ifIndex;
    }

    private JSONObject getIpInterface(final String address) throws Exception {
        return new JSONObject(sendRequest(GET, "/nodes/" + m_node1 + "/ipinterfaces/" + address, 200));
    }

    /** Also checks that no request can join a session or transaction of this test. */
    private void assertLinked(final String address) throws Exception {
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertFalse(TransactionSynchronizationManager.hasResource(m_sessionFactory));
        // isNull() is also true for a missing key, so check the link is there before the delete
        assertFalse(getIpInterface(address).isNull("snmpInterface"));
    }

    private void assertDeleted(final int deleted, final int kept, final String address) throws Exception {
        sendRequest(GET, url(deleted), 404);
        sendRequest(GET, url(kept), 200);
        assertTrue(getIpInterface(address).isNull("snmpInterface"));
    }
}
