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
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.core.utils.InetAddressUtils;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.netmgt.dao.mock.MockEventIpcManager;
import org.opennms.netmgt.events.api.EventConstants;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.PrimaryType;
import org.opennms.netmgt.xml.event.Event;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The v1 {@code /rest/nodes/{nodeCriteria}/ipinterfaces/{ipAddress}} endpoints match the address and its
 * IPv6 scope exactly. Node 1 carries the populator's {@code fe80::aaaa:bbbb:cccc:dddd%5} and, added here,
 * the same link-local address on scope 6 with an HTTP service.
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
@Transactional
public class OnmsIpInterfaceScopeIT extends AbstractSpringJerseyRestTestCase {

    private static final String SCOPE5 = "fe80::aaaa:bbbb:cccc:dddd%255";
    private static final String SCOPE6 = "fe80::aaaa:bbbb:cccc:dddd%256";

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private TransactionTemplate m_transactionTemplate;

    @Autowired
    private MockEventIpcManager m_mockEventIpcManager;

    private int m_nodeId;

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_nodeId = m_databasePopulator.getNode1().getId();
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_nodeId);
            final OnmsIpInterface twin = new OnmsIpInterface("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6", node);
            twin.setIpHostName("scope6");
            twin.setIsManaged("M");
            twin.setIsSnmpPrimary(PrimaryType.NOT_ELIGIBLE);
            m_databasePopulator.getIpInterfaceDao().save(twin);
            final OnmsMonitoredService http = new OnmsMonitoredService(twin, m_databasePopulator.getServiceTypeDao().findByName("HTTP"));
            http.setStatus("A");
            twin.addMonitoredService(http);
            m_databasePopulator.getMonitoredServiceDao().save(http);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
        m_mockEventIpcManager.getEventAnticipator().reset();
    }

    private String url(final Object node, final String ipAddress) {
        return "/nodes/" + node + "/ipinterfaces/" + ipAddress;
    }

    @Test
    public void testV1ScopeSelectsInterface() throws Exception {
        assertTrue(sendRequest(GET, url(m_nodeId, SCOPE6), 200).contains("scope6"));
        assertFalse(sendRequest(GET, url(m_nodeId, SCOPE5), 200).contains("scope6"));
    }

    @Test
    public void testV1UnscopedAmbiguousNamesTheScopes() throws Exception {
        final String body = sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd"), 404);
        assertTrue(body, body.contains("dddd%5") && body.contains("dddd%6"));
    }

    @Test
    public void testV1UnscopedMatchesTheOnlyScopedInterface() throws Exception {
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_nodeId);
            final OnmsIpInterface twin = node.getIpInterfaces().stream()
                    .filter(i -> "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6".equals(InetAddressUtils.str(i.getIpAddress()))).findFirst().orElseThrow();
            node.getIpInterfaces().remove(twin);
            m_databasePopulator.getIpInterfaceDao().delete(twin);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
        m_mockEventIpcManager.getEventAnticipator().reset();

        assertTrue(sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd"), 200).contains("dddd%5"));
        sendRequest(DELETE, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd"), 202);
        final List<Event> events = m_mockEventIpcManager.getEventAnticipator().getUnanticipatedEvents();
        assertEquals(1, events.size());
        assertEquals("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5", events.get(0).getInterface());
    }

    @Test
    public void testV1MalformedBeforeUnknownNode() throws Exception {
        final String body = sendRequest(GET, url(99999, "not-an-ip"), 400);
        assertTrue(body, body.contains("not-an-ip"));
        assertFalse(body, body.contains("99999"));
    }

    private String isManagedOf(final String storedAddress) {
        return m_transactionTemplate.execute(status -> m_databasePopulator.getNodeDao().get(m_nodeId).getIpInterfaces().stream()
                .filter(i -> storedAddress.equals(InetAddressUtils.str(i.getIpAddress())))
                .findFirst().orElseThrow().getIsManaged());
    }

    @Test
    public void testV1PutChangesOnlyThatScope() throws Exception {
        sendRequest(PUT, url(m_nodeId, SCOPE6), parseParamData("isManaged=U"), 204);
        assertEquals("U", isManagedOf("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6"));
        assertEquals("M", isManagedOf("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5"));
    }

    @Test
    public void testV1PutUnscopedIsConflict() throws Exception {
        final String body = sendRequest(PUT, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd"), parseParamData("isManaged=U"), 409);
        assertTrue(body, body.contains("dddd%6"));
    }

    @Test
    public void testV1DeleteSendsStoredAddress() throws Exception {
        sendRequest(DELETE, url(m_nodeId, SCOPE6), 202);
        final List<Event> events = m_mockEventIpcManager.getEventAnticipator().getUnanticipatedEvents();
        assertEquals(1, events.size());
        assertEquals(EventConstants.DELETE_INTERFACE_EVENT_UEI, events.get(0).getUei());
        assertEquals("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6", events.get(0).getInterface());
    }

    @Test
    public void testV1DeleteUnknownInterface() throws Exception {
        sendRequest(DELETE, url(m_nodeId, "198.51.100.99"), 404);
        assertTrue(m_mockEventIpcManager.getEventAnticipator().getUnanticipatedEvents().isEmpty());
    }

    @Test
    public void testV1ServicesOfScopedInterface() throws Exception {
        final String scope6 = sendRequest(GET, url(m_nodeId, SCOPE6) + "/services", 200);
        assertTrue(scope6, scope6.contains("HTTP"));
        assertFalse(scope6, scope6.contains("ICMP"));
        sendRequest(GET, url(m_nodeId, SCOPE6) + "/services/HTTP", 200);
        sendRequest(GET, url(m_nodeId, SCOPE5) + "/services/HTTP", 404);
    }
}
