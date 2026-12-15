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

import javax.ws.rs.core.MediaType;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET /nodes/{nodeCriteria}/ipinterfaces/{ipAddress}/services}. The populator puts node 1 in four
 * categories, so a query that joined the node's categories repeated each service four times (NMS-14917).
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
public class NodeMonitoredServiceRestServiceIT extends AbstractSpringJerseyRestTestCase {

    @Autowired
    private DatabasePopulator m_databasePopulator;

    private int m_nodeId;

    public NodeMonitoredServiceRestServiceIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "DEBUG");
        m_databasePopulator.populateDatabase();
        m_nodeId = m_databasePopulator.getNode1().getId();
        setUser("admin", new String[] { "ROLE_ADMIN" });
    }

    private String servicesUrl() {
        return "/nodes/" + m_nodeId + "/ipinterfaces/192.168.1.1/services";
    }

    private String getServices(final String query, final int expectedStatus) throws Exception {
        final MockHttpServletRequest request = createRequest(servletContext, GET, servicesUrl(),
                parseParamData(query), getUser(), getUserRoles());
        // With more than one parameter CXF needs the query string as well as the parameters.
        request.setQueryString(query);
        request.addHeader("Accept", MediaType.APPLICATION_JSON);
        return sendRequest(request, expectedStatus);
    }

    private JSONObject getServices(final String query) throws Exception {
        return new JSONObject(getServices(query, 200));
    }

    private static List<String> namesOf(final JSONObject list) {
        final JSONArray services = list.getJSONArray("service");
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < services.length(); i++) {
            names.add(services.getJSONObject(i).getJSONObject("serviceType").getString("name"));
        }
        return names;
    }

    @Test
    public void testServicesListedOncePerService() throws Exception {
        final JSONObject list = getServices("limit=0&orderBy=id");
        assertEquals(List.of("ICMP", "SNMP"), namesOf(list));
        assertEquals(2, list.getInt("totalCount"));
    }

    @Test
    public void testServicesCountNotInflated() throws Exception {
        assertEquals("2", sendRequest(GET, servicesUrl() + "/count", 200));
    }

    @Test
    public void testServicesPageWithoutDuplicates() throws Exception {
        final List<String> first = namesOf(getServices("limit=1&offset=0&orderBy=id"));
        final List<String> second = namesOf(getServices("limit=1&offset=1&orderBy=id"));
        assertEquals(1, first.size());
        assertEquals(1, second.size());
        assertNotEquals(first, second);
    }

    @Test
    public void testServicesSortedByOwnProperty() throws Exception {
        assertEquals(List.of("SNMP", "ICMP"), namesOf(getServices("limit=0&orderBy=id&order=desc")));
    }

    @Test
    public void testServicesSortedByServiceTypeName() throws Exception {
        assertEquals(List.of("ICMP", "SNMP"), namesOf(getServices("limit=0&orderBy=serviceType.name")));
        final JSONObject desc = getServices("limit=0&orderBy=serviceType.name&order=desc");
        assertEquals(List.of("SNMP", "ICMP"), namesOf(desc));
        assertEquals(2, desc.getInt("totalCount"));
    }

    // Both services share the interface and node, so only the sort's success and the count are checked.
    @Test
    public void testServicesSortedByInterfaceAndNode() throws Exception {
        assertEquals(2, namesOf(getServices("limit=0&orderBy=ipInterface.ipAddress")).size());
        assertEquals(2, namesOf(getServices("limit=0&orderBy=node.label&order=desc")).size());
    }

    // The search bean, OnmsMonitoredService, has no category property, so a category filter fails to
    // parse, as it always has. That is why the query need not join the node's categories: if a category
    // filter is added, the join (and distinct(), against NMS-14917) must come back with it.
    @Test
    public void testServicesHaveNoCategoryFilter() throws Exception {
        getServices("_s=category.name==Routers", 500);
    }
}
