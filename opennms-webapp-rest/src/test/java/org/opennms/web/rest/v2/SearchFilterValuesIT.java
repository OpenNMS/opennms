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
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.persistence.metamodel.Attribute;
import javax.persistence.metamodel.ManagedType;
import javax.persistence.metamodel.PluralAttribute;
import javax.persistence.metamodel.SingularAttribute;
import javax.persistence.metamodel.Type;

import org.hibernate.SessionFactory;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opennms.core.test.MockLogAppender;
import org.opennms.core.test.OpenNMSJUnit4ClassRunner;
import org.opennms.core.test.db.annotations.JUnitTemporaryDatabase;
import org.opennms.core.test.rest.AbstractSpringJerseyRestTestCase;
import org.opennms.netmgt.dao.DatabasePopulator;
import org.opennms.netmgt.model.OnmsAssetRecord;
import org.opennms.netmgt.model.OnmsIpInterface;
import org.opennms.netmgt.model.OnmsMonitoredService;
import org.opennms.netmgt.model.OnmsNode;
import org.opennms.netmgt.model.OnmsServiceType;
import org.opennms.netmgt.model.OnmsSnmpInterface;
import org.opennms.netmgt.model.monitoringLocations.OnmsMonitoringLocation;
import org.opennms.test.JUnitConfigurationEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * How the v2 searches treat the value of a term, by the type of its property. Not {@code @Transactional}: a
 * request that fails in the database would make every later one in the same transaction fail.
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
public class SearchFilterValuesIT extends AbstractSpringJerseyRestTestCase {

    private static final Map<String,Class<?>> ALIASES = Map.of(
            "node", OnmsNode.class,
            "assetRecord", OnmsAssetRecord.class,
            "location", OnmsMonitoringLocation.class,
            "snmpInterface", OnmsSnmpInterface.class,
            "ipInterface", OnmsIpInterface.class,
            "serviceType", OnmsServiceType.class,
            "monitoredService", OnmsMonitoredService.class);

    @Autowired
    private DatabasePopulator m_databasePopulator;

    @Autowired
    private TransactionTemplate m_transactionTemplate;

    @Autowired
    private SessionFactory m_sessionFactory;

    private String m_node;

    public SearchFilterValuesIT() {
        super(CXF_REST_V2_CONTEXT_PATH);
    }

    @Override
    protected void afterServletStart() throws Exception {
        MockLogAppender.setupLogging(true, "INFO");
        final int nodeId = m_transactionTemplate.execute(status -> {
            // The tests share the database, and only read
            if (m_databasePopulator.getNodeDao().countAll() == 0) {
                m_databasePopulator.populateDatabase();
            }
            return m_databasePopulator.getNodeDao().findByLabel("node1").get(0).getId();
        });
        m_node = "/nodes/" + nodeId;
        setUser("admin", new String[] { "ROLE_ADMIN" });
    }

    private MockHttpServletResponse request(final String url, final String query) throws Exception {
        final MockHttpServletRequest request = createRequest(servletContext, GET, url, parseParamData(query), getUser(), getUserRoles());
        request.setQueryString(query);
        request.addHeader(ACCEPT, url.endsWith("/count") ? "text/plain" : "application/json");
        final MockHttpServletResponse response = createResponse();
        dispatch(request, response);
        return response;
    }

    private Map<String,Class<?>> interfaceEndpoints() {
        final Map<String,Class<?>> endpoints = new LinkedHashMap<>();
        endpoints.put(m_node + "/snmpinterfaces", OnmsSnmpInterface.class);
        endpoints.put(m_node + "/ipinterfaces", OnmsIpInterface.class);
        endpoints.put(m_node + "/ipinterfaces/192.168.1.1/services", OnmsMonitoredService.class);
        endpoints.put("/snmpinterfaces", OnmsSnmpInterface.class);
        endpoints.put("/ipinterfaces", OnmsIpInterface.class);
        endpoints.put("/ifservices", OnmsMonitoredService.class);
        return endpoints;
    }

    /** The paths to all properties that are not Strings, through at most {@code depth} associations. */
    private static void addPaths(final Map<String,Class<?>> paths, final String prefix, final ManagedType<?> type, final int depth) {
        for (final Attribute<?,?> attribute : type.getAttributes()) {
            final String path = prefix + attribute.getName();
            if (attribute.isAssociation() || attribute.isCollection()) {
                final Type<?> target = attribute instanceof PluralAttribute<?,?,?> plural
                        ? plural.getElementType() : ((SingularAttribute<?,?>) attribute).getType();
                if (depth > 0 && target instanceof ManagedType<?> managed) {
                    addPaths(paths, path + ".", managed, depth - 1);
                }
            } else if (attribute.getPersistentAttributeType() == Attribute.PersistentAttributeType.BASIC
                    && attribute.getJavaType() != String.class) {
                paths.put(path, attribute.getJavaType());
            }
        }
    }

    private static String valueOf(final Class<?> type) {
        if (type == Date.class) {
            return "1970-01-01T00:00:00.000-0000";
        } else if (type == InetAddress.class) {
            return "192.168.1.1";
        } else if (type.isEnum()) {
            return "A";
        }
        return "1";
    }

    /**
     * SearchBean leaves each value a String, and a property with another type and no converter in the endpoint's
     * criteria behaviors fails only when it is used. This finds such a property, whether or not it is listed.
     */
    @Test
    public void testEveryPropertyThatCanBeQueriedHasAConverter() throws Exception {
        final var metamodel = m_sessionFactory.getMetamodel();
        final List<String> failures = new ArrayList<>();
        for (final Map.Entry<String,Class<?>> endpoint : interfaceEndpoints().entrySet()) {
            final Map<String,Class<?>> paths = new TreeMap<>();
            addPaths(paths, "", metamodel.managedType(endpoint.getValue()), 2);
            ALIASES.forEach((alias, entity) -> addPaths(paths, alias + ".", metamodel.managedType(entity), 1));
            int accepted = 0;
            for (final Map.Entry<String,Class<?>> path : paths.entrySet()) {
                final MockHttpServletResponse response = request(endpoint.getKey(), "_s=" + path.getKey() + "==" + valueOf(path.getValue()));
                final String body = response.getContentAsString();
                if (response.getStatus() == 200 || response.getStatus() == 204) {
                    accepted++;
                } else if (!body.contains("could not resolve property") && !body.contains("Unknown entity")) {
                    failures.add(endpoint.getKey() + " " + path.getKey() + ": " + response.getStatus() + " " + body);
                }
            }
            assertTrue(endpoint.getKey() + " accepted " + accepted, accepted > 20);
        }
        assertEquals(List.of(), failures);
    }

    private void assertRefused(final String url, final String fiql, final String message) throws Exception {
        for (final String path : List.of(url, url + "/count")) {
            final MockHttpServletResponse response = request(path, "_s=" + fiql);
            assertEquals(path + " " + fiql + ": " + response.getContentAsString(), 400, response.getStatus());
            assertTrue(response.getContentAsString(), response.getContentAsString().startsWith(message));
        }
    }

    @Test
    public void testValueInTheWrongFormatIsRefused() throws Exception {
        final List<String> urls = new ArrayList<>(interfaceEndpoints().keySet());
        urls.addAll(List.of("/nodes", "/alarms", "/events", "/notifications", "/outages"));
        for (final String url : urls) {
            assertRefused(url, "node.type==ACTIVE", "Filtering by 'node.type' needs one of the codes 'A' (ACTIVE), 'D' (DELETED), ' ' (UNKNOWN).");
            assertRefused(url, "node.labelSource!=USER", "Filtering by 'node.labelSource' needs one of the codes 'U' (USER)");
            assertRefused(url, "node.createTime=gt=-P1D", "Filtering by 'node.createTime' needs a timestamp such as 2001-01-01T00:00:00.000-0400");
            assertRefused(url, "node.id==abc", "Filtering by 'node.id' needs a whole number");
            assertRefused(url, "location.latitude==abc", "Filtering by 'location.latitude' needs a number.");
            // In a combined search too
            assertRefused(url, "node.label==node1;(node.id==1,node.id==abc)", "Filtering by 'node.id' needs a whole number");
            assertEquals(url, 200, request(url, "_s=node.type==A").getStatus());
        }
        assertRefused(m_node + "/snmpinterfaces", "ipInterface.id==abc", "Filtering by 'ipInterface.id' needs a whole number");
        assertRefused("/alarms", "alarm.troubleTicketState==1", "Filtering by 'alarm.troubleTicketState' needs one of OPEN, ");
    }

    @Test
    public void testPropertyValues() throws Exception {
        for (final String url : interfaceEndpoints().keySet()) {
            final JSONArray properties = new JSONObject(request(url + "/properties", "limit=0").getContentAsString()).getJSONArray("searchProperty");
            for (int i = 0; i < properties.length(); i++) {
                final String property = url + "/properties/" + properties.getJSONObject(i).getString("id");
                assertEquals(property, 200, request(property, "").getStatus());
                assertEquals(property, "TIMESTAMP".equals(properties.getJSONObject(i).getString("type")) ? 400 : 200,
                        request(property, "q=1").getStatus());
            }
        }
        // By the digits: the populator's interfaces have ifIndex 1 to 4
        final String ifIndex = m_node + "/snmpinterfaces/properties/ifIndex";
        assertEquals("[2]", new JSONObject(request(ifIndex, "q=2").getContentAsString()).getJSONArray("value").toString());
        assertEquals("'q' does not apply to 'lastCapsdPoll', which is a timestamp.",
                request(m_node + "/snmpinterfaces/properties/lastCapsdPoll", "q=1").getContentAsString());
    }

    @Test
    public void testCategoryFilterOnInterfaces() throws Exception {
        for (final String url : List.of("/snmpinterfaces", "/ipinterfaces")) {
            assertEquals(url, 200, request(url, "_s=category.name==Routers").getStatus());
            assertEquals(url, 204, request(url, "_s=category.name==NoSuchCategory").getStatus());
            assertEquals(url, 200, request(url, "_s=category.name!=NoSuchCategory").getStatus());
        }
    }
}
