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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javax.ws.rs.core.MediaType;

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
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.PrimaryType;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The v2 {@code /nodes/{nodeCriteria}/ipinterfaces/{ipAddress}} endpoints match the address and its IPv6
 * scope exactly. Node 1 carries the populator's {@code fe80::aaaa:bbbb:cccc:dddd%5} and, added here, the
 * same link-local address on scope 6, as a router can.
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
public class NodeIpInterfaceScopeIT extends AbstractSpringJerseyRestTestCase {

    private static final String SCOPE5 = "fe80::aaaa:bbbb:cccc:dddd%255";
    private static final String SCOPE6 = "fe80::aaaa:bbbb:cccc:dddd%256";

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private TransactionTemplate m_transactionTemplate;

    private int m_nodeId;

    public NodeIpInterfaceScopeIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_nodeId = m_databasePopulator.getNode1().getId();
        addScope6Twin();
        setUser("admin", new String[] { "ROLE_ADMIN" });
    }

    private void addScope6Twin() {
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_nodeId);
            final OnmsIpInterface twin = new OnmsIpInterface("fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6", node);
            twin.setIpHostName("scope6");
            twin.setIsManaged("M");
            twin.setIsSnmpPrimary(PrimaryType.NOT_ELIGIBLE);
            twin.addMetaData("test", "scope", "6");
            m_databasePopulator.getIpInterfaceDao().save(twin);
            final OnmsMonitoredService http = new OnmsMonitoredService(twin, m_databasePopulator.getServiceTypeDao().findByName("HTTP"));
            http.setStatus("A");
            twin.addMonitoredService(http);
            m_databasePopulator.getMonitoredServiceDao().save(http);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
    }

    private String url(final Object node, final String ipAddress) {
        return "/nodes/" + node + "/ipinterfaces/" + ipAddress;
    }

    private String getJson(final String url, final int expectedStatus) throws Exception {
        final MockHttpServletRequest request = createRequest(servletContext, GET, url, getUser(), getUserRoles());
        request.addHeader("Accept", MediaType.APPLICATION_JSON);
        return sendRequest(request, expectedStatus);
    }

    @Test
    public void testScopeSelectsInterface() throws Exception {
        assertTrue(getJson(url(m_nodeId, SCOPE6), 200).contains("scope6"));
        assertFalse(getJson(url(m_nodeId, SCOPE5), 200).contains("scope6"));
        assertTrue(getJson(url(m_nodeId, "FE80::AAAA:BBBB:CCCC:DDDD%256"), 200).contains("scope6"));
    }

    // Two interfaces share the address, so an unscoped request matches neither and the answer says why.
    @Test
    public void testUnscopedAmbiguousNamesTheScopes() throws Exception {
        final String body = sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd"), 404);
        assertTrue(body, body.contains(STORED5) && body.contains(STORED6));
        final String metadata = sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd") + "/metadata", 400);
        assertTrue(metadata, metadata.contains(STORED6));
    }

    private void removeScope6Twin() {
        m_transactionTemplate.execute(status -> {
            final OnmsNode node = m_databasePopulator.getNodeDao().get(m_nodeId);
            final OnmsIpInterface twin = node.getIpInterfaces().stream()
                    .filter(i -> STORED6.equals(InetAddressUtils.str(i.getIpAddress()))).findFirst().orElseThrow();
            node.getIpInterfaces().remove(twin);
            m_databasePopulator.getIpInterfaceDao().delete(twin);
            m_databasePopulator.getIpInterfaceDao().flush();
            return null;
        });
    }

    // With only %5 left, an unscoped request reaches it, as it did before scopes were matched exactly.
    @Test
    public void testUnscopedMatchesTheOnlyScopedInterface() throws Exception {
        removeScope6Twin();
        final String unscoped = url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd");
        assertTrue(getJson(unscoped, 200).contains("cccc:dddd%5"));
        getJson(unscoped + "/metadata", 200);
        assertEquals(List.of("ICMP"), serviceNames("fe80::aaaa:bbbb:cccc:dddd"));
        sendRequest(GET, unscoped + "/services/ICMP", 200);
        sendRequest(PUT, unscoped, parseParamData("is_managed=U"), 204);
        assertEquals("U", withInterface(STORED5, OnmsIpInterface::getIsManaged));
        sendRequest(DELETE, unscoped, 204);
        sendRequest(GET, url(m_nodeId, SCOPE5), 404);
    }

    @Test
    public void testServicesOfAmbiguousUnscopedAddressEmpty() throws Exception {
        sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd") + "/services", 204);
    }

    @Test
    public void testHostNameRejected() throws Exception {
        sendRequest(GET, url(m_nodeId, "localhost"), 400);
    }

    @Test
    public void testNamedScopeRejected() throws Exception {
        sendRequest(GET, url(m_nodeId, "fe80::aaaa:bbbb:cccc:dddd%25lo0"), 400);
    }

    @Test
    public void testMalformedBeforeUnknownNode() throws Exception {
        sendRequest(GET, url(99999, "not-an-ip"), 400);
    }

    @Test
    public void testDeleteRemovesOnlyThatScope() throws Exception {
        sendRequest(DELETE, url(m_nodeId, SCOPE6), 204);
        sendRequest(GET, url(m_nodeId, SCOPE5), 200);
        sendRequest(GET, url(m_nodeId, SCOPE6), 404);
    }

    @Test
    public void testMetadataOfScopedInterface() throws Exception {
        assertTrue(getJson(url(m_nodeId, SCOPE6) + "/metadata", 200).contains("scope"));
        assertFalse(getJson(url(m_nodeId, SCOPE5) + "/metadata", 200).contains("scope"));
    }

    @Test
    public void testMetadataUnknownNodeIsNotA500() throws Exception {
        sendRequest(GET, url(99999, "192.168.1.1") + "/metadata", 400);
    }

    private List<String> serviceNames(final String ipAddress) throws Exception {
        final JSONArray services = new JSONObject(getJson(url(m_nodeId, ipAddress) + "/services", 200)).getJSONArray("service");
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < services.length(); i++) {
            names.add(services.getJSONObject(i).getJSONObject("serviceType").getString("name"));
        }
        return names;
    }

    @Test
    public void testServicesOfScopedInterface() throws Exception {
        assertEquals(List.of("HTTP"), serviceNames(SCOPE6));
        final List<String> scope5 = serviceNames(SCOPE5);
        assertFalse(scope5.isEmpty());
        assertFalse(scope5.contains("HTTP"));
    }

    @Test
    public void testServiceByNameHonoursScope() throws Exception {
        sendRequest(GET, url(m_nodeId, SCOPE6) + "/services/HTTP", 200);
        sendRequest(GET, url(m_nodeId, SCOPE5) + "/services/HTTP", 404);
    }

    @Test
    public void testServicesMalformedAddress() throws Exception {
        sendRequest(GET, url(m_nodeId, "not-an-ip") + "/services", 400);
    }

    // The address is checked before the node segment, as on the item endpoints.
    @Test
    public void testServicesMalformedBeforeBadNodeSegment() throws Exception {
        sendRequest(GET, url("abc", "not-an-ip") + "/services", 400);
    }

    @Test
    public void testServicesUnknownInterfaceEmpty() throws Exception {
        sendRequest(GET, url(m_nodeId, "198.51.100.99") + "/services", 204);
    }

    // ---- Writes on the %6 twin leave the %5 interface alone ----

    private static final String STORED5 = "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%5";
    private static final String STORED6 = "fe80:0000:0000:0000:aaaa:bbbb:cccc:dddd%6";

    private <R> R withInterface(final String storedAddress, final Function<OnmsIpInterface, R> read) {
        return m_transactionTemplate.execute(status -> read.apply(m_databasePopulator.getNodeDao().get(m_nodeId).getIpInterfaces().stream()
                .filter(i -> storedAddress.equals(InetAddressUtils.str(i.getIpAddress())))
                .findFirst().orElseThrow()));
    }

    private String serviceStatus(final String ipAddress, final String serviceName) throws Exception {
        return new JSONObject(getJson(url(m_nodeId, ipAddress) + "/services/" + serviceName, 200)).getString("status");
    }

    @Test
    public void testFormPutChangesOnlyThatScope() throws Exception {
        // v2 form keys are snake_case: "isManaged" would be normalised to "ismanaged" and ignored.
        sendRequest(PUT, url(m_nodeId, SCOPE6), parseParamData("is_managed=U"), 204);
        assertEquals("U", withInterface(STORED6, OnmsIpInterface::getIsManaged));
        assertEquals("M", withInterface(STORED5, OnmsIpInterface::getIsManaged));
    }

    @Test
    public void testMetadataWritesChangeOnlyThatScope() throws Exception {
        sendRequest(PUT, url(m_nodeId, SCOPE6) + "/metadata/X-scope/k/v6", 204);
        assertTrue(getJson(url(m_nodeId, SCOPE6) + "/metadata", 200).contains("X-scope"));
        assertFalse(getJson(url(m_nodeId, SCOPE5) + "/metadata", 200).contains("X-scope"));

        sendRequest(PUT, url(m_nodeId, SCOPE5) + "/metadata/X-scope/k/v5", 204);
        sendRequest(DELETE, url(m_nodeId, SCOPE6) + "/metadata/X-scope", 204);
        assertFalse(getJson(url(m_nodeId, SCOPE6) + "/metadata", 200).contains("X-scope"));
        assertTrue(getJson(url(m_nodeId, SCOPE5) + "/metadata", 200).contains("v5"));
    }

    @Test
    public void testServiceWritesChangeOnlyThatScope() throws Exception {
        assertEquals(List.of("ICMP"), serviceNames(SCOPE5));
        final String icmp5 = serviceStatus(SCOPE5, "ICMP");

        sendData(POST, MediaType.APPLICATION_JSON, url(m_nodeId, SCOPE6) + "/services",
                "{\"status\": \"A\", \"serviceType\": {\"name\": \"ICMP\"}}", 201);
        assertTrue(serviceNames(SCOPE6).contains("ICMP"));
        assertEquals(List.of("ICMP"), serviceNames(SCOPE5));

        sendRequest(PUT, url(m_nodeId, SCOPE6) + "/services/ICMP", parseParamData("status=F"), 204);
        assertEquals("F", serviceStatus(SCOPE6, "ICMP"));
        assertEquals(icmp5, serviceStatus(SCOPE5, "ICMP"));

        sendRequest(DELETE, url(m_nodeId, SCOPE6) + "/services/ICMP", 204);
        assertEquals(List.of("HTTP"), serviceNames(SCOPE6));
        assertEquals(List.of("ICMP"), serviceNames(SCOPE5));
    }
}
